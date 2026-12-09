use std::collections::HashMap;
use std::io;
use std::net::{IpAddr, SocketAddr};
use std::sync::Mutex;
use std::time::{Duration, Instant};

use socket2::{Domain, Protocol, Socket, Type};
use tokio::io::AsyncWriteExt;
use tokio::net::TcpStream;

use crate::config::{DpiConfig, StrategyMode};
use crate::http::{is_http_request, mangle_http_request};
use crate::tls::{
    compute_split_offset, is_tls_client_hello, parse_client_hello, split_tls_record,
    split_tls_record_multi,
};

const STRATEGY_CACHE_TTL_SECS: u64 = 600;
const STRATEGY_CACHE_MAX_ENTRIES: usize = 512;

pub trait PlatformCallback: Send + Sync {
    fn protect_socket(&self, fd: i32) -> bool;
    fn resolve_doh(&self, query: &[u8], provider_url: &str) -> Option<Vec<u8>>;
}

pub struct StrategyCache {
    map: Mutex<HashMap<String, (StrategyMode, Instant)>>,
}

impl Default for StrategyCache {
    fn default() -> Self {
        Self::new()
    }
}

impl StrategyCache {
    pub fn new() -> Self {
        Self {
            map: Mutex::new(HashMap::new()),
        }
    }

    pub fn get(&self, key: &str) -> Option<StrategyMode> {
        let mut guard = self.map.lock().ok()?;
        if let Some((mode, expires_at)) = guard.get(key) {
            if Instant::now() < *expires_at {
                return Some(*mode);
            }
            guard.remove(key);
        }
        None
    }

    pub fn insert(&self, key: String, mode: StrategyMode) {
        if key.is_empty() {
            return;
        }
        if let Ok(mut guard) = self.map.lock() {
            let now = Instant::now();
            if guard.len() >= STRATEGY_CACHE_MAX_ENTRIES {
                guard.retain(|_, (_, exp)| *exp > now);
                if guard.len() >= STRATEGY_CACHE_MAX_ENTRIES {
                    guard.clear();
                }
            }
            guard.insert(key, (mode, now + Duration::from_secs(STRATEGY_CACHE_TTL_SECS)));
        }
    }

    pub fn clear(&self) {
        if let Ok(mut guard) = self.map.lock() {
            guard.clear();
        }
    }
}

pub fn escalation_chain(initial: StrategyMode, auto_escalate: bool) -> Vec<StrategyMode> {
    let default_order = [
        StrategyMode::TlsRecSplit,
        StrategyMode::MultiTlsRecSplit,
        StrategyMode::OobTlsRecSplit,
        StrategyMode::DisorderTlsRecSplit,
        StrategyMode::DisorderOnly,
    ];

    if initial == StrategyMode::SmartAuto {
        return default_order.to_vec();
    }

    if !auto_escalate {
        return vec![initial];
    }

    let mut chain = vec![initial];
    for mode in default_order {
        if !chain.contains(&mode) {
            chain.push(mode);
        }
    }
    chain
}

pub async fn connect_protected_tcp(
    dst: SocketAddr,
    cb: &dyn PlatformCallback,
    timeout_ms: u64,
) -> io::Result<TcpStream> {
    let domain = match dst {
        SocketAddr::V4(_) => Domain::IPV4,
        SocketAddr::V6(_) => Domain::IPV6,
    };
    let sock = Socket::new(domain, Type::STREAM, Some(Protocol::TCP))?;
    #[cfg(unix)]
    {
        use std::os::unix::io::AsRawFd;
        if !cb.protect_socket(sock.as_raw_fd()) {
            return Err(io::Error::new(
                io::ErrorKind::PermissionDenied,
                "protect_socket returned false",
            ));
        }
    }
    #[cfg(not(unix))]
    {
        let _ = cb;
    }

    let _ = sock.set_nodelay(true);
    sock.set_nonblocking(true)?;

    let addr = socket2::SockAddr::from(dst);
    match sock.connect(&addr) {
        Ok(()) => {}
        Err(e) if is_in_progress(&e) => {}
        Err(e) => return Err(e),
    }

    let std_stream: std::net::TcpStream = sock.into();
    let tokio_stream = TcpStream::from_std(std_stream)?;

    tokio::time::timeout(Duration::from_millis(timeout_ms), tokio_stream.writable())
        .await
        .map_err(|_| io::Error::new(io::ErrorKind::TimedOut, "TCP connect timeout"))??;

    if let Some(err) = tokio_stream.take_error()? {
        return Err(err);
    }

    Ok(tokio_stream)
}

