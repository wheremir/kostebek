use std::collections::HashMap;
use std::io;
use std::net::{IpAddr, Ipv4Addr, Ipv6Addr, SocketAddr};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, RwLock};
use std::time::{Duration, Instant};

use futures::{SinkExt, StreamExt};
use netstack_smoltcp::udp::{ReadHalf as UdpReadHalf, WriteHalf as UdpWriteHalf};
use netstack_smoltcp::{StackBuilder, TcpListener, TcpStream as TunTcpStream};
use socket2::{Domain, Protocol, Socket, Type};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::UdpSocket as TokioUdpSocket;
use tokio::sync::{mpsc, watch, Mutex, Notify, Semaphore};
use tokio::task::JoinHandle;

use crate::bypass::{
    connect_protected_tcp, escalation_chain, send_with_strategy, PlatformCallback, StrategyCache,
};
#[cfg(unix)]
use crate::bypass::set_socket_ttl_raw;
use crate::config::{DpiConfig, StrategyMode};
use crate::dns::DnsResolver;
use crate::http::{extract_http_host, is_http_request};
use crate::stats::EngineStats;
use crate::tls::{expected_tls_record_total_len, is_tls_client_hello, parse_client_hello};

const MAX_CONCURRENT_TCP: usize = 256;
const MAX_UDP_SESSIONS: usize = 128;
const UDP_SESSION_IDLE_SECS: u64 = 60;
const MAX_INITIAL_TLS_BYTES: usize = 16384;

pub struct VpnEngine {
    config: Arc<RwLock<DpiConfig>>,
    stats: Arc<EngineStats>,
    strategy_cache: Arc<StrategyCache>,
    dns_resolver: Arc<DnsResolver>,
    udp_reset_notify: Arc<Notify>,
    shutdown_tx: watch::Sender<bool>,
    tasks: Mutex<Vec<JoinHandle<()>>>,
}

