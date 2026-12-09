use crate::config::SplitPosition;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct TlsClientHelloInfo {
    pub sni: String,
    pub sni_offset: usize,
    pub sni_len: usize,
    pub record_len: usize,
}

pub fn is_tls_client_hello(data: &[u8]) -> bool {
    data.len() >= 9 && data[0] == 0x16 && data[1] == 0x03 && data[5] == 0x01
}

pub fn expected_tls_record_total_len(data: &[u8]) -> Option<usize> {
    if data.len() < 5 || data[0] != 0x16 || data[1] != 0x03 {
        return None;
    }
    let payload_len = u16::from_be_bytes([data[3], data[4]]) as usize;
    Some(5 + payload_len)
}

pub fn is_server_hello(data: &[u8]) -> bool {
    data.len() >= 6 && data[0] == 0x16 && data[1] == 0x03 && data[5] == 0x02
}

pub fn parse_client_hello(data: &[u8]) -> Option<TlsClientHelloInfo> {
    if data.len() < 44 || data[0] != 0x16 || data[1] != 0x03 || data[5] != 0x01 {
        return None;
    }

    let record_len = u16::from_be_bytes([data[3], data[4]]) as usize;
    let bound = data.len().min(5 + record_len);
    if bound < 44 {
        return None;
    }

    let mut pos = 43usize;
    let session_id_len = *data.get(pos)? as usize;
    pos = pos.checked_add(1 + session_id_len)?;

    if pos + 2 > bound {
        return None;
    }
    let cipher_suites_len = u16::from_be_bytes([data[pos], data[pos + 1]]) as usize;
    pos = pos.checked_add(2 + cipher_suites_len)?;

    if pos + 1 > bound {
        return None;
    }
    let comp_len = data[pos] as usize;
    pos = pos.checked_add(1 + comp_len)?;

    if pos + 2 > bound {
        return None;
    }
    let ext_total_len = u16::from_be_bytes([data[pos], data[pos + 1]]) as usize;
    pos += 2;
    let ext_end = pos.saturating_add(ext_total_len).min(bound);

    while pos + 4 <= ext_end {
        let ext_type = u16::from_be_bytes([data[pos], data[pos + 1]]);
        let ext_len = u16::from_be_bytes([data[pos + 2], data[pos + 3]]) as usize;
        pos += 4;
        if pos + ext_len > ext_end {
            break;
        }
        if ext_type == 0x0000 && ext_len >= 5 {
            let list_len = u16::from_be_bytes([data[pos], data[pos + 1]]) as usize;
            let list_end = (pos + 2).saturating_add(list_len).min(pos + ext_len);
            let mut item_pos = pos + 2;
            while item_pos + 3 <= list_end {
                let name_type = data[item_pos];
                let name_len = u16::from_be_bytes([data[item_pos + 1], data[item_pos + 2]]) as usize;
                let name_start = item_pos + 3;
                let name_end = name_start + name_len;
                if name_end > list_end {
                    break;
                }
                if name_type == 0x00 && name_len > 0 {
                    if let Ok(sni) = std::str::from_utf8(&data[name_start..name_end]) {
                        return Some(TlsClientHelloInfo {
                            sni: sni.to_string(),
                            sni_offset: name_start,
                            sni_len: name_len,
                            record_len,
                        });
                    }
                }
                item_pos = name_end;
            }
        }
        pos += ext_len;
    }

    None
}

pub fn compute_split_offset(data: &[u8], info: Option<&TlsClientHelloInfo>, pos: SplitPosition) -> usize {
    let max_valid = data.len().saturating_sub(1).max(1);
    let raw = match (pos, info) {
        (SplitPosition::SniMiddle, Some(i)) if i.sni_len > 1 => i.sni_offset + (i.sni_len / 2),
        (SplitPosition::SniPlusTwo, Some(i)) if i.sni_len > 2 => i.sni_offset + 2,
        (SplitPosition::SniMiddle | SplitPosition::SniPlusTwo, Some(i)) => i.sni_offset.max(6),
        (SplitPosition::FixedOne, _) => 6,
        (SplitPosition::FixedTwo, _) => 7,
        (_, None) => (data.len() / 2).max(6),
    };
    raw.clamp(6.min(max_valid), max_valid)
}

pub fn split_tls_record(data: &[u8], split_at: usize) -> Option<(Vec<u8>, Vec<u8>)> {
    if data.len() < 7 || data[0] != 0x16 || data[1] != 0x03 {
        return None;
    }
    let record_payload_len = u16::from_be_bytes([data[3], data[4]]) as usize;
    if record_payload_len < 2 || data.len() < 5 + record_payload_len {
        return None;
    }

    let p = split_at.saturating_sub(5).clamp(1, record_payload_len - 1);
    let rem = record_payload_len - p;
    let payload = &data[5..5 + record_payload_len];
    let trailing = &data[5 + record_payload_len..];

    let mut part1 = Vec::with_capacity(5 + p);
    part1.extend_from_slice(&[0x16, data[1], data[2]]);
    part1.extend_from_slice(&(p as u16).to_be_bytes());
    part1.extend_from_slice(&payload[..p]);

    let mut part2 = Vec::with_capacity(5 + rem + trailing.len());
    part2.extend_from_slice(&[0x16, data[1], data[2]]);
    part2.extend_from_slice(&(rem as u16).to_be_bytes());
    part2.extend_from_slice(&payload[p..]);
    part2.extend_from_slice(trailing);

    Some((part1, part2))
}