fn is_in_progress(e: &io::Error) -> bool {
    if e.kind() == io::ErrorKind::WouldBlock {
        return true;
    }
    #[cfg(unix)]
    {
        matches!(e.raw_os_error(), Some(libc::EINPROGRESS))
    }
    #[cfg(windows)]
    {
        matches!(e.raw_os_error(), Some(10035 | 10036))
    }
}

pub async fn send_with_strategy(
    stream: &mut TcpStream,
    payload: &[u8],
    mode: StrategyMode,
    cfg: &DpiConfig,
) -> io::Result<()> {
    if payload.is_empty() || mode == StrategyMode::Direct {
        stream.write_all(payload).await?;
        stream.flush().await?;
        return Ok(());
    }

    if is_tls_client_hello(payload) {
        return send_tls_with_strategy(stream, payload, mode, cfg).await;
    }

    if is_http_request(payload) {
        return send_http_with_strategy(stream, payload, mode, cfg).await;
    }

    stream.write_all(payload).await?;
    stream.flush().await?;
    Ok(())
}

async fn send_tls_with_strategy(
    stream: &mut TcpStream,
    payload: &[u8],
    mode: StrategyMode,
    cfg: &DpiConfig,
) -> io::Result<()> {
    let info = parse_client_hello(payload);
    let split_at = compute_split_offset(payload, info.as_ref(), cfg.split_position);
    let delay = Duration::from_millis(cfg.split_delay_ms);

    match mode {
        StrategyMode::Direct => {
            stream.write_all(payload).await?;
        }
        StrategyMode::SmartAuto | StrategyMode::TlsRecSplit => {
            let (p1, p2) = if cfg.tls_record_split {
                split_tls_record(payload, split_at)
                    .unwrap_or_else(|| split_raw_at(payload, split_at))
            } else {
                split_raw_at(payload, split_at)
            };
            stream.write_all(&p1).await?;
            stream.flush().await?;
            if !delay.is_zero() {
                tokio::time::sleep(delay).await;
            }
            stream.write_all(&p2).await?;
        }
        StrategyMode::MultiTlsRecSplit => {
            let mut points = vec![6];
            if let Some(ref i) = info {
                points.push(i.sni_offset);
                if i.sni_len > 2 {
                    points.push(i.sni_offset + (i.sni_len / 2));
                }
                points.push(i.sni_offset + i.sni_len);
            } else {
                points.push(split_at);
            }
            let segments = if cfg.tls_record_split {
                split_tls_record_multi(payload, &points)
                    .unwrap_or_else(|| vec![payload[..split_at].to_vec(), payload[split_at..].to_vec()])
            } else {
                vec![payload[..split_at].to_vec(), payload[split_at..].to_vec()]
            };
            for (idx, seg) in segments.iter().enumerate() {
                stream.write_all(seg).await?;
                stream.flush().await?;
                if idx + 1 < segments.len() && !delay.is_zero() {
                    tokio::time::sleep(delay).await;
                }
            }
        }
        StrategyMode::OobTlsRecSplit => {
            let (p1, p2) = if cfg.tls_record_split {
                split_tls_record(payload, split_at)
                    .unwrap_or_else(|| split_raw_at(payload, split_at))
            } else {
                split_raw_at(payload, split_at)
            };
            stream.write_all(&p1).await?;
            stream.flush().await?;
            send_oob_byte(stream).await?;
            if !delay.is_zero() {
                tokio::time::sleep(delay).await;
            }
            stream.write_all(&p2).await?;
        }
        StrategyMode::DisorderTlsRecSplit => {
            let (p1, p2) = if cfg.tls_record_split {
                split_tls_record(payload, split_at)
                    .unwrap_or_else(|| split_raw_at(payload, split_at))
            } else {
                split_raw_at(payload, split_at)
            };
            send_disorder_pair(stream, &p1, &p2, cfg.disorder_ttl).await?;
        }
        StrategyMode::DisorderOnly => {
            let (p1, p2) = split_raw_at(payload, split_at);
            send_disorder_pair(stream, &p1, &p2, cfg.disorder_ttl).await?;
        }
    }

    stream.flush().await?;
    Ok(())
}