impl VpnEngine {
    pub async fn start(
        tun_fd: i32,
        initial_config: DpiConfig,
        network_type: u8,
        cb: Arc<dyn PlatformCallback>,
    ) -> io::Result<Arc<Self>> {
        let cfg = initial_config.sanitized();
        let mtu = cfg.mtu as usize;
        let config = Arc::new(RwLock::new(cfg));
        let stats = Arc::new(EngineStats::new(network_type));
        let strategy_cache = Arc::new(StrategyCache::new());
        let dns_resolver = Arc::new(DnsResolver::new(cb.clone(), stats.clone()));
        let udp_reset_notify = Arc::new(Notify::new());
        let (shutdown_tx, shutdown_rx) = watch::channel(false);

        let (stack, runner_opt, udp_opt, tcp_opt) = StackBuilder::default()
            .enable_tcp(true)
            .enable_udp(true)
            .enable_icmp(true)
            .mtu(mtu)
            .tcp_recv_buffer_size(65536)
            .tcp_send_buffer_size(65536)
            .build()?;

        let engine = Arc::new(Self {
            config: config.clone(),
            stats: stats.clone(),
            strategy_cache: strategy_cache.clone(),
            dns_resolver: dns_resolver.clone(),
            udp_reset_notify: udp_reset_notify.clone(),
            shutdown_tx,
            tasks: Mutex::new(Vec::new()),
        });

        let mut handles = Vec::new();
        let (icmp_tx, mut icmp_rx) = mpsc::channel::<Vec<u8>>(128);

        #[cfg(unix)]
        {
            use std::os::unix::io::{AsRawFd, FromRawFd, OwnedFd};
            use tokio::io::unix::AsyncFd;

            let owned_fd = unsafe { OwnedFd::from_raw_fd(tun_fd) };
            let flags = unsafe { libc::fcntl(owned_fd.as_raw_fd(), libc::F_GETFL) };
            if flags >= 0 {
                unsafe { libc::fcntl(owned_fd.as_raw_fd(), libc::F_SETFL, flags | libc::O_NONBLOCK) };
            }
            let tun_async = Arc::new(AsyncFd::new(owned_fd)?);
            let (mut stack_sink, mut stack_stream) = stack.split();

            let tun_read_fd = tun_async.clone();
            let mut sd_read = shutdown_rx.clone();
            handles.push(tokio::spawn(async move {
                let mut buf = vec![0u8; 65536];
                loop {
                    tokio::select! {
                        _ = sd_read.changed() => {
                            if *sd_read.borrow() {
                                break;
                            }
                        }
                        ready_res = tun_read_fd.readable() => {
                            let mut guard = match ready_res {
                                Ok(g) => g,
                                Err(_) => break,
                            };
                            match guard.try_io(|inner| {
                                let n = unsafe {
                                    libc::read(
                                        inner.get_ref().as_raw_fd(),
                                        buf.as_mut_ptr().cast(),
                                        buf.len(),
                                    )
                                };
                                if n < 0 {
                                    Err(io::Error::last_os_error())
                                } else {
                                    Ok(n as usize)
                                }
                            }) {
                                Ok(Ok(0)) => break,
                                Ok(Ok(n)) => {
                                    let frame = buf[..n].to_vec();
                                    if stack_sink.send(frame).await.is_err() {
                                        break;
                                    }
                                }
                                Ok(Err(e)) if e.kind() == io::ErrorKind::WouldBlock => continue,
                                Ok(Err(_)) => break,
                                Err(_) => continue,
                            }
                        }
                    }
                }
            }));

            let tun_write_fd = tun_async;
            let mut sd_write = shutdown_rx.clone();
            handles.push(tokio::spawn(async move {
                let mut icmp_open = true;
                loop {
                    let pkt = tokio::select! {
                        _ = sd_write.changed() => {
                            if *sd_write.borrow() {
                                break;
                            }
                            continue;
                        }
                        next_pkt = stack_stream.next() => {
                            match next_pkt {
                                Some(Ok(p)) => p,
                                _ => break,
                            }
                        }
                        icmp_pkt = icmp_rx.recv(), if icmp_open => {
                            match icmp_pkt {
                                Some(p) => p,
                                None => {
                                    icmp_open = false;
                                    continue;
                                }
                            }
                        }
                    };
                    let mut written = 0usize;
                    while written < pkt.len() {
                        let mut guard = tokio::select! {
                            _ = sd_write.changed() => {
                                if *sd_write.borrow() {
                                    return;
                                }
                                continue;
                            }
                            res = tun_write_fd.writable() => match res {
                                Ok(g) => g,
                                Err(_) => return,
                            }
                        };
                        match guard.try_io(|inner| {
                            let n = unsafe {
                                libc::write(
                                    inner.get_ref().as_raw_fd(),
                                    pkt[written..].as_ptr().cast(),
                                    pkt.len() - written,
                                )
                            };
                            if n < 0 {
                                Err(io::Error::last_os_error())
                            } else {
                                Ok(n as usize)
                            }
                        }) {
                            Ok(Ok(n)) => {
                                written += n;
                                if n == 0 {
                                    break;
                                }
                            }
                            Ok(Err(e)) if e.kind() == io::ErrorKind::WouldBlock => continue,
                            Ok(Err(_)) => break,
                            Err(_) => continue,
                        }
                    }
                }
            }));
        }

        #[cfg(not(unix))]
        {
            let _ = (tun_fd, stack, &mut icmp_rx);
        }

        if let Some(runner) = runner_opt {
            let mut sd_runner = shutdown_rx.clone();
            handles.push(tokio::spawn(async move {
                tokio::select! {
                    _ = sd_runner.changed() => {}
                    _ = runner => {}
                }
            }));
        }

        if let Some(tcp_listener) = tcp_opt {
            let mut sd_tcp = shutdown_rx.clone();
            let cfg_clone = config.clone();
            let stats_clone = stats.clone();
            let cache_clone = strategy_cache.clone();
            let dns_clone = dns_resolver.clone();
            let cb_clone = cb.clone();
            handles.push(tokio::spawn(async move {
                run_tcp_loop(
                    tcp_listener,
                    cfg_clone,
                    stats_clone,
                    cache_clone,
                    dns_clone,
                    cb_clone,
                    &mut sd_tcp,
                )
                .await;
            }));
        }

        if let Some(udp_socket) = udp_opt {
            let mut sd_udp = shutdown_rx.clone();
            let cfg_clone = config.clone();
            let stats_clone = stats.clone();
            let dns_clone = dns_resolver.clone();
            let cb_clone = cb;
            let reset_clone = udp_reset_notify;
            let icmp_clone = icmp_tx;
            handles.push(tokio::spawn(async move {
                let (udp_read, udp_write) = udp_socket.split();
                run_udp_loop(
                    udp_read,
                    udp_write,
                    cfg_clone,
                    stats_clone,
                    dns_clone,
                    cb_clone,
                    reset_clone,
                    icmp_clone,
                    &mut sd_udp,
                )
                .await;
            }));
        }

        {
            let mut guard = engine.tasks.lock().await;
            *guard = handles;
        }

        Ok(engine)
    }

