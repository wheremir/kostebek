package com.kostebek.dpi.model

import kotlinx.serialization.Serializable

@Serializable
enum class StrategyMode(val labelTr: String, val descTr: String) {
    SmartAuto(
        "Akıllı Otomatik",
        "Önce hafif TLS bölme dener; ISP engellerse OOB ve Disorder yöntemine otomatik yükselir."
    ),
    TlsRecSplit(
        "TLS Kayıt Bölme",
        "ClientHello paketini SNI ortasından iki ayrı TLS kaydına böler (Türk Telekom / TurkNet)."
    ),
    MultiTlsRecSplit(
        "Çoklu TLS Bölme",
        "ClientHello paketini 4 parçaya böler (sıkı DPI filtreleri için)."
    ),
    OobTlsRecSplit(
        "OOB + TLS Bölme",
        "TCP acil durum baytı (MSG_OOB) ile TLS kayıt bölmeyi birleştirir (Vodafone / mobil veri)."
    ),
    DisorderTlsRecSplit(
        "Disorder + TLS Bölme",
        "Düşük TTL ile ilk parçayı düşürüp paket sırasını bozar (Superonline önerilen)."
    ),
    DisorderOnly(
        "Sadece Disorder",
        "TLS kaydını değiştirmeden düşük TTL ile TCP segment sırasını bozar."
    ),
    Direct(
        "Doğrudan (Bypass Yok)",
        "TCP parçalama olmadan yalnızca şifreli DoH DNS kullanır."
    )
}

@Serializable
enum class SplitPosition(val labelTr: String) {
    SniMiddle("SNI Ortası"),
    SniPlusTwo("SNI + 2 Bayt"),
    FixedOne("Sabit (1. Bayt)"),
    FixedTwo("Sabit (2. Bayt)")
}

@Serializable
data class DpiConfig(
    val strategy: StrategyMode = StrategyMode.SmartAuto,
    val splitPosition: SplitPosition = SplitPosition.SniMiddle,
    val tlsRecordSplit: Boolean = true,
    val disorderTtl: Int = 1,
    val httpHostMix: Boolean = true,
    val httpRemoveSpace: Boolean = false,
    val blockQuic: Boolean = true,
    val udpFakeBurst: Boolean = false,
    val forceIpv4Dns: Boolean = false,
    val dohUrl: String = "https://1.1.1.1/dns-query",
    val dohFallbacks: List<String> = listOf(
        "https://8.8.8.8/dns-query",
        "https://94.140.14.14/dns-query",
        "https://9.9.9.9/dns-query"
    ),
    val mtu: Int = 1280,
    val autoEscalate: Boolean = true,
    val splitDelayMs: Long = 2L,
    val handshakeTimeoutMs: Long = 2200L
)

enum class DpiPreset(val titleTr: String, val subtitleTr: String) {
    TURKEY_SMART_AUTO(
        "Türkiye Akıllı",
        "Otomatik yükseltme ile tüm operatörlere uyumlu"
    ),
    TURK_TELEKOM_FAST(
        "Türk Telekom / TurkNet",
        "Hızlı TLS SNI bölme + DoH DNS"
    ),
    SUPERONLINE_DISORDER(
        "Superonline Özel",
        "Disorder TTL=1 + TLS bölme + Discord UDP koruma"
    ),
    MOBILE_DATA_SAFE(
        "Mobil Veri (4.5G/5G)",
        "Turkcell / Vodafone / TT Mobil uyumlu MTU 1280 + IPv4 DNS"
    ),
    AGGRESSIVE_MULTI(
        "Agresif Çoklu",
        "4 parçalı TLS bölme + Disorder otomatik geçiş"
    ),
    CUSTOM(
        "Özel Ayar",
        "Kullanıcı tarafından özelleştirilmiş profil"
    );

