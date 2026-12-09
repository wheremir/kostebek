use std::collections::VecDeque;
use std::sync::atomic::{AtomicU64, AtomicU8, AtomicUsize, Ordering};
use std::sync::Mutex;
use std::time::{SystemTime, UNIX_EPOCH};

use serde::{Deserialize, Serialize};

use crate::config::StrategyMode;

const MAX_RECENT_EVENTS: usize = 20;

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct BypassEvent {
    pub domain: String,
    pub strategy: StrategyMode,
    pub network_type: u8,
    pub timestamp_ms: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DpiStatsSnapshot {
    pub active_tcp: usize,
    pub active_udp: usize,
    pub bypassed_total: u64,
    pub auto_escalations: u64,
    pub dns_queries: u64,
    pub dns_cache_hits: u64,
    pub quic_blocked: u64,
    pub bytes_tx: u64,
    pub bytes_rx: u64,
    pub network_type: u8,
    pub recent_events: Vec<BypassEvent>,
}

pub struct EngineStats {
    pub active_tcp: AtomicUsize,
    pub active_udp: AtomicUsize,
    pub bypassed_total: AtomicU64,
    pub auto_escalations: AtomicU64,
    pub dns_queries: AtomicU64,
    pub dns_cache_hits: AtomicU64,
    pub quic_blocked: AtomicU64,
    pub bytes_tx: AtomicU64,
    pub bytes_rx: AtomicU64,
    pub network_type: AtomicU8,
    recent_events: Mutex<VecDeque<BypassEvent>>,
}

impl Default for EngineStats {
    fn default() -> Self {
        Self::new(0)
    }
}

impl EngineStats {
    pub fn new(network_type: u8) -> Self {
        Self {
            active_tcp: AtomicUsize::new(0),
            active_udp: AtomicUsize::new(0),
            bypassed_total: AtomicU64::new(0),
            auto_escalations: AtomicU64::new(0),
            dns_queries: AtomicU64::new(0),
            dns_cache_hits: AtomicU64::new(0),
            quic_blocked: AtomicU64::new(0),
            bytes_tx: AtomicU64::new(0),
            bytes_rx: AtomicU64::new(0),
            network_type: AtomicU8::new(network_type),
            recent_events: Mutex::new(VecDeque::with_capacity(MAX_RECENT_EVENTS)),
        }
    }

    pub fn record_bypass(&self, domain: String, strategy: StrategyMode) {
        self.bypassed_total.fetch_add(1, Ordering::Relaxed);
        if domain.is_empty() {
            return;
        }
        let timestamp_ms = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_millis() as u64)
            .unwrap_or(0);
        let net = self.network_type.load(Ordering::Relaxed);
        if let Ok(mut guard) = self.recent_events.lock() {
            if guard.front().is_some_and(|e| e.domain == domain && e.strategy == strategy) {
                return;
            }
            if guard.len() >= MAX_RECENT_EVENTS {
                guard.pop_back();
            }
            guard.push_front(BypassEvent {
                domain,
                strategy,
                network_type: net,
                timestamp_ms,
            });
        }
    }

    pub fn snapshot(&self) -> DpiStatsSnapshot {
        let recent_events = self
            .recent_events
            .lock()
            .map(|g| g.iter().cloned().collect())
            .unwrap_or_default();
        DpiStatsSnapshot {
            active_tcp: self.active_tcp.load(Ordering::Relaxed),
            active_udp: self.active_udp.load(Ordering::Relaxed),
            bypassed_total: self.bypassed_total.load(Ordering::Relaxed),
            auto_escalations: self.auto_escalations.load(Ordering::Relaxed),
            dns_queries: self.dns_queries.load(Ordering::Relaxed),
            dns_cache_hits: self.dns_cache_hits.load(Ordering::Relaxed),
            quic_blocked: self.quic_blocked.load(Ordering::Relaxed),
            bytes_tx: self.bytes_tx.load(Ordering::Relaxed),
            bytes_rx: self.bytes_rx.load(Ordering::Relaxed),
            network_type: self.network_type.load(Ordering::Relaxed),
            recent_events,
        }
    }

    pub fn to_json(&self) -> String {
        serde_json::to_string(&self.snapshot()).unwrap_or_else(|_| "{}".to_string())
    }
}