pub fn split_tls_record_multi(data: &[u8], points: &[usize]) -> Option<Vec<Vec<u8>>> {
    if data.len() < 8 || data[0] != 0x16 || data[1] != 0x03 {
        return None;
    }
    let record_payload_len = u16::from_be_bytes([data[3], data[4]]) as usize;
    if record_payload_len < 3 || data.len() < 5 + record_payload_len {
        return None;
    }

    let mut payload_points: Vec<usize> = points
        .iter()
        .filter_map(|&pt| pt.checked_sub(5))
        .filter(|&p| p >= 1 && p < record_payload_len)
        .collect();
    payload_points.sort_unstable();
    payload_points.dedup();

    if payload_points.is_empty() {
        payload_points.push(1);
        if record_payload_len > 2 {
            payload_points.push(record_payload_len / 2);
        }
    }

    let payload = &data[5..5 + record_payload_len];
    let trailing = &data[5 + record_payload_len..];

    let mut segments = Vec::with_capacity(payload_points.len() + 1);
    let mut prev = 0usize;
    for &pt in &payload_points {
        if pt > prev {
            let chunk = &payload[prev..pt];
            let mut rec = Vec::with_capacity(5 + chunk.len());
            rec.extend_from_slice(&[0x16, data[1], data[2]]);
            rec.extend_from_slice(&(chunk.len() as u16).to_be_bytes());
            rec.extend_from_slice(chunk);
            segments.push(rec);
            prev = pt;
        }
    }

    let last_chunk = &payload[prev..];
    let mut last_rec = Vec::with_capacity(5 + last_chunk.len() + trailing.len());
    last_rec.extend_from_slice(&[0x16, data[1], data[2]]);
    last_rec.extend_from_slice(&(last_chunk.len() as u16).to_be_bytes());
    last_rec.extend_from_slice(last_chunk);
    last_rec.extend_from_slice(trailing);
    segments.push(last_rec);

    Some(segments)
}

pub fn build_probe_client_hello(hostname: &str) -> Vec<u8> {
    let host_bytes = hostname.as_bytes();
    let sni_entry_len = 3 + host_bytes.len();
    let sni_ext_payload_len = 2 + sni_entry_len;

    let mut extensions = Vec::with_capacity(128 + host_bytes.len());

    extensions.extend_from_slice(&0x0000u16.to_be_bytes());
    extensions.extend_from_slice(&(sni_ext_payload_len as u16).to_be_bytes());
    extensions.extend_from_slice(&(sni_entry_len as u16).to_be_bytes());
    extensions.push(0x00);
    extensions.extend_from_slice(&(host_bytes.len() as u16).to_be_bytes());
    extensions.extend_from_slice(host_bytes);

    extensions.extend_from_slice(&[0x00, 0x0b, 0x00, 0x02, 0x01, 0x00]);
    extensions.extend_from_slice(&[0x00, 0x0a, 0x00, 0x06, 0x00, 0x04, 0x00, 0x1d, 0x00, 0x17]);
    extensions.extend_from_slice(&[
        0x00, 0x0d, 0x00, 0x0c, 0x00, 0x0a,
        0x04, 0x03, 0x08, 0x04, 0x04, 0x01, 0x05, 0x03, 0x06, 0x01,
    ]);
    extensions.extend_from_slice(&[0x00, 0x10, 0x00, 0x0b, 0x00, 0x09, 0x08, b'h', b't', b't', b'p', b'/', b'1', b'.', b'1']);
    extensions.extend_from_slice(&[0x00, 0x2b, 0x00, 0x05, 0x04, 0x03, 0x04, 0x03, 0x03]);
    extensions.extend_from_slice(&[0xff, 0x01, 0x00, 0x01, 0x00]);

    let mut body = Vec::with_capacity(64 + extensions.len());
    body.extend_from_slice(&[0x03, 0x03]);
    body.extend_from_slice(&[
        0x54, 0x75, 0x72, 0x44, 0x50, 0x49, 0x50, 0x72,
        0x6f, 0x62, 0x65, 0x31, 0x32, 0x33, 0x34, 0x35,
        0x36, 0x37, 0x38, 0x39, 0x61, 0x62, 0x63, 0x64,
        0x65, 0x66, 0x67, 0x68, 0x69, 0x6a, 0x6b, 0x6c,
    ]);
    body.push(0x00);
    body.extend_from_slice(&[
        0x00, 0x0c,
        0x13, 0x01,
        0x13, 0x02,
        0x13, 0x03,
        0xc0, 0x2b,
        0xc0, 0x2f,
        0xc0, 0x30,
    ]);
    body.extend_from_slice(&[0x01, 0x00]);
    body.extend_from_slice(&(extensions.len() as u16).to_be_bytes());
    body.extend_from_slice(&extensions);

    let handshake_len = body.len();
    let record_len = 4 + handshake_len;

    let mut packet = Vec::with_capacity(5 + record_len);
    packet.extend_from_slice(&[0x16, 0x03, 0x01]);
    packet.extend_from_slice(&(record_len as u16).to_be_bytes());
    packet.push(0x01);
    packet.push(((handshake_len >> 16) & 0xff) as u8);
    packet.push(((handshake_len >> 8) & 0xff) as u8);
    packet.push((handshake_len & 0xff) as u8);
    packet.extend_from_slice(&body);
    packet
}