    pub fn update_config(&self, new_config: DpiConfig, network_type: u8) {
        self.stats.network_type.store(network_type, Ordering::Relaxed);
        if let Ok(mut guard) = self.config.write() {
            *guard = new_config.sanitized();
        }
    }

    pub fn on_network_changed(&self, new_config: DpiConfig, network_type: u8) {
        self.update_config(new_config, network_type);
        self.strategy_cache.clear();
        self.dns_resolver.clear_cache();
        self.udp_reset_notify.notify_waiters();
    }

    pub fn stats(&self) -> &Arc<EngineStats> {
        &self.stats
    }

    pub async fn stop(&self) {
        let _ = self.shutdown_tx.send(true);
        self.udp_reset_notify.notify_waiters();
        let mut guard = self.tasks.lock().await;
        for handle in guard.drain(..) {
            handle.abort();
        }
    }
}

async fn run_tcp_loop(
    mut listener: TcpListener,
    config: Arc<RwLock<DpiConfig>>,
    stats: Arc<EngineStats>,
    strategy_cache: Arc<StrategyCache>,
    dns_resolver: Arc<DnsResolver>,
    cb: Arc<dyn PlatformCallback>,
    shutdown_rx: &mut watch::Receiver<bool>,
) {
    let sem = Arc::new(Semaphore::new(MAX_CONCURRENT_TCP));
    loop {
        let item = tokio::select! {
            _ = shutdown_rx.changed() => {
                if *shutdown_rx.borrow() {
                    break;
                }
                continue;
            }
            item = listener.next() => item,
        };

        let (local_stream, _local_addr, remote_addr) = match item {
            Some(v) => v,
            None => break,
        };

        let permit = match sem.clone().try_acquire_owned() {
            Ok(p) => p,
            Err(_) => continue,
        };

        let cfg_snapshot = config
            .read()
            .map(|g| g.clone())
            .unwrap_or_default();
        let stats_c = stats.clone();
        let cache_c = strategy_cache.clone();
        let dns_c = dns_resolver.clone();
        let cb_c = cb.clone();

        tokio::spawn(async move {
            let _permit = permit;
            stats_c.active_tcp.fetch_add(1, Ordering::Relaxed);
            handle_tcp_connection(
                local_stream,
                remote_addr,
                cfg_snapshot,
                stats_c.clone(),
                cache_c,
                dns_c,
                cb_c,
            )
            .await;
            stats_c.active_tcp.fetch_sub(1, Ordering::Relaxed);
        });
    }
}

