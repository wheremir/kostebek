package com.kostebek.dpi.ui.i18n

import androidx.compose.runtime.staticCompositionLocalOf
import com.kostebek.dpi.model.AppFilterMode
import com.kostebek.dpi.model.AppLanguage
import com.kostebek.dpi.model.DpiPreset
import com.kostebek.dpi.model.NetworkType
import com.kostebek.dpi.model.SplitPosition
import com.kostebek.dpi.model.StrategyMode
import java.util.Locale

data class AppStrings(
    val brandTitle: String,
    val settingsLabel: String,
    val backLabel: String,
    val badgeConnected: String,
    val badgeTuning: String,
    val badgeConnecting: String,
    val badgeError: String,
    val badgeDisconnected: String,
    val heroConnected: String,
    val heroTuning: String,
    val heroConnecting: String,
    val heroDisconnected: String,
    val switchOn: String,
    val switchOff: String,
    val idleReadout: String,
    val netWaiting: String,
    val netCalibratedWithMs: (Long) -> String,
    val netCalibrated: String,
    val netAutoTuneHint: String,
    val refreshRoute: String,
    val statusFindingRoute: String,
    val statusTunnelConnecting: String,
    val statusRecalibrating: String,
    val errVpnPermission: String,
    val errNativeStart: String,
    val notifFindingTitle: String,
    val notifFindingSubtitle: (String) -> String,
    val notifConnectingTitle: String,
    val notifOpenTitle: (String) -> String,
    val notifRecalibratingTitle: (String) -> String,
    val notifPleaseWait: String,
    val notifStopAction: String,
    val tileSearching: String,
    val tileOff: String,
    val settingsTitle: String,
    val generalSettingsTitle: String,
    val languageTitle: String,
    val languageSystem: String,
    val languageTurkish: String,
    val languageEnglish: String,
    val autoTuneTitle: String,
    val autoTuneSubtitle: String,
    val dohTitle: String,
    val appFilterTitle: String,
    val appFilterAll: String,
    val appFilterExcludedCount: (Int) -> String,
    val appFilterIncludedCount: (Int) -> String,
    val batteryTitle: String,
    val batterySubtitle: String,
    val advancedTitle: String,
    val advancedSubtitle: String,
    val liveMetricsTitle: String,
    val liveMetricsSummary1: (Long, Long, Long) -> String,
    val liveMetricsSummary2: (Long, Long, Int, Int) -> String,
    val manualProfileTitle: String,
    val wifiTab: String,
    val mobileTab: String,
    val sniSplitLabel: String,
    val disorderTtlLabel: (Int) -> String,
    val mtuLabel: String,
    val autoEscalateTitle: String,
    val autoEscalateSubtitle: String,
    val tlsSplitTitle: String,
    val tlsSplitSubtitle: String,
    val blockQuicTitle: String,
    val blockQuicSubtitle: String,
    val udpBurstTitle: String,
    val udpBurstSubtitle: String,
    val forceIpv4Title: String,
    val forceIpv4Subtitle: String,
    val httpMixTitle: String,
    val httpMixSubtitle: String,
    val httpNoSpaceTitle: String,
    val httpNoSpaceSubtitle: String,
    val detailedTestTitle: String,
    val removeLabel: String,
    val addLabel: String,
    val domainPlaceholder: String,
    val testingLabel: String,
    val runAllStrategiesLabel: (String) -> String,
    val applyRecommendedLabel: (String) -> String,
    val appsTitle: String,
    val appsSubtitle: String,
    val appsExcludeSelected: String,
    val appsIncludeOnly: String,
    val appsSearchPlaceholder: String,
    val networkUnknown: String,
    val networkWifi: String,
    val networkMobile: String,
    val networkEthernet: String,
    val stratSmartAutoLabel: String,
    val stratSmartAutoDesc: String,
    val stratTlsRecLabel: String,
    val stratTlsRecDesc: String,
    val stratMultiTlsLabel: String,
    val stratMultiTlsDesc: String,
    val stratOobLabel: String,
    val stratOobDesc: String,
    val stratDisorderTlsLabel: String,
    val stratDisorderTlsDesc: String,
    val stratDisorderOnlyLabel: String,
    val stratDisorderOnlyDesc: String,
    val stratDirectLabel: String,
    val stratDirectDesc: String,
    val splitSniMiddle: String,
    val splitSniPlusTwo: String,
    val splitFixedOne: String,
    val splitFixedTwo: String,
    val presetSmartTitle: String,
    val presetSmartSub: String,
    val presetTtTitle: String,
    val presetTtSub: String,
    val presetSolTitle: String,
    val presetSolSub: String,
    val presetMobileTitle: String,
    val presetMobileSub: String,
    val presetMultiTitle: String,
    val presetMultiSub: String,
    val presetCustomTitle: String,
    val presetCustomSub: String
) {
    fun networkLabel(type: NetworkType): String = when (type) {
        NetworkType.UNKNOWN -> networkUnknown
        NetworkType.WIFI -> networkWifi
        NetworkType.MOBILE -> networkMobile
        NetworkType.ETHERNET -> networkEthernet
    }

    fun strategyLabel(mode: StrategyMode): String = when (mode) {
        StrategyMode.SmartAuto -> stratSmartAutoLabel
        StrategyMode.TlsRecSplit -> stratTlsRecLabel
        StrategyMode.MultiTlsRecSplit -> stratMultiTlsLabel
        StrategyMode.OobTlsRecSplit -> stratOobLabel
        StrategyMode.DisorderTlsRecSplit -> stratDisorderTlsLabel
        StrategyMode.DisorderOnly -> stratDisorderOnlyLabel
        StrategyMode.Direct -> stratDirectLabel
    }

    fun strategyDesc(mode: StrategyMode): String = when (mode) {
        StrategyMode.SmartAuto -> stratSmartAutoDesc
        StrategyMode.TlsRecSplit -> stratTlsRecDesc
        StrategyMode.MultiTlsRecSplit -> stratMultiTlsDesc
        StrategyMode.OobTlsRecSplit -> stratOobDesc
        StrategyMode.DisorderTlsRecSplit -> stratDisorderTlsDesc
        StrategyMode.DisorderOnly -> stratDisorderOnlyDesc
        StrategyMode.Direct -> stratDirectDesc
    }

    fun splitPositionLabel(pos: SplitPosition): String = when (pos) {
        SplitPosition.SniMiddle -> splitSniMiddle
        SplitPosition.SniPlusTwo -> splitSniPlusTwo
        SplitPosition.FixedOne -> splitFixedOne
        SplitPosition.FixedTwo -> splitFixedTwo
    }

    fun presetTitle(preset: DpiPreset): String = when (preset) {
        DpiPreset.TURKEY_SMART_AUTO -> presetSmartTitle
        DpiPreset.TURK_TELEKOM_FAST -> presetTtTitle
        DpiPreset.SUPERONLINE_DISORDER -> presetSolTitle
        DpiPreset.MOBILE_DATA_SAFE -> presetMobileTitle
        DpiPreset.AGGRESSIVE_MULTI -> presetMultiTitle
        DpiPreset.CUSTOM -> presetCustomTitle
    }

    fun presetSubtitle(preset: DpiPreset): String = when (preset) {
        DpiPreset.TURKEY_SMART_AUTO -> presetSmartSub
        DpiPreset.TURK_TELEKOM_FAST -> presetTtSub
        DpiPreset.SUPERONLINE_DISORDER -> presetSolSub
        DpiPreset.MOBILE_DATA_SAFE -> presetMobileSub
        DpiPreset.AGGRESSIVE_MULTI -> presetMultiSub
        DpiPreset.CUSTOM -> presetCustomSub
    }

    fun appFilterModeLabel(mode: AppFilterMode): String = when (mode) {
        AppFilterMode.EXCLUDE_SELECTED -> appsExcludeSelected
        AppFilterMode.INCLUDE_ONLY -> appsIncludeOnly
    }

    fun languageOptionLabel(lang: AppLanguage): String = when (lang) {
        AppLanguage.SYSTEM -> languageSystem
        AppLanguage.TR -> languageTurkish
        AppLanguage.EN -> languageEnglish
    }
}

