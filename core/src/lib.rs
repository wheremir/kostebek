pub mod bypass;
pub mod config;
pub mod dns;
pub mod engine;
pub mod http;
pub mod stats;
pub mod tester;
pub mod tls;

#[cfg(target_os = "android")]
pub mod android_jni;

#[cfg(test)]
mod tests {
    use crate::bypass::escalation_chain;
    use crate::config::{DpiConfig, SplitPosition, StrategyMode};
    use crate::dns::{
        build_dns_query, build_empty_noerror_response, extract_first_ip, extract_min_ttl,
        parse_dns_query, rewrite_tx_id, DnsCache,
    };
    use crate::engine::{build_icmp_port_unreachable, internet_checksum};
    use crate::http::{extract_http_host, is_http_request, mangle_http_request};
    use crate::tester::AutoTuneResult;
    use crate::tls::{
        build_probe_client_hello, compute_split_offset, is_server_hello, is_tls_client_hello,
        parse_client_hello, split_tls_record, split_tls_record_multi,
    };
    use std::net::{IpAddr, Ipv4Addr, Ipv6Addr, SocketAddr};

    #[test]
    fn tls_parse_and_two_part_split_preserves_handshake_payload() {
        let hello = build_probe_client_hello("discord.com");
        assert!(is_tls_client_hello(&hello));

        let info = parse_client_hello(&hello).expect("should parse SNI");
        assert_eq!(info.sni, "discord.com");
        assert_eq!(info.sni_len, "discord.com".len());
        assert_eq!(
            &hello[info.sni_offset..info.sni_offset + info.sni_len],
            b"discord.com"
        );

        let split_at = compute_split_offset(&hello, Some(&info), SplitPosition::SniMiddle);
        assert!(split_at > info.sni_offset && split_at < info.sni_offset + info.sni_len);

        let (p1, p2) = split_tls_record(&hello, split_at).expect("2-part split");
        assert_eq!(&p1[0..3], &[0x16, 0x03, 0x01]);
        assert_eq!(&p2[0..3], &[0x16, 0x03, 0x01]);

        let len1 = u16::from_be_bytes([p1[3], p1[4]]) as usize;
        let len2 = u16::from_be_bytes([p2[3], p2[4]]) as usize;
        assert_eq!(len1 + len2, info.record_len);

        let mut reassembled = Vec::new();
        reassembled.extend_from_slice(&p1[5..]);
        reassembled.extend_from_slice(&p2[5..]);
        assert_eq!(reassembled.as_slice(), &hello[5..]);
    }

    #[test]
    fn tls_multi_split_preserves_handshake_payload() {
        let hello = build_probe_client_hello("gateway.discord.gg");
        let info = parse_client_hello(&hello).expect("SNI");
        let points = [
            6,
            info.sni_offset,
            info.sni_offset + info.sni_len / 2,
            info.sni_offset + info.sni_len,
        ];
        let segments = split_tls_record_multi(&hello, &points).expect("multi split");
        assert!(segments.len() >= 4);

        let mut reassembled = Vec::new();
        for seg in segments {
            assert_eq!(&seg[0..3], &[0x16, 0x03, 0x01]);
            let seg_len = u16::from_be_bytes([seg[3], seg[4]]) as usize;
            assert_eq!(seg_len, seg.len() - 5);
            reassembled.extend_from_slice(&seg[5..]);
        }
        assert_eq!(reassembled.as_slice(), &hello[5..]);
    }

    #[test]
    fn tls_server_hello_detection() {
        assert!(is_server_hello(&[0x16, 0x03, 0x03, 0x00, 0x30, 0x02]));
        assert!(!is_server_hello(&[0x16, 0x03, 0x01, 0x00, 0x30, 0x01]));
        assert!(!is_server_hello(&[0x15, 0x03, 0x03, 0x00, 0x02, 0x02, 0x28]));
    }

    #[test]
    fn http_host_extraction_and_mangling() {
        let req = b"GET / HTTP/1.1\r\nHost: discord.com:443\r\nUser-Agent: Test\r\n\r\n";
        assert!(is_http_request(req));
        let (host, start, len) = extract_http_host(req).expect("host");
        assert_eq!(host, "discord.com");
        assert_eq!(&req[start..start + len], b"discord.com:443");

        let (mangled, split_pos) = mangle_http_request(req, true, true);
        let text = std::str::from_utf8(&mangled).unwrap();
        assert!(text.contains("hOsT:discord.com:443"));
        assert!(split_pos.is_some());
    }

