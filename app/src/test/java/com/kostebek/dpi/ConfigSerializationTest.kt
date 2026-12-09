package com.kostebek.dpi

import com.kostebek.dpi.data.SettingsRepository
import com.kostebek.dpi.model.AppLanguage
import com.kostebek.dpi.model.AppSettings
import com.kostebek.dpi.model.AutoTuneResult
import com.kostebek.dpi.model.DiagnosticsReport
import com.kostebek.dpi.model.DpiConfig
import com.kostebek.dpi.model.DpiPreset
import com.kostebek.dpi.model.DpiStats
import com.kostebek.dpi.model.NetworkType
import com.kostebek.dpi.model.StrategyMode
import com.kostebek.dpi.ui.i18n.resolveAppStrings
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class ConfigSerializationTest {

    @Test
    fun dpiConfigSerializesMatchingRustSchema() {
        val cfg = DpiPreset.SUPERONLINE_DISORDER.toConfig()
        val raw = SettingsRepository.json.encodeToString(cfg)

        assertTrue(raw.contains("\"strategy\":\"DisorderTlsRecSplit\""))
        assertTrue(raw.contains("\"splitPosition\":\"SniMiddle\""))
        assertTrue(raw.contains("\"tlsRecordSplit\":true"))
        assertTrue(raw.contains("\"disorderTtl\":1"))
        assertTrue(raw.contains("\"blockQuic\":true"))
        assertTrue(raw.contains("\"udpFakeBurst\":true"))
        assertTrue(raw.contains("\"forceIpv4Dns\":false"))
        assertTrue(raw.contains("\"mtu\":1380"))

        val decoded = SettingsRepository.json.decodeFromString<DpiConfig>(raw)
        assertEquals(cfg, decoded)
    }

    @Test
    fun appSettingsRoutesSeparateWifiAndMobileProfiles() {
        val settings = AppSettings()
        assertEquals(1280, settings.configFor(NetworkType.MOBILE).mtu)
        assertEquals(true, settings.configFor(NetworkType.MOBILE).forceIpv4Dns)
        assertEquals(false, settings.configFor(NetworkType.WIFI).forceIpv4Dns)
        assertEquals(StrategyMode.SmartAuto, settings.configFor(NetworkType.WIFI).strategy)
        assertTrue(settings.autoTuneOnConnect)
        assertEquals(false, settings.isCalibratedFor(NetworkType.WIFI))
        assertEquals(false, settings.isCalibratedFor(NetworkType.MOBILE))
        assertEquals(AppLanguage.SYSTEM, settings.language)

        val enSettings = settings.copy(language = AppLanguage.EN)
        val roundTrip = SettingsRepository.json.decodeFromString<AppSettings>(
            SettingsRepository.json.encodeToString(enSettings)
        )
        assertEquals(AppLanguage.EN, roundTrip.language)
    }

    @Test
    fun resolveAppStringsSupportsTurkishEnglishAndSystemFallback() {
        val tr = resolveAppStrings(AppLanguage.TR, Locale.US)
        assertEquals("Ayarlar", tr.settingsTitle)
        assertEquals("AÇIK", tr.switchOn)

        val en = resolveAppStrings(AppLanguage.EN, Locale("tr", "TR"))
        assertEquals("Settings", en.settingsTitle)
        assertEquals("ON", en.switchOn)

        val sysTr = resolveAppStrings(AppLanguage.SYSTEM, Locale("tr", "TR"))
        assertEquals("Rota Yenile", sysTr.refreshRoute)

        val sysEn = resolveAppStrings(AppLanguage.SYSTEM, Locale.US)
        assertEquals("Refresh Route", sysEn.refreshRoute)
    }

    @Test
    fun rustStatsDiagnosticsAndAutoTuneDeserializeCleanly() {
        val statsJson = """
            {
              "activeTcp": 4,
              "activeUdp": 2,
              "bypassedTotal": 19,
              "autoEscalations": 3,
              "dnsQueries": 42,
              "dnsCacheHits": 15,
              "quicBlocked": 7,
              "bytesTx": 12345,
              "bytesRx": 67890,
              "networkType": 2,
              "recentEvents": [
                {
                  "domain": "discord.com",
                  "strategy": "DisorderTlsRecSplit",
                  "networkType": 2,
                  "timestampMs": 1700000000000
                }
              ]
            }
        """.trimIndent()
        val stats = SettingsRepository.json.decodeFromString<DpiStats>(statsJson)
        assertEquals(4, stats.activeTcp)
        assertEquals(19L, stats.bypassedTotal)
        assertEquals(StrategyMode.DisorderTlsRecSplit, stats.recentEvents.first().strategy)

        val diagJson = """
            {
              "testedDomains": ["discord.com"],
              "strategies": [
                {
                  "strategy": "TlsRecSplit",
                  "passed": 1,
                  "total": 1,
                  "avgLatencyMs": 45,
                  "results": [
                    {
                      "domain": "discord.com",
                      "strategy": "TlsRecSplit",
                      "success": true,
                      "latencyMs": 45,
                      "error": null
                    }
                  ]
                }
              ],
              "recommendedStrategy": "TlsRecSplit"
            }
        """.trimIndent()
        val report = SettingsRepository.json.decodeFromString<DiagnosticsReport>(diagJson)
        assertEquals(StrategyMode.TlsRecSplit, report.recommendedStrategy)
        assertEquals(1, report.strategies.first().passed)

        val autoTuneJson = """
            {
              "strategy": "OobTlsRecSplit",
              "latencyMs": 38,
              "passed": 2,
              "total": 2,
              "probedDomain": "discord.com"
            }
        """.trimIndent()
        val autoTune = SettingsRepository.json.decodeFromString<AutoTuneResult>(autoTuneJson)
        assertEquals(StrategyMode.OobTlsRecSplit, autoTune.strategy)
        assertEquals(38L, autoTune.latencyMs)
        assertEquals(2, autoTune.passed)
    }
}
