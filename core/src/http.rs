const HTTP_METHODS: &[&[u8]] = &[
    b"GET ",
    b"POST ",
    b"HEAD ",
    b"PUT ",
    b"DELETE ",
    b"OPTIONS ",
    b"PATCH ",
    b"CONNECT ",
];

pub fn is_http_request(data: &[u8]) -> bool {
    HTTP_METHODS.iter().any(|m| data.starts_with(m))
}

pub fn extract_http_host(data: &[u8]) -> Option<(String, usize, usize)> {
    let header_end = find_bytes(data, b"\r\n\r\n").unwrap_or(data.len());
    let headers = &data[..header_end];

    let mut line_start = 0usize;
    while line_start < headers.len() {
        let rel_end = find_bytes(&headers[line_start..], b"\r\n")
            .unwrap_or(headers.len() - line_start);
        let line_end = line_start + rel_end;
        let line = &headers[line_start..line_end];

        if line.len() >= 5 && line[..5].eq_ignore_ascii_case(b"host:") {
            let mut val_start = line_start + 5;
            while val_start < line_end && (data[val_start] == b' ' || data[val_start] == b'\t') {
                val_start += 1;
            }
            let mut val_end = line_end;
            while val_end > val_start && (data[val_end - 1] == b' ' || data[val_end - 1] == b'\t') {
                val_end -= 1;
            }
            if val_end > val_start {
                if let Ok(raw_host) = std::str::from_utf8(&data[val_start..val_end]) {
                    let clean_host = raw_host.split(':').next().unwrap_or(raw_host).to_string();
                    return Some((clean_host, val_start, val_end - val_start));
                }
            }
        }

        if line_end >= headers.len() {
            break;
        }
        line_start = line_end + 2;
    }

    None
}

pub fn mangle_http_request(data: &[u8], mix_case: bool, remove_space: bool) -> (Vec<u8>, Option<usize>) {
    let mut out = data.to_vec();
    let header_end = find_bytes(&out, b"\r\n\r\n").unwrap_or(out.len());
    let mut split_pos = None;

    let mut line_start = 0usize;
    while line_start < header_end && line_start < out.len() {
        let rel_end = find_bytes(&out[line_start..header_end], b"\r\n")
            .unwrap_or(header_end - line_start);
        let line_end = line_start + rel_end;
        if line_end - line_start >= 5 && out[line_start..line_start + 5].eq_ignore_ascii_case(b"host:") {
            if mix_case {
                out[line_start..line_start + 5].copy_from_slice(b"hOsT:");
            }
            let colon_pos = line_start + 5;
            if remove_space && colon_pos < line_end && out[colon_pos] == b' ' {
                out.remove(colon_pos);
                let host_len = (line_end - 1).saturating_sub(colon_pos);
                if host_len > 1 {
                    split_pos = Some(colon_pos + (host_len / 2));
                }
            } else {
                let mut val_start = colon_pos;
                while val_start < line_end && out[val_start] == b' ' {
                    val_start += 1;
                }
                let host_len = line_end.saturating_sub(val_start);
                if host_len > 1 {
                    split_pos = Some(val_start + (host_len / 2));
                }
            }
            break;
        }
        if line_end >= header_end {
            break;
        }
        line_start = line_end + 2;
    }

    (out, split_pos)
}

fn find_bytes(haystack: &[u8], needle: &[u8]) -> Option<usize> {
    if needle.is_empty() || haystack.len() < needle.len() {
        return None;
    }
    haystack.windows(needle.len()).position(|w| w == needle)
}
