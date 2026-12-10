use std::net::{IpAddr, SocketAddr};
use std::sync::Arc;
use std::time::{Duration, Instant};

use futures::future::join_all;
use serde::{Deserialize, Serialize};
use tokio::io::AsyncReadExt;

use crate::bypass::{connect_protected_tcp, send_with_strategy, PlatformCallback};
use crate::config::{DpiConfig, StrategyMode};
use crate::dns::DnsResolver;
use crate::stats::EngineStats;
use crate::tls::{build_probe_client_hello, is_server_hello};

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AutoTuneResult {
    pub strategy: StrategyMode,
    pub latency_ms: u64,
    pub passed: usize,
    pub total: usize,
    pub probed_domain: String,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct DiagnosticTargetResult {
    pub domain: String,
    pub strategy: StrategyMode,
    pub success: bool,
    pub latency_ms: u64,
    pub error: Option<String>,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct StrategyTestResult {
    pub strategy: StrategyMode,
    pub passed: usize,
    pub total: usize,
    pub avg_latency_ms: u64,
    pub results: Vec<DiagnosticTargetResult>,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct DiagnosticsReport {
    pub tested_domains: Vec<String>,
    pub strategies: Vec<StrategyTestResult>,
    pub recommended_strategy: StrategyMode,
}

pub async fn run_fast_auto_tune(
    cfg: DpiConfig,
    cb: Arc<dyn PlatformCallback>,
) -> AutoTuneResult {
    let primary_domain = "discord.com";
    let secondary_domain = "gateway.discord.gg";
    let control_domain = "www.google.com";
    let stats = Arc::new(EngineStats::default());
    let resolver = Arc::new(DnsResolver::new(cb.clone(), stats));

    let (ip1, ip2, ip_ctrl) = tokio::join!(
        resolver.resolve_a_record(primary_domain, &cfg),
        resolver.resolve_a_record(secondary_domain, &cfg),
        resolver.resolve_a_record(control_domain, &cfg),
    );

    let mut resolved: Vec<(String, IpAddr)> = Vec::with_capacity(2);
    if let Some(ip) = ip1 {
        resolved.push((primary_domain.to_string(), ip));
    }
    if let Some(ip) = ip2 {
        resolved.push((secondary_domain.to_string(), ip));
    }

    if resolved.is_empty() {
        return AutoTuneResult {
            strategy: StrategyMode::SmartAuto,
            latency_ms: 0,
            passed: 0,
            total: 2,
            probed_domain: primary_domain.to_string(),
        };
    }

    let total = resolved.len();
    let probed_domain = resolved[0].0.clone();

    let (r_tls, r_multi) = tokio::join!(
        evaluate_strategy_parallel(&resolved, StrategyMode::TlsRecSplit, &cfg, cb.as_ref(), 1400),
        evaluate_strategy_parallel(&resolved, StrategyMode::MultiTlsRecSplit, &cfg, cb.as_ref(), 1400),
    );

    if r_tls.1 == total {
        return finalize_auto_tune(
            r_tls.0,
            r_tls.1,
            total,
            r_tls.2,
            probed_domain,
            ip_ctrl,
            &cfg,
            cb.as_ref(),
        )
        .await;
    }
    if r_multi.1 == total {
        return finalize_auto_tune(
            r_multi.0,
            r_multi.1,
            total,
            r_multi.2,
            probed_domain,
            ip_ctrl,
            &cfg,
            cb.as_ref(),
        )
        .await;
    }

    let (r_dis, r_dis_only) = tokio::join!(
        evaluate_strategy_parallel(&resolved, StrategyMode::DisorderTlsRecSplit, &cfg, cb.as_ref(), 2600),
        evaluate_strategy_parallel(&resolved, StrategyMode::DisorderOnly, &cfg, cb.as_ref(), 2600),
    );

    let candidates = [r_tls, r_multi, r_dis, r_dis_only];
    let best = candidates
        .into_iter()
        .enumerate()
        .filter(|(_, (_, passed, _))| *passed > 0)
        .max_by(|(idx_a, (_, pass_a, lat_a)), (idx_b, (_, pass_b, lat_b))| {
            pass_a
                .cmp(pass_b)
                .then_with(|| lat_b.cmp(lat_a))
                .then_with(|| idx_b.cmp(idx_a))
        })
        .map(|(_, entry)| entry);

    match best {
        Some((strategy, passed, latency_ms)) => {
            finalize_auto_tune(
                strategy,
                passed,
                total,
                latency_ms,
                probed_domain,
                ip_ctrl,
                &cfg,
                cb.as_ref(),
            )
            .await
        }
        None => AutoTuneResult {
            strategy: StrategyMode::SmartAuto,
            latency_ms: 0,
            passed: 0,
            total,
            probed_domain,
        },
    }
}

#[allow(clippy::too_many_arguments)]
async fn finalize_auto_tune(
    strategy: StrategyMode,
    passed: usize,
    total: usize,
    latency_ms: u64,
    probed_domain: String,
    ip_ctrl: Option<IpAddr>,
    cfg: &DpiConfig,
    cb: &dyn PlatformCallback,
) -> AutoTuneResult {
    let final_strategy = if let Some(ctrl_ip) = ip_ctrl {
        if probe_domain(ctrl_ip, "www.google.com", strategy, cfg, cb, 1800)
            .await
            .is_ok()
        {
            strategy
        } else {
            StrategyMode::SmartAuto
        }
    } else {
        strategy
    };

    AutoTuneResult {
        strategy: final_strategy,
        latency_ms,
        passed,
        total,
        probed_domain,
    }
}

async fn evaluate_strategy_parallel(
    resolved: &[(String, IpAddr)],
    strategy: StrategyMode,
    cfg: &DpiConfig,
    cb: &dyn PlatformCallback,
    read_timeout_ms: u64,
) -> (StrategyMode, usize, u64) {
    let futures = resolved.iter().map(|(domain, ip)| async move {
        let started = Instant::now();
        let res = probe_domain(*ip, domain, strategy, cfg, cb, read_timeout_ms).await;
        (res.is_ok(), started.elapsed().as_millis() as u64)
    });

    let outcomes = join_all(futures).await;
    let mut passed = 0usize;
    let mut latency_sum = 0u64;
    for (ok, elapsed) in outcomes {
        if ok {
            passed += 1;
            latency_sum += elapsed;
        }
    }
    let avg_latency = if passed > 0 {
        latency_sum / passed as u64
    } else {
        0
    };
    (strategy, passed, avg_latency)
}

pub async fn run_diagnostics(
    targets: Vec<String>,
    cfg: DpiConfig,
    cb: Arc<dyn PlatformCallback>,
) -> DiagnosticsReport {
    let domains: Vec<String> = if targets.is_empty() {
        vec![
            "discord.com".to_string(),
            "gateway.discord.gg".to_string(),
            "roblox.com".to_string(),
            "pastebin.com".to_string(),
        ]
    } else {
        targets
    };

    let stats = Arc::new(EngineStats::default());
    let resolver = Arc::new(DnsResolver::new(cb.clone(), stats));

    let resolve_futs = domains
        .iter()
        .map(|d| async { (d.clone(), resolver.resolve_a_record(d, &cfg).await) });
    let resolved = join_all(resolve_futs).await;

    let test_strategies = [
        StrategyMode::Direct,
        StrategyMode::TlsRecSplit,
        StrategyMode::MultiTlsRecSplit,
        StrategyMode::OobTlsRecSplit,
        StrategyMode::DisorderTlsRecSplit,
    ];

    let mut strategy_reports = Vec::with_capacity(test_strategies.len());

    for &strategy in &test_strategies {
        let mut results = Vec::with_capacity(resolved.len());
        let mut passed = 0usize;
        let mut latency_sum = 0u64;

        for (domain, ip_opt) in &resolved {
            let started = Instant::now();
            let outcome = match ip_opt {
                Some(ip) => probe_domain(*ip, domain, strategy, &cfg, cb.as_ref(), 3000).await,
                None => Err("DoH DNS cozumleme hatasi".to_string()),
            };
            let elapsed = started.elapsed().as_millis() as u64;
            match outcome {
                Ok(()) => {
                    passed += 1;
                    latency_sum += elapsed;
                    results.push(DiagnosticTargetResult {
                        domain: domain.clone(),
                        strategy,
                        success: true,
                        latency_ms: elapsed,
                        error: None,
                    });
                }
                Err(err) => {
                    results.push(DiagnosticTargetResult {
                        domain: domain.clone(),
                        strategy,
                        success: false,
                        latency_ms: elapsed,
                        error: Some(err),
                    });
                }
            }
        }

        let avg_latency_ms = if passed > 0 {
            latency_sum / passed as u64
        } else {
            0
        };

        strategy_reports.push(StrategyTestResult {
            strategy,
            passed,
            total: domains.len(),
            avg_latency_ms,
            results,
        });
    }

    let recommended_strategy = strategy_reports
        .iter()
        .filter(|s| s.passed > 0)
        .max_by(|a, b| {
            a.passed
                .cmp(&b.passed)
                .then_with(|| b.avg_latency_ms.cmp(&a.avg_latency_ms))
        })
        .map(|s| s.strategy)
        .unwrap_or(StrategyMode::DisorderTlsRecSplit);

    DiagnosticsReport {
        tested_domains: domains,
        strategies: strategy_reports,
        recommended_strategy,
    }
}

async fn probe_domain(
    ip: IpAddr,
    domain: &str,
    strategy: StrategyMode,
    cfg: &DpiConfig,
    cb: &dyn PlatformCallback,
    read_timeout_ms: u64,
) -> Result<(), String> {
    let dst = SocketAddr::new(ip, 443);
    let mut stream = connect_protected_tcp(dst, cb, 2200)
        .await
        .map_err(|e| format!("Baglanti hatasi: {e}"))?;

    let hello = build_probe_client_hello(domain);
    send_with_strategy(&mut stream, &hello, strategy, cfg)
        .await
        .map_err(|e| format!("Gonderim hatasi: {e}"))?;

    let mut buf = [0u8; 512];
    let n = tokio::time::timeout(Duration::from_millis(read_timeout_ms), stream.read(&mut buf))
        .await
        .map_err(|_| "DPI zaman asimi".to_string())?
        .map_err(|e| format!("Baglanti sifirlandi: {e}"))?;

    if n == 0 {
        return Err("Sunucu baglantiyi kapatti (RST/FIN)".to_string());
    }
    if is_server_hello(&buf[..n]) {
        return Ok(());
    }
    Err(format!("Beklenmeyen TLS yaniti ({n} byte)"))
}