async fn handle_tcp_connection(
    mut local: TunTcpStream,
    remote_addr: SocketAddr,
    cfg: DpiConfig,
    stats: Arc<EngineStats>,
    strategy_cache: Arc<StrategyCache>,
    dns_resolver: Arc<DnsResolver>,
    cb: Arc<dyn PlatformCallback>,
) {
    if remote_addr.port() == 53 {
        handle_tcp_dns(local, cfg, dns_resolver).await;
        return;
    }

    let is_client_speaks_first = matches!(remote_addr.port(), 443 | 80 | 8443 | 8080 | 853);
    if !is_client_speaks_first {
        handle_generic_tcp(local, remote_addr, cfg, stats, cb).await;
        return;
    }

    let (initial_payload, is_complete_tls) = match read_initial_payload(&mut local).await {
        Some((p, c)) if !p.is_empty() => (p, c),
        _ => return,
    };

    let (is_dpi_candidate, domain_label) = classify_payload(&initial_payload, remote_addr);
    if !is_dpi_candidate || (is_tls_client_hello(&initial_payload) && !is_complete_tls) {
        if let Ok(mut remote) = connect_protected_tcp(remote_addr, cb.as_ref(), 3000).await {
            if remote.write_all(&initial_payload).await.is_ok() {
                let _ = remote.flush().await;
                relay_bidirectional(local, remote, &stats, initial_payload.len() as u64, 0).await;
            }
        }
        return;
    }

    let expect_tls = is_tls_client_hello(&initial_payload);
    let cache_key = domain_label.clone();
    let mut chain = escalation_chain(cfg.strategy, cfg.auto_escalate);
    if cfg.strategy == StrategyMode::SmartAuto || cfg.auto_escalate {
        if let Some(cached) = strategy_cache.get(&cache_key) {
            chain.retain(|&m| m != cached);
            chain.insert(0, cached);
        }
    }

    let mut first_resp = vec![0u8; 8192];
    for (idx, &mode) in chain.iter().enumerate() {
        let mut remote = match connect_protected_tcp(remote_addr, cb.as_ref(), 2500).await {
            Ok(s) => s,
            Err(e) => {
                if idx == 0 && is_hard_connect_error(&e) {
                    break;
                }
                continue;
            }
        };

        if send_with_strategy(&mut remote, &initial_payload, mode, &cfg)
            .await
            .is_err()
        {
            continue;
        }

        let read_res = tokio::time::timeout(
            Duration::from_millis(cfg.handshake_timeout_ms),
            remote.read(&mut first_resp),
        )
        .await;

        match read_res {
            Ok(Ok(n)) if n > 0 => {
                let valid_resp = !expect_tls || (first_resp[0] == 0x16 && (n < 2 || first_resp[1] == 0x03));
                if !valid_resp && idx + 1 < chain.len() {
                    continue;
                }
                if idx > 0 {
                    stats.auto_escalations.fetch_add(1, Ordering::Relaxed);
                }
                strategy_cache.insert(cache_key, mode);
                stats.record_bypass(domain_label, mode);
                if local.write_all(&first_resp[..n]).await.is_err() {
                    return;
                }
                let _ = local.flush().await;
                relay_bidirectional(
                    local,
                    remote,
                    &stats,
                    initial_payload.len() as u64,
                    n as u64,
                )
                .await;
                return;
            }
            _ => continue,
        }
    }
}

async fn handle_generic_tcp(
    mut local: TunTcpStream,
    remote_addr: SocketAddr,
    cfg: DpiConfig,
    stats: Arc<EngineStats>,
    cb: Arc<dyn PlatformCallback>,
) {
    let mut remote = match connect_protected_tcp(remote_addr, cb.as_ref(), 3000).await {
        Ok(s) => s,
        Err(_) => return,
    };

    let mut lbuf = [0u8; 4096];
    let mut rbuf = [0u8; 4096];

    tokio::select! {
        lres = local.read(&mut lbuf) => {
            match lres {
                Ok(0) | Err(_) => return,
                Ok(n) => {
                    let payload = &lbuf[..n];
                    let (is_dpi, domain) = classify_payload(payload, remote_addr);
                    let mode = if cfg.strategy == StrategyMode::SmartAuto {
                        StrategyMode::TlsRecSplit
                    } else {
                        cfg.strategy
                    };
                    if is_dpi {
                        if send_with_strategy(&mut remote, payload, mode, &cfg).await.is_err() {
                            return;
                        }
                        stats.record_bypass(domain, mode);
                    } else if remote.write_all(payload).await.is_err() {
                        return;
                    }
                    let _ = remote.flush().await;
                    relay_bidirectional(local, remote, &stats, n as u64, 0).await;
                }
            }
        }
        rres = remote.read(&mut rbuf) => {
            match rres {
                Ok(0) | Err(_) => return,
                Ok(n) => {
                    if local.write_all(&rbuf[..n]).await.is_err() {
                        return;
                    }
                    let _ = local.flush().await;
                    relay_bidirectional(local, remote, &stats, 0, n as u64).await;
                }
            }
        }
    }
}

