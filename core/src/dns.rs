use std::collections::HashMap;
use std::net::{IpAddr, Ipv4Addr, Ipv6Addr, SocketAddr};
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use socket2::{Domain, Protocol, Socket, Type};

use crate::bypass::PlatformCallback;
use crate::config::DpiConfig;
use crate::stats::EngineStats;

const MAX_DNS_CACHE_ENTRIES: usize = 1024;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct DnsQuestion {
    pub tx_id: u16,
    pub qname: String,
    pub qtype: u16,
    pub qclass: u16,
    pub question_end: usize,
}

pub fn parse_dns_query(packet: &[u8]) -> Option<DnsQuestion> {
    if packet.len() < 12 {
        return None;
    }
    let flags = u16::from_be_bytes([packet[2], packet[3]]);
    if (flags & 0x8000) != 0 {
        return None;
    }
    let qdcount = u16::from_be_bytes([packet[4], packet[5]]);
    if qdcount == 0 {
        return None;
    }
    let tx_id = u16::from_be_bytes([packet[0], packet[1]]);
    let (qname, pos) = read_dns_name(packet, 12)?;
    if pos + 4 > packet.len() {
        return None;
    }
    let qtype = u16::from_be_bytes([packet[pos], packet[pos + 1]]);
    let qclass = u16::from_be_bytes([packet[pos + 2], packet[pos + 3]]);
    Some(DnsQuestion {
        tx_id,
        qname: qname.to_ascii_lowercase(),
        qtype,
        qclass,
        question_end: pos + 4,
    })
}

fn read_dns_name(packet: &[u8], start: usize) -> Option<(String, usize)> {
    let mut labels = Vec::new();
    let mut pos = start;
    let mut end_pos = None;
    let mut jumps = 0u8;

    loop {
        let len_byte = *packet.get(pos)?;
        if (len_byte & 0xC0) == 0xC0 {
            let next_byte = *packet.get(pos + 1)?;
            if end_pos.is_none() {
                end_pos = Some(pos + 2);
            }
            let ptr = (((len_byte & 0x3F) as usize) << 8) | (next_byte as usize);
            if ptr >= packet.len() || jumps >= 10 {
                return None;
            }
            pos = ptr;
            jumps += 1;
            continue;
        }
        if len_byte == 0 {
            if end_pos.is_none() {
                end_pos = Some(pos + 1);
            }
            break;
        }
        let label_len = len_byte as usize;
        if label_len > 63 || pos + 1 + label_len > packet.len() {
            return None;
        }
        let label = std::str::from_utf8(&packet[pos + 1..pos + 1 + label_len]).ok()?;
        labels.push(label.to_string());
        pos += 1 + label_len;
    }

    Some((labels.join("."), end_pos.unwrap_or(pos)))
}

fn skip_dns_name(packet: &[u8], mut pos: usize) -> Option<usize> {
    let mut steps = 0usize;
    while pos < packet.len() && steps < 128 {
        let b = packet[pos];
        if (b & 0xC0) == 0xC0 {
            return if pos + 2 <= packet.len() {
                Some(pos + 2)
            } else {
                None
            };
        }
        if b == 0 {
            return Some(pos + 1);
        }
        pos = pos.checked_add(1 + b as usize)?;
        steps += 1;
    }
    None
}

pub fn build_empty_noerror_response(query: &[u8]) -> Option<Vec<u8>> {
    let q = parse_dns_query(query)?;
    let mut resp = Vec::with_capacity(q.question_end);
    resp.extend_from_slice(&query[..q.question_end]);
    let rd = query[2] & 0x01;
    resp[2] = 0x80 | rd;
    resp[3] = 0x80;
    resp[4..12].copy_from_slice(&[0, 1, 0, 0, 0, 0, 0, 0]);
    Some(resp)
}

pub fn rewrite_tx_id(response: &mut [u8], tx_id: u16) {
    if response.len() >= 2 {
        response[0..2].copy_from_slice(&tx_id.to_be_bytes());
    }
}

