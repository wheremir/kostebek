use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum StrategyMode {
    SmartAuto,
    TlsRecSplit,
    MultiTlsRecSplit,
    OobTlsRecSplit,
    DisorderTlsRecSplit,
    DisorderOnly,
    Direct,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum SplitPosition {
    SniMiddle,
    SniPlusTwo,
    FixedOne,
    FixedTwo,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DpiConfig {
    pub strategy: StrategyMode,
    pub split_position: SplitPosition,
    pub tls_record_split: bool,
    pub disorder_ttl: u8,
    pub http_host_mix: bool,
    pub http_remove_space: bool,
    pub block_quic: bool,
    pub udp_fake_burst: bool,
    pub force_ipv4_dns: bool,
    pub doh_url: String,
    pub doh_fallbacks: Vec<String>,
    pub mtu: u16,
    pub auto_escalate: bool,
    pub split_delay_ms: u64,
    pub handshake_timeout_ms: u64,
}

impl Default for DpiConfig {
    fn default() -> Self {
        Self::turkey_smart_auto()
    }
}

impl DpiConfig {
    pub fn sanitized(mut self) -> Self {
        self.disorder_ttl = self.disorder_ttl.clamp(1, 12);
        self.mtu = self.mtu.clamp(1280, 1500);
        self.split_delay_ms = self.split_delay_ms.clamp(0, 50);
        self.handshake_timeout_ms = self.handshake_timeout_ms.clamp(800, 8000);
        if self.doh_url.trim().is_empty() {
            self.doh_url = "https://1.1.1.1/dns-query".to_string();
        }
        if self.doh_fallbacks.is_empty() {
            self.doh_fallbacks = default_doh_fallbacks();
        }
        self
    }

    pub fn turkey_smart_auto() -> Self {
        Self {
            strategy: StrategyMode::SmartAuto,
            split_position: SplitPosition::SniMiddle,
            tls_record_split: true,
            disorder_ttl: 1,
            http_host_mix: true,
            http_remove_space: false,
            block_quic: true,
            udp_fake_burst: false,
            force_ipv4_dns: false,
            doh_url: "https://1.1.1.1/dns-query".to_string(),
            doh_fallbacks: default_doh_fallbacks(),
            mtu: 1280,
            auto_escalate: true,
            split_delay_ms: 2,
            handshake_timeout_ms: 2200,
        }
    }

    pub fn turk_telekom_fast() -> Self {
        Self {
            strategy: StrategyMode::TlsRecSplit,
            split_position: SplitPosition::SniMiddle,
            tls_record_split: true,
            disorder_ttl: 1,
            http_host_mix: true,
            http_remove_space: true,
            block_quic: true,
            udp_fake_burst: false,
            force_ipv4_dns: false,
            doh_url: "https://1.1.1.1/dns-query".to_string(),
            doh_fallbacks: default_doh_fallbacks(),
            mtu: 1420,
            auto_escalate: true,
            split_delay_ms: 1,
            handshake_timeout_ms: 2000,
        }
    }

    pub fn superonline_disorder() -> Self {
        Self {
            strategy: StrategyMode::DisorderTlsRecSplit,
            split_position: SplitPosition::SniMiddle,
            tls_record_split: true,
            disorder_ttl: 1,
            http_host_mix: true,
            http_remove_space: true,
            block_quic: true,
            udp_fake_burst: true,
            force_ipv4_dns: false,
            doh_url: "https://1.1.1.1/dns-query".to_string(),
            doh_fallbacks: default_doh_fallbacks(),
            mtu: 1380,
            auto_escalate: true,
            split_delay_ms: 3,
            handshake_timeout_ms: 2500,
        }
    }

    pub fn mobile_data_safe() -> Self {
        Self {
            strategy: StrategyMode::SmartAuto,
            split_position: SplitPosition::SniMiddle,
            tls_record_split: true,
            disorder_ttl: 1,
            http_host_mix: true,
            http_remove_space: false,
            block_quic: true,
            udp_fake_burst: false,
            force_ipv4_dns: true,
            doh_url: "https://1.1.1.1/dns-query".to_string(),
            doh_fallbacks: default_doh_fallbacks(),
            mtu: 1280,
            auto_escalate: true,
            split_delay_ms: 2,
            handshake_timeout_ms: 2400,
        }
    }

    pub fn aggressive_multi() -> Self {
        Self {
            strategy: StrategyMode::MultiTlsRecSplit,
            split_position: SplitPosition::SniMiddle,
            tls_record_split: true,
            disorder_ttl: 2,
            http_host_mix: true,
            http_remove_space: true,
            block_quic: true,
            udp_fake_burst: true,
            force_ipv4_dns: false,
            doh_url: "https://1.1.1.1/dns-query".to_string(),
            doh_fallbacks: default_doh_fallbacks(),
            mtu: 1280,
            auto_escalate: true,
            split_delay_ms: 3,
            handshake_timeout_ms: 2600,
        }
    }
}

fn default_doh_fallbacks() -> Vec<String> {
    vec![
        "https://8.8.8.8/dns-query".to_string(),
        "https://94.140.14.14/dns-query".to_string(),
        "https://9.9.9.9/dns-query".to_string(),
    ]
}