async fn handle_tcp_dns(
    mut local: TunTcpStream,
    cfg: DpiConfig,
    dns_resolver: Arc<DnsResolver>,
) {
    let mut len_buf = [0u8; 2];
    while local.read_exact(&mut len_buf).await.is_ok() {
        let qlen = u16::from_be_bytes(len_buf) as usize;
        if qlen == 0 || qlen > 4096 {
            break;
        }
        let mut query = vec![0u8; qlen];
        if local.read_exact(&mut query).await.is_err() {
            break;
        }
        if let Some(resp) = dns_resolver.resolve(&query, &cfg).await {
            let rlen = (resp.len() as u16).to_be_bytes();
            if local.write_all(&rlen).await.is_err() || local.write_all(&resp).await.is_err() {
                break;
            }
            let _ = local.flush().await;
        } else {
            break;
        }
    }
}

async fn read_initial_payload(local: &mut TunTcpStream) -> Option<(Vec<u8>, bool)> {
    let mut buf = vec![0u8; MAX_INITIAL_TLS_BYTES];
    let first_n = tokio::time::timeout(Duration::from_secs(5), local.read(&mut buf))
        .await
        .ok()?
        .ok()?;
    if first_n == 0 {
        return None;
    }

    let mut total = first_n;
    if buf[0] == 0x16 {
        while total < 5 {
            match tokio::time::timeout(
                Duration::from_millis(500),
                local.read(&mut buf[total..5]),
            )
            .await
            {
                Ok(Ok(0)) | Ok(Err(_)) | Err(_) => break,
                Ok(Ok(n)) => total += n,
            }
        }
    }

    let mut is_complete = true;
    if let Some(expected_total) = expected_tls_record_total_len(&buf[..total]) {
        let target = expected_total.min(MAX_INITIAL_TLS_BYTES);
        while total < target {
            match tokio::time::timeout(
                Duration::from_millis(600),
                local.read(&mut buf[total..target]),
            )
            .await
            {
                Ok(Ok(0)) | Ok(Err(_)) | Err(_) => break,
                Ok(Ok(n)) => total += n,
            }
        }
        is_complete = total >= expected_total;
    }

    buf.truncate(total);
    Some((buf, is_complete))
}

fn classify_payload(payload: &[u8], remote_addr: SocketAddr) -> (bool, String) {
    if is_tls_client_hello(payload) {
        let domain = parse_client_hello(payload)
            .map(|info| info.sni)
            .unwrap_or_else(|| remote_addr.ip().to_string());
        return (true, domain);
    }
    if is_http_request(payload) {
        let domain = extract_http_host(payload)
            .map(|(h, _, _)| h)
            .unwrap_or_else(|| remote_addr.ip().to_string());
        return (true, domain);
    }
    (false, remote_addr.ip().to_string())
}

fn is_hard_connect_error(e: &io::Error) -> bool {
    if matches!(
        e.kind(),
        io::ErrorKind::ConnectionRefused
            | io::ErrorKind::PermissionDenied
            | io::ErrorKind::AddrNotAvailable
            | io::ErrorKind::NetworkUnreachable
            | io::ErrorKind::HostUnreachable
    ) {
        return true;
    }
    #[cfg(unix)]
    {
        matches!(
            e.raw_os_error(),
            Some(libc::ENETUNREACH | libc::EHOSTUNREACH)
        )
    }
    #[cfg(not(unix))]
    {
        false
    }
}

async fn relay_bidirectional(
    mut local: TunTcpStream,
    mut remote: tokio::net::TcpStream,
    stats: &EngineStats,
    initial_tx: u64,
    initial_rx: u64,
) {
    stats.bytes_tx.fetch_add(initial_tx, Ordering::Relaxed);
    stats.bytes_rx.fetch_add(initial_rx, Ordering::Relaxed);
    if let Ok((tx, rx)) = tokio::io::copy_bidirectional(&mut local, &mut remote).await {
        stats.bytes_tx.fetch_add(tx, Ordering::Relaxed);
        stats.bytes_rx.fetch_add(rx, Ordering::Relaxed);
    }
}

struct UdpSession {
    socket: Arc<TokioUdpSocket>,
    last_active: Arc<AtomicU64>,
    reader_handle: JoinHandle<()>,
    fake_sent: bool,
}