val TrStrings = AppStrings(
    brandTitle = "KÖSTEBEK",
    settingsLabel = "Ayarlar",
    backLabel = "Geri",
    badgeConnected = "ERİŞİM AÇIK",
    badgeTuning = "ROTA ARANIYOR",
    badgeConnecting = "BAĞLANIYOR",
    badgeError = "BAĞLANTI HATASI",
    badgeDisconnected = "TÜNEL KAPALI",
    heroConnected = "Altından geçtik.\nBağlantın açık.",
    heroTuning = "En hızlı tünel\nkazılıyor...",
    heroConnecting = "Tünel devreye\nalınıyor...",
    heroDisconnected = "Yasakların\naltından geç.",
    switchOn = "AÇIK",
    switchOff = "KAPALI",
    idleReadout = "Wi-Fi ve mobil veride tek dokunuşla özgür erişim",
    netWaiting = "İnternet bağlantısı bekleniyor",
    netCalibratedWithMs = { ms -> "Otomatik rota hazır ($ms ms)" },
    netCalibrated = "Otomatik rota doğrulandı",
    netAutoTuneHint = "Bağlanırken otomatik ayarlanır",
    refreshRoute = "Rota Yenile",
    statusFindingRoute = "En hızlı rota bulunuyor...",
    statusTunnelConnecting = "Tünel kuruluyor...",
    statusRecalibrating = "En hızlı rota yeniden ölçülüyor...",
    errVpnPermission = "VPN izni alınamadı veya tünel başlatılamadı.",
    errNativeStart = "Yerel DPI çekirdeği başlatılamadı.",
    notifFindingTitle = "En iyi rota bulunuyor",
    notifFindingSubtitle = { net -> "$net test ediliyor" },
    notifConnectingTitle = "Bağlanıyor",
    notifOpenTitle = { net -> "Tünel Açık • $net" },
    notifRecalibratingTitle = { net -> "Rota yenileniyor • $net" },
    notifPleaseWait = "Lütfen bekleyin",
    notifStopAction = "Kapat",
    tileSearching = "Aranıyor...",
    tileOff = "Kapalı",
    settingsTitle = "Ayarlar",
    generalSettingsTitle = "Temel Ayarlar",
    languageTitle = "Uygulama Dili",
    languageSystem = "Sistem",
    languageTurkish = "Türkçe",
    languageEnglish = "English",
    autoTuneTitle = "Bağlanırken Otomatik Rota Bul",
    autoTuneSubtitle = "İlk bağlantıda Wi-Fi veya mobil operatörün için çalışan en hızlı yöntemi otomatik seçer.",
    dohTitle = "Şifreli DNS (DoH)",
    appFilterTitle = "Uygulama Filtresi",
    appFilterAll = "Tüm uygulamalar tünelden geçiyor",
    appFilterExcludedCount = { c -> "$c uygulama hariç tutuluyor" },
    appFilterIncludedCount = { c -> "Yalnızca $c uygulama tünelden geçiyor" },
    batteryTitle = "Arka Plan Pil Kısıtlaması",
    batterySubtitle = "Xiaomi/Samsung cihazlarda kesilme olmaması için pil ayarını aç",
    advancedTitle = "Gelişmiş Ayarlar & Ağ Tanılama",
    advancedSubtitle = "Manuel DPI parametreleri, Wi-Fi/Mobil profil seçimi ve canlı istatistik",
    liveMetricsTitle = "Canlı Çekirdek Metrikleri",
    liveMetricsSummary1 = { b, a, q -> "Bypass: $b   ·   Oto-Geçiş: $a   ·   QUIC Engel: $q" },
    liveMetricsSummary2 = { d, h, t, u -> "DoH DNS: $d ($h önbellek)   ·   TCP: $t   ·   UDP: $u" },
    manualProfileTitle = "Manuel Ağ Profili",
    wifiTab = "Wi-Fi",
    mobileTab = "Mobil Veri",
    sniSplitLabel = "SNI Bölme Noktası",
    disorderTtlLabel = { ttl -> "Disorder TTL: $ttl" },
    mtuLabel = "MTU Boyutu",
    autoEscalateTitle = "Otomatik Strateji Yükseltme",
    autoEscalateSubtitle = "Seçili yöntem engellenirse sonraki yöntemlere otomatik geçer.",
    tlsSplitTitle = "TLS Kayıt Bölme",
    tlsSplitSubtitle = "ClientHello paketini iki geçerli TLS kaydına böler.",
    blockQuicTitle = "QUIC (UDP 443) Engelle",
    blockQuicSubtitle = "Tarayıcıları ve Discord'u TCP 443 üzerine zorlar.",
    udpBurstTitle = "Discord Ses / UDP Koruması",
    udpBurstSubtitle = "Yüksek portlu UDP akışlarında düşük TTL sahte başlangıç paketi gönderir.",
    forceIpv4Title = "Yalnızca IPv4 DNS (AAAA Filtrele)",
    forceIpv4Subtitle = "Mobil veride 464XLAT kaynaklı sorunlarda AAAA kayıtlarını filtreler.",
    httpMixTitle = "HTTP Host Karıştırma",
    httpMixSubtitle = "HTTP başlığında Host yerine hOsT gönderir.",
    httpNoSpaceTitle = "HTTP Host Boşluğunu Kaldır",
    httpNoSpaceSubtitle = "Host: yerine Host:alan.com gönderir.",
    detailedTestTitle = "Detaylı Alan Adı Testi",
    removeLabel = "Kaldır",
    addLabel = "Ekle",
    domainPlaceholder = "ornek.com",
    testingLabel = "Test Ediliyor...",
    runAllStrategiesLabel = { net -> "Tüm Yöntemleri Test Et ($net)" },
    applyRecommendedLabel = { name -> "Önerileni Uygula: $name" },
    appsTitle = "Uygulama Filtresi",
    appsSubtitle = "Örn: Banka uygulamalarını hariç tut veya yalnızca Discord'u seç",
    appsExcludeSelected = "Seçilenler Hariç",
    appsIncludeOnly = "Sadece Seçilenler",
    appsSearchPlaceholder = "Uygulama ara (Discord, Chrome...)",
    networkUnknown = "Bağlantı Yok",
    networkWifi = "Wi-Fi",
    networkMobile = "Mobil Veri",
    networkEthernet = "Ethernet",
    stratSmartAutoLabel = "Akıllı Otomatik",
    stratSmartAutoDesc = "Önce hafif TLS bölme dener; ISP engellerse OOB ve Disorder yöntemine otomatik yükselir.",
    stratTlsRecLabel = "TLS Kayıt Bölme",
    stratTlsRecDesc = "ClientHello paketini SNI ortasından iki ayrı TLS kaydına böler (Türk Telekom / TurkNet).",
    stratMultiTlsLabel = "Çoklu TLS Bölme",
    stratMultiTlsDesc = "ClientHello paketini 4 parçaya böler (sıkı DPI filtreleri için).",
    stratOobLabel = "OOB + TLS Bölme",
    stratOobDesc = "TCP acil durum baytı (MSG_OOB) ile TLS kayıt bölmeyi birleştirir (Vodafone / mobil veri).",
    stratDisorderTlsLabel = "Disorder + TLS Bölme",
    stratDisorderTlsDesc = "Düşük TTL ile ilk parçayı düşürüp paket sırasını bozar (Superonline önerilen).",
    stratDisorderOnlyLabel = "Sadece Disorder",
    stratDisorderOnlyDesc = "TLS kaydını değiştirmeden düşük TTL ile TCP segment sırasını bozar.",
    stratDirectLabel = "Doğrudan (Bypass Yok)",
    stratDirectDesc = "TCP parçalama olmadan yalnızca şifreli DoH DNS kullanır.",
    splitSniMiddle = "SNI Ortası",
    splitSniPlusTwo = "SNI + 2 Bayt",
    splitFixedOne = "Sabit (1. Bayt)",
    splitFixedTwo = "Sabit (2. Bayt)",
    presetSmartTitle = "Türkiye Akıllı",
    presetSmartSub = "Otomatik yükseltme ile tüm operatörlere uyumlu",
    presetTtTitle = "Türk Telekom / TurkNet",
    presetTtSub = "Hızlı TLS SNI bölme + DoH DNS",
    presetSolTitle = "Superonline Özel",
    presetSolSub = "Disorder TTL=1 + TLS bölme + Discord UDP koruma",
    presetMobileTitle = "Mobil Veri (4.5G/5G)",
    presetMobileSub = "Turkcell / Vodafone / TT Mobil uyumlu MTU 1280 + IPv4 DNS",
    presetMultiTitle = "Agresif Çoklu",
    presetMultiSub = "4 parçalı TLS bölme + Disorder otomatik geçiş",
    presetCustomTitle = "Özel Ayar",
    presetCustomSub = "Kullanıcı tarafından özelleştirilmiş profil"
)