async fn send_http_with_strategy(
    stream: &mut TcpStream,
    payload: &[u8],
    mode: StrategyMode,
    cfg: &DpiConfig,
) -> io::Result<()> {
    let (mangled, split_opt) = mangle_http_request(payload, cfg.http_host_mix, cfg.http_remove_space);
    let split_at = split_opt
        .unwrap_or_else(|| (mangled.len() / 2).max(1))
        .clamp(1, mangled.len().saturating_sub(1).max(1));
    let (p1, p2) = split_raw_at(&mangled, split_at);
    let delay = Duration::from_millis(cfg.split_delay_ms);

    match mode {
        StrategyMode::DisorderTlsRecSplit | StrategyMode::DisorderOnly => {
            send_disorder_pair(stream, &p1, &p2, cfg.disorder_ttl).await?;
        }
        StrategyMode::OobTlsRecSplit => {
            stream.write_all(&p1).await?;
            stream.flush().await?;
            send_oob_byte(stream).await?;
            if !delay.is_zero() {
                tokio::time::sleep(delay).await;
            }
            stream.write_all(&p2).await?;
        }
        _ => {
            stream.write_all(&p1).await?;
            stream.flush().await?;
            if !delay.is_zero() {
                tokio::time::sleep(delay).await;
            }
            stream.write_all(&p2).await?;
        }
    }

    stream.flush().await?;
    Ok(())
}

fn split_raw_at(data: &[u8], split_at: usize) -> (Vec<u8>, Vec<u8>) {
    if data.len() < 2 {
        return (data.to_vec(), Vec::new());
    }
    let idx = split_at.clamp(1, data.len() - 1);
    (data[..idx].to_vec(), data[idx..].to_vec())
}

async fn send_oob_byte(stream: &TcpStream) -> io::Result<()> {
    #[cfg(unix)]
    {
        use std::os::unix::io::AsRawFd;
        use tokio::io::Interest;
        let byte = [b'a'];
        stream
            .async_io(Interest::WRITABLE, || {
                let rc = unsafe {
                    libc::send(
                        stream.as_raw_fd(),
                        byte.as_ptr().cast(),
                        byte.len(),
                        libc::MSG_OOB,
                    )
                };
                if rc < 0 {
                    Err(io::Error::last_os_error())
                } else {
                    Ok(())
                }
            })
            .await?;
    }
    #[cfg(not(unix))]
    {
        let _ = stream;
    }
    Ok(())
}

async fn send_disorder_pair(
    stream: &mut TcpStream,
    p1: &[u8],
    p2: &[u8],
    disorder_ttl: u8,
) -> io::Result<()> {
    let peer_ip = stream.peer_addr().map(|a| a.ip()).unwrap_or(IpAddr::V4(std::net::Ipv4Addr::UNSPECIFIED));
    set_socket_ttl(stream, peer_ip, disorder_ttl.clamp(1, 12) as i32);
    let write_res = async {
        stream.write_all(p1).await?;
        stream.flush().await?;
        Ok::<(), io::Error>(())
    }
    .await;
    tokio::time::sleep(Duration::from_millis(5)).await;
    set_socket_ttl(stream, peer_ip, 64);
    write_res?;
    if !p2.is_empty() {
        stream.write_all(p2).await?;
    }
    Ok(())
}

pub fn set_socket_ttl_raw(fd: i32, is_ipv6: bool, ttl: i32) {
    #[cfg(unix)]
    unsafe {
        let val = ttl as libc::c_int;
        let len = std::mem::size_of::<libc::c_int>() as libc::socklen_t;
        if is_ipv6 {
            libc::setsockopt(
                fd,
                libc::IPPROTO_IPV6,
                libc::IPV6_UNICAST_HOPS,
                (&val as *const libc::c_int).cast(),
                len,
            );
        } else {
            libc::setsockopt(
                fd,
                libc::IPPROTO_IP,
                libc::IP_TTL,
                (&val as *const libc::c_int).cast(),
                len,
            );
        }
    }
    #[cfg(not(unix))]
    {
        let _ = (fd, is_ipv6, ttl);
    }
}

fn set_socket_ttl(stream: &TcpStream, peer_ip: IpAddr, ttl: i32) {
    #[cfg(unix)]
    {
        use std::os::unix::io::AsRawFd;
        set_socket_ttl_raw(stream.as_raw_fd(), peer_ip.is_ipv6(), ttl);
    }
    #[cfg(not(unix))]
    {
        let _ = (stream, peer_ip, ttl);
    }
}