pub fn extract_min_ttl(response: &[u8]) -> u32 {
    if response.len() < 12 {
        return 60;
    }
    let qdcount = u16::from_be_bytes([response[4], response[5]]);
    let ancount = u16::from_be_bytes([response[6], response[7]]);
    let mut pos = 12usize;

    for _ in 0..qdcount {
        match skip_dns_name(response, pos) {
            Some(next) if next + 4 <= response.len() => pos = next + 4,
            _ => return 60,
        }
    }

    let mut min_ttl: Option<u32> = None;
    for _ in 0..ancount {
        match skip_dns_name(response, pos) {
            Some(next) if next + 10 <= response.len() => {
                let ttl = u32::from_be_bytes([
                    response[next + 4],
                    response[next + 5],
                    response[next + 6],
                    response[next + 7],
                ]);
                let rdlen = u16::from_be_bytes([response[next + 8], response[next + 9]]) as usize;
                if next + 10 + rdlen > response.len() {
                    break;
                }
                min_ttl = Some(min_ttl.map_or(ttl, |m| m.min(ttl)));
                pos = next + 10 + rdlen;
            }
            _ => break,
        }
    }

    min_ttl.unwrap_or(60).clamp(30, 3600)
}

pub fn build_dns_query(hostname: &str, qtype: u16) -> Vec<u8> {
    let mut packet = Vec::with_capacity(64);
    packet.extend_from_slice(&[0x00, 0x01, 0x01, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00]);
    for label in hostname.trim_end_matches('.').split('.') {
        let bytes = label.as_bytes();
        let len = bytes.len().min(63);
        if len > 0 {
            packet.push(len as u8);
            packet.extend_from_slice(&bytes[..len]);
        }
    }
    packet.push(0x00);
    packet.extend_from_slice(&qtype.to_be_bytes());
    packet.extend_from_slice(&1u16.to_be_bytes());
    packet
}

pub fn extract_first_ip(response: &[u8]) -> Option<IpAddr> {
    if response.len() < 12 {
        return None;
    }
    let qdcount = u16::from_be_bytes([response[4], response[5]]);
    let ancount = u16::from_be_bytes([response[6], response[7]]);
    let mut pos = 12usize;

    for _ in 0..qdcount {
        pos = skip_dns_name(response, pos)?;
        if pos + 4 > response.len() {
            return None;
        }
        pos += 4;
    }

    for _ in 0..ancount {
        pos = skip_dns_name(response, pos)?;
        if pos + 10 > response.len() {
            return None;
        }
        let rtype = u16::from_be_bytes([response[pos], response[pos + 1]]);
        let rdlen = u16::from_be_bytes([response[pos + 8], response[pos + 9]]) as usize;
        let rdata_start = pos + 10;
        let rdata_end = rdata_start + rdlen;
        if rdata_end > response.len() {
            return None;
        }
        if rtype == 1 && rdlen == 4 {
            return Some(IpAddr::V4(Ipv4Addr::new(
                response[rdata_start],
                response[rdata_start + 1],
                response[rdata_start + 2],
                response[rdata_start + 3],
            )));
        }
        if rtype == 28 && rdlen == 16 {
            let mut octets = [0u8; 16];
            octets.copy_from_slice(&response[rdata_start..rdata_end]);
            return Some(IpAddr::V6(Ipv6Addr::from(octets)));
        }
        pos = rdata_end;
    }

    None
}

pub struct DnsCache {
    entries: Mutex<HashMap<(String, u16), (Vec<u8>, Instant)>>,
}

impl Default for DnsCache {
    fn default() -> Self {
        Self::new()
    }
}

impl DnsCache {
    pub fn new() -> Self {
        Self {
            entries: Mutex::new(HashMap::new()),
        }
    }

    pub fn get(&self, qname: &str, qtype: u16) -> Option<Vec<u8>> {
        let mut guard = self.entries.lock().ok()?;
        let key = (qname.to_ascii_lowercase(), qtype);
        if let Some((bytes, expires_at)) = guard.get(&key) {
            if Instant::now() < *expires_at {
                return Some(bytes.clone());
            }
            guard.remove(&key);
        }
        None
    }

    pub fn insert(&self, qname: String, qtype: u16, response: Vec<u8>, ttl_secs: u32) {
        if let Ok(mut guard) = self.entries.lock() {
            let now = Instant::now();
            if guard.len() >= MAX_DNS_CACHE_ENTRIES {
                guard.retain(|_, (_, exp)| *exp > now);
                if guard.len() >= MAX_DNS_CACHE_ENTRIES {
                    guard.clear();
                }
            }
            let expires_at = now + Duration::from_secs(ttl_secs.clamp(30, 3600) as u64);
            guard.insert((qname.to_ascii_lowercase(), qtype), (response, expires_at));
        }
    }

    pub fn clear(&self) {
        if let Ok(mut guard) = self.entries.lock() {
            guard.clear();
        }
    }
}