#[allow(clippy::too_many_arguments)]
async fn run_udp_loop(
    mut udp_read: UdpReadHalf,
    udp_write: UdpWriteHalf,
    config: Arc<RwLock<DpiConfig>>,
    stats: Arc<EngineStats>,
    dns_resolver: Arc<DnsResolver>,
    cb: Arc<dyn PlatformCallback>,
    reset_notify: Arc<Notify>,
    icmp_tx: mpsc::Sender<Vec<u8>>,
    shutdown_rx: &mut watch::Receiver<bool>,
) {
    let write_half = Arc::new(Mutex::new(udp_write));
    let mut sessions: HashMap<(SocketAddr, bool), UdpSession> = HashMap::new();
    let started_at = Instant::now();
    let mut sweep_interval = tokio::time::interval(Duration::from_secs(15));

    loop {
        tokio::select! {
            _ = shutdown_rx.changed() => {
                if *shutdown_rx.borrow() {
                    break;
                }
            }
            _ = reset_notify.notified() => {
                clear_udp_sessions(&mut sessions, &stats);
            }
            _ = sweep_interval.tick() => {
                let now_secs = started_at.elapsed().as_secs();
                sessions.retain(|_, sess| {
                    let idle = now_secs.saturating_sub(sess.last_active.load(Ordering::Relaxed));
                    if idle > UDP_SESSION_IDLE_SECS {
                        sess.reader_handle.abort();
                        stats.active_udp.fetch_sub(1, Ordering::Relaxed);
                        false
                    } else {
                        true
                    }
                });
            }
            msg = udp_read.next() => {
                let (data, local_src, remote_dst) = match msg {
                    Some(m) => m,
                    None => break,
                };

                let cfg = config.read().map(|g| g.clone()).unwrap_or_default();

                if remote_dst.port() == 53 {
                    let dns_c = dns_resolver.clone();
                    let write_c = write_half.clone();
                    let stats_c = stats.clone();
                    tokio::spawn(async move {
                        if let Some(resp) = dns_c.resolve(&data, &cfg).await {
                            stats_c.bytes_tx.fetch_add(data.len() as u64, Ordering::Relaxed);
                            stats_c.bytes_rx.fetch_add(resp.len() as u64, Ordering::Relaxed);
                            let mut w = write_c.lock().await;
                            let _ = w.send((resp, remote_dst, local_src)).await;
                        }
                    });
                    continue;
                }

                if remote_dst.port() == 443 && cfg.block_quic {
                    stats.quic_blocked.fetch_add(1, Ordering::Relaxed);
                    if let Some(icmp_pkt) = build_icmp_port_unreachable(local_src, remote_dst, &data) {
                        let _ = icmp_tx.try_send(icmp_pkt);
                    }
                    continue;
                }

                let is_v6 = remote_dst.is_ipv6();
                let key = (local_src, is_v6);
                let now_secs = started_at.elapsed().as_secs();

                if !sessions.contains_key(&key) {
                    if sessions.len() >= MAX_UDP_SESSIONS {
                        if let Some(oldest_key) = sessions
                            .iter()
                            .min_by_key(|(_, s)| s.last_active.load(Ordering::Relaxed))
                            .map(|(k, _)| *k)
                        {
                            if let Some(old) = sessions.remove(&oldest_key) {
                                old.reader_handle.abort();
                                stats.active_udp.fetch_sub(1, Ordering::Relaxed);
                            }
                        }
                    }

                    if let Ok(sock) = create_protected_udp_socket(is_v6, cb.as_ref()) {
                        let last_active = Arc::new(AtomicU64::new(now_secs));
                        let sock_read = sock.clone();
                        let last_c = last_active.clone();
                        let write_c = write_half.clone();
                        let stats_c = stats.clone();
                        let mut sd_child = shutdown_rx.clone();

                        let reader_handle = tokio::spawn(async move {
                            let mut buf = vec![0u8; 4096];
                            loop {
                                tokio::select! {
                                    _ = sd_child.changed() => {
                                        if *sd_child.borrow() {
                                            break;
                                        }
                                    }
                                    res = sock_read.recv_from(&mut buf) => {
                                        match res {
                                            Ok((n, peer)) => {
                                                last_c.store(started_at.elapsed().as_secs(), Ordering::Relaxed);
                                                stats_c.bytes_rx.fetch_add(n as u64, Ordering::Relaxed);
                                                let mut w = write_c.lock().await;
                                                if w.send((buf[..n].to_vec(), peer, local_src)).await.is_err() {
                                                    break;
                                                }
                                            }
                                            Err(_) => break,
                                        }
                                    }
                                }
                            }
                        });

                        stats.active_udp.fetch_add(1, Ordering::Relaxed);
                        sessions.insert(
                            key,
                            UdpSession {
                                socket: sock,
                                last_active,
                                reader_handle,
                                fake_sent: false,
                            },
                        );
                    }
                }

                if let Some(sess) = sessions.get_mut(&key) {
                    sess.last_active.store(now_secs, Ordering::Relaxed);
                    if cfg.udp_fake_burst && !sess.fake_sent && remote_dst.port() >= 1024 {
                        sess.fake_sent = true;
                        send_udp_fake_burst(&sess.socket, remote_dst, is_v6, cfg.disorder_ttl).await;
                    }
                    if sess.socket.send_to(&data, remote_dst).await.is_ok() {
                        stats.bytes_tx.fetch_add(data.len() as u64, Ordering::Relaxed);
                    }
                }
            }
        }
    }

    clear_udp_sessions(&mut sessions, &stats);
}

