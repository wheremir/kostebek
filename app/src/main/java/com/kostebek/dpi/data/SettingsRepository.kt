package com.kostebek.dpi.data

import android.content.Context
import com.kostebek.dpi.model.AppFilterMode
import com.kostebek.dpi.model.AppLanguage
import com.kostebek.dpi.model.AppSettings
import com.kostebek.dpi.model.DpiConfig
import com.kostebek.dpi.model.DpiPreset
import com.kostebek.dpi.model.StrategyMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class SettingsRepository private constructor(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun loadSettings(): AppSettings {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return AppSettings()
        return runCatching { json.decodeFromString<AppSettings>(raw) }.getOrElse { AppSettings() }
    }

    private fun persist(updated: AppSettings) {
        _settings.value = updated
        prefs.edit().putString(KEY_SETTINGS, json.encodeToString(updated)).apply()
    }

    fun selectPreset(isMobile: Boolean, preset: DpiPreset) {
        val cur = _settings.value
        val updated = if (isMobile) {
            val cfg = if (preset == DpiPreset.CUSTOM) cur.mobileConfig else preset.toConfig(cur.mobileConfig.dohUrl)
            cur.copy(mobilePreset = preset, mobileConfig = cfg, mobileCalibrated = false)
        } else {
            val cfg = if (preset == DpiPreset.CUSTOM) cur.wifiConfig else preset.toConfig(cur.wifiConfig.dohUrl)
            cur.copy(wifiPreset = preset, wifiConfig = cfg, wifiCalibrated = false)
        }
        persist(updated)
    }

    fun updateConfig(isMobile: Boolean, config: DpiConfig) {
        val cur = _settings.value
        val updated = if (isMobile) {
            cur.copy(mobilePreset = DpiPreset.CUSTOM, mobileConfig = config)
        } else {
            cur.copy(wifiPreset = DpiPreset.CUSTOM, wifiConfig = config)
        }
        persist(updated)
    }

    fun recordCalibration(isMobile: Boolean, strategy: StrategyMode, latencyMs: Long) {
        val cur = _settings.value
        val updated = if (isMobile) {
            val nextCfg = cur.mobileConfig.copy(
                strategy = strategy,
                tlsRecordSplit = strategy != StrategyMode.DisorderOnly && strategy != StrategyMode.Direct,
                autoEscalate = true
            )
            cur.copy(
                mobileConfig = nextCfg,
                mobileCalibrated = true,
                mobileLatencyMs = latencyMs
            )
        } else {
            val nextCfg = cur.wifiConfig.copy(
                strategy = strategy,
                tlsRecordSplit = strategy != StrategyMode.DisorderOnly && strategy != StrategyMode.Direct,
                autoEscalate = true
            )
            cur.copy(
                wifiConfig = nextCfg,
                wifiCalibrated = true,
                wifiLatencyMs = latencyMs
            )
        }
        persist(updated)
    }

    fun clearCalibration(isMobile: Boolean) {
        val cur = _settings.value
        val updated = if (isMobile) {
            cur.copy(mobileCalibrated = false, mobileLatencyMs = 0L)
        } else {
            cur.copy(wifiCalibrated = false, wifiLatencyMs = 0L)
        }
        persist(updated)
    }

    fun setAutoTuneOnConnect(enabled: Boolean) {
        persist(_settings.value.copy(autoTuneOnConnect = enabled))
    }

    fun setLanguage(language: AppLanguage) {
        persist(_settings.value.copy(language = language))
    }

    fun setDohUrl(url: String) {
        val cur = _settings.value
        persist(
            cur.copy(
                wifiConfig = cur.wifiConfig.copy(dohUrl = url),
                mobileConfig = cur.mobileConfig.copy(dohUrl = url)
            )
        )
    }

    fun setAppFilterMode(mode: AppFilterMode) {
        persist(_settings.value.copy(appFilterMode = mode))
    }

    fun togglePackage(packageName: String) {
        val cur = _settings.value
        val nextSet = cur.filteredPackages.toMutableSet()
        if (!nextSet.add(packageName)) {
            nextSet.remove(packageName)
        }
        persist(cur.copy(filteredPackages = nextSet))
    }

    companion object {
        private const val PREFS_NAME = "kostebek_prefs"
        private const val KEY_SETTINGS = "app_settings_v1"

        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        @Volatile
        private var instance: SettingsRepository? = null

        fun get(context: Context): SettingsRepository {
            return instance ?: synchronized(this) {
                instance ?: SettingsRepository(context).also { instance = it }
            }
        }
    }
}