val EnStrings = AppStrings(
    brandTitle = "KÖSTEBEK",
    settingsLabel = "Settings",
    backLabel = "Back",
    badgeConnected = "ACCESS OPEN",
    badgeTuning = "FINDING ROUTE",
    badgeConnecting = "CONNECTING",
    badgeError = "CONNECTION ERROR",
    badgeDisconnected = "TUNNEL OFF",
    heroConnected = "Under the wall.\nYou're connected.",
    heroTuning = "Digging the fastest\ntunnel...",
    heroConnecting = "Starting local\ntunnel...",
    heroDisconnected = "Tunnel under\ncensorship.",
    switchOn = "ON",
    switchOff = "OFF",
    idleReadout = "One-tap bypass on both Wi-Fi and mobile data",
    netWaiting = "Waiting for internet connection",
    netCalibratedWithMs = { ms -> "Auto-calibrated route ready ($ms ms)" },
    netCalibrated = "Auto-calibrated route verified",
    netAutoTuneHint = "Calibrates automatically on connect",
    refreshRoute = "Refresh Route",
    statusFindingRoute = "Finding fastest route...",
    statusTunnelConnecting = "Establishing tunnel...",
    statusRecalibrating = "Re-measuring fastest route...",
    errVpnPermission = "VPN permission denied or tunnel could not be created.",
    errNativeStart = "Native DPI core failed to start.",
    notifFindingTitle = "Finding best route",
    notifFindingSubtitle = { net -> "Testing $net" },
    notifConnectingTitle = "Connecting",
    notifOpenTitle = { net -> "Tunnel Active • $net" },
    notifRecalibratingTitle = { net -> "Refreshing route • $net" },
    notifPleaseWait = "Please wait",
    notifStopAction = "Stop",
    tileSearching = "Searching...",
    tileOff = "Off",
    settingsTitle = "Settings",
    generalSettingsTitle = "General Settings",
    languageTitle = "App Language",
    languageSystem = "System",
    languageTurkish = "Türkçe",
    languageEnglish = "English",
    autoTuneTitle = "Auto-Calibrate on Connect",
    autoTuneSubtitle = "Automatically finds the fastest working DPI bypass for your Wi-Fi or mobile carrier.",
    dohTitle = "Encrypted DNS (DoH)",
    appFilterTitle = "App Filter",
    appFilterAll = "All apps go through tunnel",
    appFilterExcludedCount = { c -> "$c apps excluded" },
    appFilterIncludedCount = { c -> "Only $c apps tunneled" },
    batteryTitle = "Background Battery Optimization",
    batterySubtitle = "Disable battery restrictions on Xiaomi/Samsung devices to prevent drops",
    advancedTitle = "Advanced Settings & Diagnostics",
    advancedSubtitle = "Manual DPI parameters, Wi-Fi/Mobile profiles, and live metrics",
    liveMetricsTitle = "Live Core Metrics",
    liveMetricsSummary1 = { b, a, q -> "Bypassed: $b   ·   Escalations: $a   ·   QUIC Drop: $q" },
    liveMetricsSummary2 = { d, h, t, u -> "DoH DNS: $d ($h cached)   ·   TCP: $t   ·   UDP: $u" },
    manualProfileTitle = "Manual Network Profile",
    wifiTab = "Wi-Fi",
    mobileTab = "Mobile Data",
    sniSplitLabel = "SNI Split Offset",
    disorderTtlLabel = { ttl -> "Disorder TTL: $ttl" },
    mtuLabel = "MTU Size",
    autoEscalateTitle = "Auto-Escalate Strategy",
    autoEscalateSubtitle = "Automatically falls back to stronger bypass modes if a connection resets.",
    tlsSplitTitle = "TLS Record Split",
    tlsSplitSubtitle = "Splits ClientHello into two valid TLS records.",
    blockQuicTitle = "Block QUIC (UDP 443)",
    blockQuicSubtitle = "Forces browsers and Discord onto TCP 443 for reliable TLS splitting.",
    udpBurstTitle = "Discord Voice / UDP Protection",
    udpBurstSubtitle = "Sends a low-TTL fake packet before high-port UDP sessions.",
    forceIpv4Title = "IPv4-Only DNS (Filter AAAA)",
    forceIpv4Subtitle = "Drops IPv6 AAAA records if mobile 464XLAT causes connection drops.",
    httpMixTitle = "HTTP Host Case Mixing",
    httpMixSubtitle = "Replaces Host: header casing with hOsT: on plain HTTP requests.",
    httpNoSpaceTitle = "Remove HTTP Host Space",
    httpNoSpaceSubtitle = "Sends Host:domain.com without whitespace after the colon.",
    detailedTestTitle = "Detailed Domain Test",
    removeLabel = "Remove",
    addLabel = "Add",
    domainPlaceholder = "example.com",
    testingLabel = "Testing...",
    runAllStrategiesLabel = { net -> "Test All Strategies ($net)" },
    applyRecommendedLabel = { name -> "Apply Recommended: $name" },
    appsTitle = "App Filter",
    appsSubtitle = "E.g. exclude banking apps or tunnel only Discord and browsers",
    appsExcludeSelected = "Exclude Selected",
    appsIncludeOnly = "Tunnel Selected Only",
    appsSearchPlaceholder = "Search apps (Discord, Chrome...)",
    networkUnknown = "No Connection",
    networkWifi = "Wi-Fi",
    networkMobile = "Mobile Data",
    networkEthernet = "Ethernet",
    stratSmartAutoLabel = "Smart Auto",
    stratSmartAutoDesc = "Starts with lightweight TLS split; auto-escalates to OOB and Disorder if blocked.",
    stratTlsRecLabel = "TLS Record Split",
    stratTlsRecDesc = "Splits ClientHello into two TLS records at SNI (Türk Telekom / TurkNet).",
    stratMultiTlsLabel = "Multi TLS Split",
    stratMultiTlsDesc = "Splits ClientHello into 4 TLS records for stricter DPI filters.",
    stratOobLabel = "OOB + TLS Split",
    stratOobDesc = "Combines TCP urgent data (MSG_OOB) with TLS record splitting (Vodafone / Mobile).",
    stratDisorderTlsLabel = "Disorder + TLS Split",
    stratDisorderTlsDesc = "Uses low TTL to reorder segments alongside TLS splitting (Superonline recommended).",
    stratDisorderOnlyLabel = "Disorder Only",
    stratDisorderOnlyDesc = "Reorders TCP segments using low TTL without altering TLS records.",
    stratDirectLabel = "Direct (No Bypass)",
    stratDirectDesc = "Uses encrypted DoH DNS only without TCP packet manipulation.",
    splitSniMiddle = "SNI Middle",
    splitSniPlusTwo = "SNI + 2 Bytes",
    splitFixedOne = "Fixed (1st Byte)",
    splitFixedTwo = "Fixed (2nd Byte)",
    presetSmartTitle = "Turkey Smart",
    presetSmartSub = "Auto-escalation compatible with all Turkish ISPs",
    presetTtTitle = "Türk Telekom / TurkNet",
    presetTtSub = "Fast TLS SNI split + DoH DNS",
    presetSolTitle = "Superonline Special",
    presetSolSub = "Disorder TTL=1 + TLS split + Discord UDP protection",
    presetMobileTitle = "Mobile Data (4.5G/5G)",
    presetMobileSub = "Turkcell / Vodafone / TT Mobile MTU 1280 + IPv4 DNS",
    presetMultiTitle = "Aggressive Multi",
    presetMultiSub = "4-part TLS split + Disorder fallback",
    presetCustomTitle = "Custom",
    presetCustomSub = "User-customized DPI profile"
)

fun resolveAppStrings(language: AppLanguage, locale: Locale = Locale.getDefault()): AppStrings {
    return when (language) {
        AppLanguage.TR -> TrStrings
        AppLanguage.EN -> EnStrings
        AppLanguage.SYSTEM -> if (locale.language.equals("tr", ignoreCase = true)) TrStrings else EnStrings
    }
}

val LocalStrings = staticCompositionLocalOf { TrStrings }