fn clear_udp_sessions(sessions: &mut HashMap<(SocketAddr, bool), UdpSession>, stats: &EngineStats) {
    for (_, sess) in sessions.drain() {
        sess.reader_handle.abort();
        stats.active_udp.fetch_sub(1, Ordering::Relaxed);
    }
}

fn create_protected_udp_socket(
    is_v6: bool,
    cb: &dyn PlatformCallback,
) -> io::Result<Arc<TokioUdpSocket>> {
    let domain = if is_v6 { Domain::IPV6 } else { Domain::IPV4 };
    let sock = Socket::new(domain, Type::DGRAM, Some(Protocol::UDP))?;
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

    let bind_addr = if is_v6 {
        SocketAddr::new(IpAddr::V6(Ipv6Addr::UNSPECIFIED), 0)
    } else {
        SocketAddr::new(IpAddr::V4(Ipv4Addr::UNSPECIFIED), 0)
    };
    sock.bind(&socket2::SockAddr::from(bind_addr))?;
    sock.set_nonblocking(true)?;
    let std_udp: std::net::UdpSocket = sock.into();
    Ok(Arc::new(TokioUdpSocket::from_std(std_udp)?))
}

async fn send_udp_fake_burst(
    sock: &TokioUdpSocket,
    remote_dst: SocketAddr,
    is_v6: bool,
    ttl: u8,
) {
    #[cfg(unix)]
    {
        use std::os::unix::io::AsRawFd;
        set_socket_ttl_raw(sock.as_raw_fd(), is_v6, ttl.clamp(1, 12) as i32);
        let dummy = [0u8; 16];
        let _ = sock.send_to(&dummy, remote_dst).await;
        set_socket_ttl_raw(sock.as_raw_fd(), is_v6, 64);
        tokio::time::sleep(Duration::from_millis(2)).await;
    }
    #[cfg(not(unix))]
    {
        let _ = (sock, remote_dst, is_v6, ttl);
    }
}

pub fn internet_checksum(data: &[u8]) -> u16 {
    let mut sum = 0u32;
    let mut chunks = data.chunks_exact(2);
    for chunk in &mut chunks {
        sum += u16::from_be_bytes([chunk[0], chunk[1]]) as u32;
    }
    if let Some(&rem) = chunks.remainder().first() {
        sum += (rem as u32) << 8;
    }
    while (sum >> 16) != 0 {
        sum = (sum & 0xFFFF) + (sum >> 16);
    }
    !(sum as u16)
}