    fun toConfig(currentDohUrl: String = "https://1.1.1.1/dns-query"): DpiConfig = when (this) {
        TURKEY_SMART_AUTO -> DpiConfig(
            strategy = StrategyMode.SmartAuto,
            splitPosition = SplitPosition.SniMiddle,
            tlsRecordSplit = true,
            disorderTtl = 1,
            httpHostMix = true,
            httpRemoveSpace = false,
            blockQuic = true,
            udpFakeBurst = false,
            forceIpv4Dns = false,
            dohUrl = currentDohUrl,
            mtu = 1280,
            autoEscalate = true,
            splitDelayMs = 2L,
            handshakeTimeoutMs = 2200L
        )
        TURK_TELEKOM_FAST -> DpiConfig(
            strategy = StrategyMode.TlsRecSplit,
            splitPosition = SplitPosition.SniMiddle,
            tlsRecordSplit = true,
            disorderTtl = 1,
            httpHostMix = true,
            httpRemoveSpace = true,
            blockQuic = true,
            udpFakeBurst = false,
            forceIpv4Dns = false,
            dohUrl = currentDohUrl,
            mtu = 1420,
            autoEscalate = true,
            splitDelayMs = 1L,
            handshakeTimeoutMs = 2000L
        )
        SUPERONLINE_DISORDER -> DpiConfig(
            strategy = StrategyMode.DisorderTlsRecSplit,
            splitPosition = SplitPosition.SniMiddle,
            tlsRecordSplit = true,
            disorderTtl = 1,
            httpHostMix = true,
            httpRemoveSpace = true,
            blockQuic = true,
            udpFakeBurst = true,
            forceIpv4Dns = false,
            dohUrl = currentDohUrl,
            mtu = 1380,
            autoEscalate = true,
            splitDelayMs = 3L,
            handshakeTimeoutMs = 2500L
        )
        MOBILE_DATA_SAFE -> DpiConfig(
            strategy = StrategyMode.SmartAuto,
            splitPosition = SplitPosition.SniMiddle,
            tlsRecordSplit = true,
            disorderTtl = 1,
            httpHostMix = true,
            httpRemoveSpace = false,
            blockQuic = true,
            udpFakeBurst = false,
            forceIpv4Dns = true,
            dohUrl = currentDohUrl,
            mtu = 1280,
            autoEscalate = true,
            splitDelayMs = 2L,
            handshakeTimeoutMs = 2400L
        )
        AGGRESSIVE_MULTI -> DpiConfig(
            strategy = StrategyMode.MultiTlsRecSplit,
            splitPosition = SplitPosition.SniMiddle,
            tlsRecordSplit = true,
            disorderTtl = 2,
            httpHostMix = true,
            httpRemoveSpace = true,
            blockQuic = true,
            udpFakeBurst = true,
            forceIpv4Dns = false,
            dohUrl = currentDohUrl,
            mtu = 1280,
            autoEscalate = true,
            splitDelayMs = 3L,
            handshakeTimeoutMs = 2600L
        )
        CUSTOM -> DpiConfig(dohUrl = currentDohUrl)
    }
}

@Serializable
enum class AppFilterMode(val labelTr: String) {
    EXCLUDE_SELECTED("Seçilenler Hariç Tut"),
    INCLUDE_ONLY("Sadece Seçilenleri Tünelle")
}

enum class DohProvider(val labelTr: String, val shortLabel: String, val url: String) {
    CLOUDFLARE("Cloudflare (1.1.1.1)", "Cloudflare", "https://1.1.1.1/dns-query"),
    GOOGLE("Google (8.8.8.8)", "Google", "https://8.8.8.8/dns-query"),
    ADGUARD("AdGuard DNS (Reklam Engelli)", "AdGuard", "https://94.140.14.14/dns-query"),
    QUAD9("Quad9 (9.9.9.9)", "Quad9", "https://9.9.9.9/dns-query")
}

@Serializable
enum class AppLanguage {
    SYSTEM,
    TR,
    EN
}

@Serializable
data class AppSettings(
    val wifiPreset: DpiPreset = DpiPreset.TURKEY_SMART_AUTO,
    val wifiConfig: DpiConfig = DpiPreset.TURKEY_SMART_AUTO.toConfig(),
    val mobilePreset: DpiPreset = DpiPreset.MOBILE_DATA_SAFE,
    val mobileConfig: DpiConfig = DpiPreset.MOBILE_DATA_SAFE.toConfig(),
    val appFilterMode: AppFilterMode = AppFilterMode.EXCLUDE_SELECTED,
    val filteredPackages: Set<String> = emptySet(),
    val autoTuneOnConnect: Boolean = true,
    val wifiCalibrated: Boolean = false,
    val mobileCalibrated: Boolean = false,
    val wifiLatencyMs: Long = 0L,
    val mobileLatencyMs: Long = 0L,
    val language: AppLanguage = AppLanguage.SYSTEM
) {
    fun configFor(networkType: NetworkType): DpiConfig = when (networkType) {
        NetworkType.MOBILE -> mobileConfig
        NetworkType.WIFI, NetworkType.ETHERNET, NetworkType.UNKNOWN -> wifiConfig
    }

    fun presetFor(networkType: NetworkType): DpiPreset = when (networkType) {
        NetworkType.MOBILE -> mobilePreset
        NetworkType.WIFI, NetworkType.ETHERNET, NetworkType.UNKNOWN -> wifiPreset
    }

    fun isCalibratedFor(networkType: NetworkType): Boolean = when (networkType) {
        NetworkType.MOBILE -> mobileCalibrated
        NetworkType.WIFI, NetworkType.ETHERNET, NetworkType.UNKNOWN -> wifiCalibrated
    }

    fun latencyFor(networkType: NetworkType): Long = when (networkType) {
        NetworkType.MOBILE -> mobileLatencyMs
        NetworkType.WIFI, NetworkType.ETHERNET, NetworkType.UNKNOWN -> wifiLatencyMs
    }
}