    #[test]
    fn dns_query_parse_aaaa_filter_and_cache() {
        let mut q = build_dns_query("discord.com", 28);
        q[0] = 0xAB;
        q[1] = 0xCD;

        let parsed = parse_dns_query(&q).expect("dns question");
        assert_eq!(parsed.tx_id, 0xABCD);
        assert_eq!(parsed.qname, "discord.com");
        assert_eq!(parsed.qtype, 28);

        let empty_aaaa = build_empty_noerror_response(&q).expect("empty AAAA");
        assert_eq!(empty_aaaa[0], 0xAB);
        assert_eq!(empty_aaaa[1], 0xCD);
        assert_eq!(empty_aaaa[2] & 0x80, 0x80);
        assert_eq!(empty_aaaa[3] & 0x0F, 0);
        assert_eq!(&empty_aaaa[6..8], &[0, 0]);

        let cache = DnsCache::new();
        let mut fake_a_resp = build_dns_query("discord.com", 1);
        fake_a_resp[2] = 0x81;
        fake_a_resp[3] = 0x80;
        fake_a_resp[6..8].copy_from_slice(&[0, 1]);
        fake_a_resp.extend_from_slice(&[
            0xC0, 0x0C,
            0x00, 0x01,
            0x00, 0x01,
            0x00, 0x00, 0x00, 0x78,
            0x00, 0x04,
            162, 159, 136, 232,
        ]);

        assert_eq!(extract_min_ttl(&fake_a_resp), 120);
        assert_eq!(
            extract_first_ip(&fake_a_resp),
            Some(IpAddr::V4(Ipv4Addr::new(162, 159, 136, 232)))
        );

        cache.insert("Discord.COM".to_string(), 1, fake_a_resp, 120);
        let mut cached = cache.get("discord.com", 1).expect("cache hit");
        rewrite_tx_id(&mut cached, 0x4242);
        assert_eq!(&cached[0..2], &[0x42, 0x42]);
    }

    #[test]
    fn escalation_chain_and_auto_tune_json_roundtrip() {
        let smart = escalation_chain(StrategyMode::SmartAuto, true);
        assert_eq!(smart[0], StrategyMode::TlsRecSplit);
        assert_eq!(smart[1], StrategyMode::DisorderTlsRecSplit);
        assert_eq!(smart[2], StrategyMode::MultiTlsRecSplit);
        assert_eq!(smart[3], StrategyMode::DisorderOnly);
        assert_eq!(smart[4], StrategyMode::Direct);

        let fixed = escalation_chain(StrategyMode::DisorderTlsRecSplit, false);
        assert_eq!(fixed, vec![StrategyMode::DisorderTlsRecSplit]);

        let cfg = DpiConfig::superonline_disorder();
        let json = serde_json::to_string(&cfg).unwrap();
        assert!(json.contains("\"strategy\":\"DisorderTlsRecSplit\""));
        assert!(json.contains("\"blockQuic\":true"));
        let decoded: DpiConfig = serde_json::from_str(&json).unwrap();
        assert_eq!(decoded, cfg);

        let tune = AutoTuneResult {
            strategy: StrategyMode::DisorderTlsRecSplit,
            latency_ms: 42,
            passed: 2,
            total: 2,
            probed_domain: "discord.com".to_string(),
        };
        let tune_json = serde_json::to_string(&tune).unwrap();
        assert!(tune_json.contains("\"strategy\":\"DisorderTlsRecSplit\""));
        assert!(tune_json.contains("\"latencyMs\":42"));
        assert!(tune_json.contains("\"probedDomain\":\"discord.com\""));
    }

    #[test]
    fn icmp_port_unreachable_builds_valid_v4_and_v6_packets() {
        let src_v4 = SocketAddr::new(IpAddr::V4(Ipv4Addr::new(10, 8, 0, 2)), 51234);
        let dst_v4 = SocketAddr::new(IpAddr::V4(Ipv4Addr::new(142, 250, 187, 132)), 443);
        let pkt_v4 = build_icmp_port_unreachable(src_v4, dst_v4, &[1, 2, 3, 4]).expect("icmpv4");
        assert_eq!(pkt_v4[0] >> 4, 4);
        assert_eq!(pkt_v4[9], 1);
        assert_eq!(pkt_v4[20], 3);
        assert_eq!(pkt_v4[21], 3);
        assert_eq!(internet_checksum(&pkt_v4[..20]), 0);
        assert_eq!(internet_checksum(&pkt_v4[20..]), 0);

        let src_v6 = SocketAddr::new(
            IpAddr::V6(Ipv6Addr::new(0xfd00, 0x10, 8, 0, 0, 0, 0, 2)),
            51234,
        );
        let dst_v6 = SocketAddr::new(
            IpAddr::V6(Ipv6Addr::new(0x2a00, 0x1450, 0x4001, 0x800, 0, 0, 0, 0x2004)),
            443,
        );
        let pkt_v6 = build_icmp_port_unreachable(src_v6, dst_v6, &[9, 8, 7, 6]).expect("icmpv6");
        assert_eq!(pkt_v6[0] >> 4, 6);
        assert_eq!(pkt_v6[6], 58);
        assert_eq!(pkt_v6[40], 1);
        assert_eq!(pkt_v6[41], 4);
        let icmp6_len = pkt_v6.len() - 40;
        let mut pseudo = Vec::new();
        pseudo.extend_from_slice(&pkt_v6[8..24]);
        pseudo.extend_from_slice(&pkt_v6[24..40]);
        pseudo.extend_from_slice(&(icmp6_len as u32).to_be_bytes());
        pseudo.extend_from_slice(&[0, 0, 0, 58]);
        pseudo.extend_from_slice(&pkt_v6[40..]);
        assert_eq!(internet_checksum(&pseudo), 0);
    }
}