pub fn build_icmp_port_unreachable(
    local_src: SocketAddr,
    remote_dst: SocketAddr,
    udp_payload: &[u8],
) -> Option<Vec<u8>> {
    match (local_src, remote_dst) {
        (SocketAddr::V4(src_v4), SocketAddr::V4(dst_v4)) => {
            let quoted_payload = &udp_payload[..udp_payload.len().min(8)];
            let orig_udp_len = (8usize.saturating_add(udp_payload.len())).min(u16::MAX as usize) as u16;
            let orig_ip_len = (20usize.saturating_add(orig_udp_len as usize)).min(u16::MAX as usize) as u16;

            let mut quoted_ip = [0u8; 20];
            quoted_ip[0] = 0x45;
            quoted_ip[2..4].copy_from_slice(&orig_ip_len.to_be_bytes());
            quoted_ip[4..6].copy_from_slice(&[0x00, 0x01]);
            quoted_ip[8] = 64;
            quoted_ip[9] = 17;
            quoted_ip[12..16].copy_from_slice(&src_v4.ip().octets());
            quoted_ip[16..20].copy_from_slice(&dst_v4.ip().octets());
            let qip_csum = internet_checksum(&quoted_ip);
            quoted_ip[10..12].copy_from_slice(&qip_csum.to_be_bytes());

            let icmp_len = 8 + 20 + 8 + quoted_payload.len();
            let total_len = (20 + icmp_len) as u16;

            let mut pkt = Vec::with_capacity(total_len as usize);
            pkt.extend_from_slice(&[0x45, 0x00]);
            pkt.extend_from_slice(&total_len.to_be_bytes());
            pkt.extend_from_slice(&[0x00, 0x02, 0x00, 0x00, 64, 1, 0, 0]);
            pkt.extend_from_slice(&dst_v4.ip().octets());
            pkt.extend_from_slice(&src_v4.ip().octets());
            let ip_csum = internet_checksum(&pkt[..20]);
            pkt[10..12].copy_from_slice(&ip_csum.to_be_bytes());

            let icmp_start = pkt.len();
            pkt.extend_from_slice(&[3, 3, 0, 0, 0, 0, 0, 0]);
            pkt.extend_from_slice(&quoted_ip);
            pkt.extend_from_slice(&src_v4.port().to_be_bytes());
            pkt.extend_from_slice(&dst_v4.port().to_be_bytes());
            pkt.extend_from_slice(&orig_udp_len.to_be_bytes());
            pkt.extend_from_slice(&[0, 0]);
            pkt.extend_from_slice(quoted_payload);
            let icmp_csum = internet_checksum(&pkt[icmp_start..]);
            pkt[icmp_start + 2..icmp_start + 4].copy_from_slice(&icmp_csum.to_be_bytes());

            Some(pkt)
        }
        (SocketAddr::V6(src_v6), SocketAddr::V6(dst_v6)) => {
            let quoted_payload = &udp_payload[..udp_payload.len().min(64)];
            let orig_udp_len = (8usize.saturating_add(udp_payload.len())).min(u16::MAX as usize) as u16;
            let icmp6_len = 8 + 40 + 8 + quoted_payload.len();

            let mut pkt = Vec::with_capacity(40 + icmp6_len);
            pkt.extend_from_slice(&[0x60, 0x00, 0x00, 0x00]);
            pkt.extend_from_slice(&(icmp6_len as u16).to_be_bytes());
            pkt.extend_from_slice(&[58, 64]);
            pkt.extend_from_slice(&dst_v6.ip().octets());
            pkt.extend_from_slice(&src_v6.ip().octets());

            let icmp_start = pkt.len();
            pkt.extend_from_slice(&[1, 4, 0, 0, 0, 0, 0, 0]);
            pkt.extend_from_slice(&[0x60, 0x00, 0x00, 0x00]);
            pkt.extend_from_slice(&orig_udp_len.to_be_bytes());
            pkt.extend_from_slice(&[17, 64]);
            pkt.extend_from_slice(&src_v6.ip().octets());
            pkt.extend_from_slice(&dst_v6.ip().octets());
            pkt.extend_from_slice(&src_v6.port().to_be_bytes());
            pkt.extend_from_slice(&dst_v6.port().to_be_bytes());
            pkt.extend_from_slice(&orig_udp_len.to_be_bytes());
            pkt.extend_from_slice(&[0, 0]);
            pkt.extend_from_slice(quoted_payload);

            let mut pseudo = Vec::with_capacity(40 + icmp6_len);
            pseudo.extend_from_slice(&dst_v6.ip().octets());
            pseudo.extend_from_slice(&src_v6.ip().octets());
            pseudo.extend_from_slice(&(icmp6_len as u32).to_be_bytes());
            pseudo.extend_from_slice(&[0, 0, 0, 58]);
            pseudo.extend_from_slice(&pkt[icmp_start..]);
            let icmp6_csum = internet_checksum(&pseudo);
            pkt[icmp_start + 2..icmp_start + 4].copy_from_slice(&icmp6_csum.to_be_bytes());

            Some(pkt)
        }
        _ => None,
    }
}
