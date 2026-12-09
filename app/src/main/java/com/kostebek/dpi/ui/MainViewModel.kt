package com.kostebek.dpi.ui

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kostebek.dpi.data.SettingsRepository
import com.kostebek.dpi.model.AppFilterMode
import com.kostebek.dpi.model.AppLanguage
import com.kostebek.dpi.model.AppSettings
import com.kostebek.dpi.model.DiagnosticsReport
import com.kostebek.dpi.model.DpiConfig
import com.kostebek.dpi.model.DpiPreset
import com.kostebek.dpi.model.DpiStats
import com.kostebek.dpi.model.NetworkType
import com.kostebek.dpi.model.StrategyMode
import com.kostebek.dpi.net.DohClient
import com.kostebek.dpi.net.NativeBridge
import com.kostebek.dpi.net.NativeCallback
import com.kostebek.dpi.net.NetworkMonitor
import com.kostebek.dpi.service.KostebekVpnService
import com.kostebek.dpi.service.VpnState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString

data class InstalledApp(
    val packageName: String,
    val label: String
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = SettingsRepository.get(application)
    private val networkMonitor = NetworkMonitor(application)
    private val dohClient = DohClient { networkMonitor.activeNetwork.value }

    val settings: StateFlow<AppSettings> = repo.settings
    val vpnState: StateFlow<VpnState> = KostebekVpnService.state
    val statusDetail: StateFlow<String> = KostebekVpnService.statusDetail
    val startedAtMs: StateFlow<Long> = KostebekVpnService.startedAtMs
    val lastError: StateFlow<String?> = KostebekVpnService.lastError

    val liveNetworkType: StateFlow<NetworkType> = combine(
        vpnState,
        KostebekVpnService.currentNetworkType,
        networkMonitor.activeNetworkType
    ) { state, svcNet, monNet ->
        if ((state == VpnState.CONNECTED || state == VpnState.TUNING || state == VpnState.CONNECTING) &&
            svcNet != NetworkType.UNKNOWN
        ) {
            svcNet
        } else {
            monNet
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), NetworkType.UNKNOWN)

    private val _stats = MutableStateFlow(DpiStats())
    val stats: StateFlow<DpiStats> = _stats.asStateFlow()

    private val _diagnosticsRunning = MutableStateFlow(false)
    val diagnosticsRunning: StateFlow<Boolean> = _diagnosticsRunning.asStateFlow()

    private val _diagnosticsReport = MutableStateFlow<DiagnosticsReport?>(null)
    val diagnosticsReport: StateFlow<DiagnosticsReport?> = _diagnosticsReport.asStateFlow()

    private val _diagnosticDomains = MutableStateFlow(
        listOf("discord.com", "gateway.discord.gg", "roblox.com", "pastebin.com")
    )
    val diagnosticDomains: StateFlow<List<String>> = _diagnosticDomains.asStateFlow()

    private val _installedApps = MutableStateFlow<List<InstalledApp>>(emptyList())
    val installedApps: StateFlow<List<InstalledApp>> = _installedApps.asStateFlow()

    private val _appsLoading = MutableStateFlow(false)
    val appsLoading: StateFlow<Boolean> = _appsLoading.asStateFlow()

    init {
        networkMonitor.start()
        viewModelScope.launch(Dispatchers.IO) {
            while (isActive) {
                if (KostebekVpnService.state.value == VpnState.CONNECTED) {
                    _stats.value = KostebekVpnService.readStats()
                } else {
                    _stats.value = DpiStats()
                }
                delay(1000)
            }
        }
        loadInstalledApps()
    }

    override fun onCleared() {
        networkMonitor.stop()
        super.onCleared()
    }

    fun setAutoTuneOnConnect(enabled: Boolean) {
        repo.setAutoTuneOnConnect(enabled)
    }

    fun setLanguage(language: AppLanguage) {
        repo.setLanguage(language)
    }

    fun setDohUrl(url: String) {
        repo.setDohUrl(url)
    }

    fun clearCalibrationForCurrentNetwork() {
        val isMobile = liveNetworkType.value == NetworkType.MOBILE
        repo.clearCalibration(isMobile)
    }

    fun selectPreset(isMobile: Boolean, preset: DpiPreset) {
        repo.selectPreset(isMobile, preset)
    }

    fun updateConfig(isMobile: Boolean, config: DpiConfig) {
        repo.updateConfig(isMobile, config)
    }

    fun applyRecommendedStrategy(isMobile: Boolean, strategy: StrategyMode) {
        repo.recordCalibration(isMobile, strategy, 0L)
    }

    fun setAppFilterMode(mode: AppFilterMode) {
        repo.setAppFilterMode(mode)
    }

    fun togglePackage(packageName: String) {
        repo.togglePackage(packageName)
    }

    fun addDiagnosticDomain(domain: String) {
        val clean = domain.trim().lowercase()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
        if (clean.isNotBlank() && clean.contains(".") && clean !in _diagnosticDomains.value) {
            _diagnosticDomains.value = _diagnosticDomains.value + clean
        }
    }

    fun removeDiagnosticDomain(domain: String) {
        if (_diagnosticDomains.value.size > 1) {
            _diagnosticDomains.value = _diagnosticDomains.value - domain
        }
    }

    fun runManualDiagnostics() {
        if (_diagnosticsRunning.value) return
        _diagnosticsRunning.value = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                networkMonitor.snapshotCurrentNetworks()
                val netType = liveNetworkType.value
                val cfg = settings.value.configFor(netType)
                val targetsJson = SettingsRepository.json.encodeToString(_diagnosticDomains.value)
                val cfgJson = SettingsRepository.json.encodeToString(cfg)
                val callback = object : NativeCallback {
                    override fun protectSocket(fd: Int): Boolean {
                        return KostebekVpnService.protectExternalFd(fd)
                    }

                    override fun resolveDoh(query: ByteArray, providerUrl: String): ByteArray? {
                        return dohClient.resolve(query, providerUrl)
                    }
                }
                val reportJson = NativeBridge.nativeRunDiagnostics(targetsJson, cfgJson, callback)
                val parsed = runCatching {
                    SettingsRepository.json.decodeFromString<DiagnosticsReport>(reportJson)
                }.getOrNull()
                _diagnosticsReport.value = parsed
            } finally {
                _diagnosticsRunning.value = false
            }
        }
    }

    fun loadInstalledApps() {
        if (_appsLoading.value) return
        _appsLoading.value = true
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val pm = ctx.packageManager
            val selfPkg = ctx.packageName
            val launcherIntent = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
            val list = runCatching {
                val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.queryIntentActivities(
                        launcherIntent,
                        PackageManager.ResolveInfoFlags.of(0L)
                    )
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryIntentActivities(launcherIntent, 0)
                }
                resolved
                    .asSequence()
                    .mapNotNull { it.activityInfo?.applicationInfo }
                    .distinctBy { it.packageName }
                    .filter { it.packageName != selfPkg }
                    .map { info ->
                        InstalledApp(
                            packageName = info.packageName,
                            label = pm.getApplicationLabel(info).toString()
                        )
                    }
                    .sortedBy { it.label.lowercase() }
                    .toList()
            }.getOrElse { emptyList() }
            _installedApps.value = list
            _appsLoading.value = false
        }
    }
}