pub struct DnsResolver {
    cache: DnsCache,
    cb: Arc<dyn PlatformCallback>,
    stats: Arc<EngineStats>,
    preferred_idx: AtomicUsize,
}

impl DnsResolver {
    pub fn new(cb: Arc<dyn PlatformCallback>, stats: Arc<EngineStats>) -> Self {
        Self {
            cache: DnsCache::new(),
            cb,
            stats,
            preferred_idx: AtomicUsize::new(0),
        }
    }

    pub fn clear_cache(&self) {
        self.cache.clear();
        self.preferred_idx.store(0, Ordering::Relaxed);
    }

    pub async fn resolve(&self, query: &[u8], cfg: &DpiConfig) -> Option<Vec<u8>> {
        let q = parse_dns_query(query)?;
        self.stats.dns_queries.fetch_add(1, Ordering::Relaxed);

        if cfg.force_ipv4_dns && q.qtype == 28 {
            return build_empty_noerror_response(query);
        }

        if let Some(mut cached) = self.cache.get(&q.qname, q.qtype) {
            self.stats.dns_cache_hits.fetch_add(1, Ordering::Relaxed);
            rewrite_tx_id(&mut cached, q.tx_id);
            return Some(cached);
        }

        let mut normalized_query = query.to_vec();
        rewrite_tx_id(&mut normalized_query, 0);

        let mut providers = Vec::with_capacity(1 + cfg.doh_fallbacks.len());
        providers.push(cfg.doh_url.clone());
        for fb in &cfg.doh_fallbacks {
            if fb != &cfg.doh_url {
                providers.push(fb.clone());
            }
        }

        let count = providers.len();
        let start_idx = self.preferred_idx.load(Ordering::Relaxed) % count;
        for offset in 0..count {
            let idx = (start_idx + offset) % count;
            let url = providers[idx].clone();
            let cb = self.cb.clone();
            let req = normalized_query.clone();
            let res = tokio::task::spawn_blocking(move || cb.resolve_doh(&req, &url))
                .await
                .ok()
                .flatten();
            if let Some(mut resp) = res {
                if resp.len() >= 12 {
                    self.preferred_idx.store(idx, Ordering::Relaxed);
                    let ttl = extract_min_ttl(&resp);
                    self.cache.insert(q.qname.clone(), q.qtype, resp.clone(), ttl);
                    rewrite_tx_id(&mut resp, q.tx_id);
                    return Some(resp);
                }
            }
        }

        let cb = self.cb.clone();
        let req = normalized_query;
        let udp_res = tokio::task::spawn_blocking(move || fallback_alt_port_udp_dns(&req, cb.as_ref()))
            .await
            .ok()
            .flatten();
        if let Some(mut resp) = udp_res {
            if resp.len() >= 12 {
                let ttl = extract_min_ttl(&resp);
                self.cache.insert(q.qname, q.qtype, resp.clone(), ttl);
                rewrite_tx_id(&mut resp, q.tx_id);
                return Some(resp);
            }
        }

        None
    }

    pub async fn resolve_a_record(&self, hostname: &str, cfg: &DpiConfig) -> Option<IpAddr> {
        let query = build_dns_query(hostname, 1);
        let resp = self.resolve(&query, cfg).await?;
        extract_first_ip(&resp)
    }
}

fn fallback_alt_port_udp_dns(query: &[u8], cb: &dyn PlatformCallback) -> Option<Vec<u8>> {
    let servers = [
        SocketAddr::from(([208, 67, 222, 222], 5353)),
        SocketAddr::from(([77, 88, 8, 8], 1253)),
        SocketAddr::from(([9, 9, 9, 9], 53)),
    ];

    for server in servers {
        let sock = Socket::new(Domain::IPV4, Type::DGRAM, Some(Protocol::UDP)).ok()?;
        #[cfg(unix)]
        {
            use std::os::unix::io::AsRawFd;
            if !cb.protect_socket(sock.as_raw_fd()) {
                continue;
            }
        }
        #[cfg(not(unix))]
        {
            let _ = cb;
        }
        let _ = sock.set_read_timeout(Some(Duration::from_millis(1600)));
        let _ = sock.set_write_timeout(Some(Duration::from_millis(1600)));
        let std_udp: std::net::UdpSocket = sock.into();
        if std_udp.send_to(query, server).is_err() {
            continue;
        }
        let mut buf = [0u8; 4096];
        if let Ok((n, _)) = std_udp.recv_from(&mut buf) {
            if n >= 12 {
                return Some(buf[..n].to_vec());
            }
        }
    }

    None
}
