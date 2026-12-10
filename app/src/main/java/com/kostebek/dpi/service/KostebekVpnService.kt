package com.kostebek.dpi.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Network
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.OsConstants
import androidx.core.app.NotificationCompat
import com.kostebek.dpi.MainActivity
import com.kostebek.dpi.R
import com.kostebek.dpi.data.SettingsRepository
import com.kostebek.dpi.model.AppFilterMode
import com.kostebek.dpi.model.AutoTuneResult
import com.kostebek.dpi.model.DpiConfig
import com.kostebek.dpi.model.DpiStats
import com.kostebek.dpi.model.NetworkType
import com.kostebek.dpi.net.DohClient
import com.kostebek.dpi.net.NativeBridge
import com.kostebek.dpi.net.NativeCallback
import com.kostebek.dpi.net.NetworkMonitor
import com.kostebek.dpi.ui.i18n.AppStrings
import com.kostebek.dpi.ui.i18n.resolveAppStrings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString

enum class VpnState {
    DISCONNECTED,
    TUNING,
    CONNECTING,
    CONNECTED,
    ERROR
}

class KostebekVpnService : VpnService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var settingsRepo: SettingsRepository
    private lateinit var networkMonitor: NetworkMonitor
    private lateinit var dohClient: DohClient

    private var startupJob: Job? = null
    private var recalibrateJob: Job? = null
    private var networkObserverJob: Job? = null
    private var settingsObserverJob: Job? = null
    private var lastObservedNet: Network? = null
    private var lastObservedNetType: NetworkType = NetworkType.UNKNOWN

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        settingsRepo = SettingsRepository.get(this)
        networkMonitor = NetworkMonitor(this)
        networkMonitor.start()
        dohClient = DohClient { networkMonitor.activeNetwork.value }
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopVpnInternal()
                return START_NOT_STICKY
            }
            ACTION_START_RECALIBRATE -> {
                if (_state.value == VpnState.DISCONNECTED || _state.value == VpnState.ERROR) {
                    startVpnInternal(forceTune = true)
                } else if (_state.value == VpnState.CONNECTED) {
                    recalibrateWhileConnected()
                }
            }
            ACTION_RECALIBRATE_LIVE -> {
                if (_state.value == VpnState.CONNECTED) {
                    recalibrateWhileConnected()
                } else if (_state.value == VpnState.DISCONNECTED || _state.value == VpnState.ERROR) {
                    startVpnInternal(forceTune = true)
                }
            }
            ACTION_START, null -> {
                if (_state.value == VpnState.DISCONNECTED || _state.value == VpnState.ERROR) {
                    startVpnInternal(forceTune = false)
                }
            }
        }
        return START_STICKY
    }

    override fun onRevoke() {
        stopVpnInternal()
        super.onRevoke()
    }

    override fun onDestroy() {
        activeInstance = null
        stopVpnInternal()
        networkMonitor.stop()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun currentStrings(): AppStrings =
        resolveAppStrings(settingsRepo.settings.value.language)

    private fun effectiveConfig(netType: NetworkType): DpiConfig {
        val base = settingsRepo.settings.value.configFor(netType)
        val ip = networkMonitor.activeIpSupport.value
        val effectiveForceIpv4 = when {
            !ip.hasIpv6 && ip.hasIpv4 -> true
            !ip.hasIpv4 && ip.hasIpv6 -> false
            else -> base.forceIpv4Dns
        }
        return base.copy(forceIpv4Dns = effectiveForceIpv4)
    }

    private fun startVpnInternal(forceTune: Boolean) {
        startupJob?.cancel()
        _lastError.value = null
        networkMonitor.snapshotCurrentNetworks()
        val netType = networkMonitor.activeNetworkType.value
        lastObservedNet = networkMonitor.activeNetwork.value
        lastObservedNetType = netType
        _currentNetworkType.value = netType

        val initialSettings = settingsRepo.settings.value
        val s = resolveAppStrings(initialSettings.language)
        val netLabel = s.networkLabel(netType)
        val needsTune = forceTune || (initialSettings.autoTuneOnConnect && !initialSettings.isCalibratedFor(netType))

        if (needsTune) {
            _state.value = VpnState.TUNING
            _statusDetail.value = s.statusFindingRoute
            startForegroundNotification(s.notifFindingTitle, s.notifFindingSubtitle(netLabel), s.notifStopAction)
        } else {
            _state.value = VpnState.CONNECTING
            _statusDetail.value = s.statusTunnelConnecting
            startForegroundNotification(s.notifConnectingTitle, netLabel, s.notifStopAction)
        }

        startupJob = serviceScope.launch {
            if (needsTune && netType != NetworkType.UNKNOWN) {
                val baseCfg = effectiveConfig(netType)
                val tuneResult = runAutoTuneBlocking(baseCfg, protectWithVpn = false)
                if (!isActive) return@launch
                if (tuneResult != null && tuneResult.passed > 0) {
                    settingsRepo.recordCalibration(
                        isMobile = netType == NetworkType.MOBILE,
                        strategy = tuneResult.strategy,
                        latencyMs = tuneResult.latencyMs
                    )
                }
            }

            if (!isActive) return@launch
            val curStrings = currentStrings()
            _state.value = VpnState.CONNECTING
            _statusDetail.value = curStrings.statusTunnelConnecting

            val currentSettings = settingsRepo.settings.value
            val activeCfg = effectiveConfig(netType)

            val builder = Builder()
                .setSession(getString(R.string.app_name))
                .setMtu(activeCfg.mtu)
                .addAddress("10.8.0.2", 32)
                .addRoute("0.0.0.0", 0)
                .addDnsServer("10.8.0.1")
                .addAddress("fd00:10:8::2", 128)
                .addRoute("::", 0)
                .addDnsServer("fd00:10:8::1")
                .allowFamily(OsConstants.AF_INET)
                .allowFamily(OsConstants.AF_INET6)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                builder.setMetered(netType == NetworkType.MOBILE)
            }

            networkMonitor.activeNetwork.value?.let { net ->
                builder.setUnderlyingNetworks(arrayOf(net))
            }

            if (currentSettings.appFilterMode == AppFilterMode.INCLUDE_ONLY &&
                currentSettings.filteredPackages.isNotEmpty()
            ) {
                val allowed = currentSettings.filteredPackages.filter { it != packageName }
                if (allowed.isNotEmpty()) {
                    allowed.forEach { pkg -> runCatching { builder.addAllowedApplication(pkg) } }
                } else {
                    runCatching { builder.addDisallowedApplication(packageName) }
                }
            } else {
                runCatching { builder.addDisallowedApplication(packageName) }
                currentSettings.filteredPackages.forEach { pkg ->
                    runCatching { builder.addDisallowedApplication(pkg) }
                }
            }

            val tunPfd = runCatching { builder.establish() }.getOrNull()
            if (tunPfd == null) {
                _lastError.value = curStrings.errVpnPermission
                _statusDetail.value = ""
                _state.value = VpnState.ERROR
                stopForegroundCompat()
                stopSelf()
                return@launch
            }

            val tunFd = tunPfd.detachFd()
            val configJson = SettingsRepository.json.encodeToString(activeCfg)
            val callback = buildNativeCallback(protectWithVpn = true)

            val started = NativeBridge.nativeStart(tunFd, configJson, netType.code, callback)
            if (!started) {
                _lastError.value = curStrings.errNativeStart
                _statusDetail.value = ""
                _state.value = VpnState.ERROR
                stopForegroundCompat()
                stopSelf()
                return@launch
            }

            _startedAtMs.value = System.currentTimeMillis()
            _statusDetail.value = ""
            _state.value = VpnState.CONNECTED
            updateNotification(
                curStrings.notifOpenTitle(curStrings.networkLabel(netType)),
                curStrings.strategyLabel(activeCfg.strategy),
                curStrings.notifStopAction
            )
            startObservers()
        }
    }

    private fun recalibrateWhileConnected() {
        if (recalibrateJob?.isActive == true) return
        recalibrateJob = serviceScope.launch {
            val netType = networkMonitor.activeNetworkType.value
            if (netType == NetworkType.UNKNOWN) return@launch
            val s = currentStrings()
            val netLabel = s.networkLabel(netType)
            _statusDetail.value = s.statusRecalibrating
            updateNotification(s.notifRecalibratingTitle(netLabel), s.notifPleaseWait, s.notifStopAction)

            val baseCfg = effectiveConfig(netType)
            val tuneResult = runAutoTuneBlocking(baseCfg, protectWithVpn = true)
            if (tuneResult != null && tuneResult.passed > 0) {
                settingsRepo.recordCalibration(
                    isMobile = netType == NetworkType.MOBILE,
                    strategy = tuneResult.strategy,
                    latencyMs = tuneResult.latencyMs
                )
            }
            val updatedCfg = effectiveConfig(netType)
            NativeBridge.nativeUpdateConfig(
                SettingsRepository.json.encodeToString(updatedCfg),
                netType.code
            )
            _statusDetail.value = ""
            val latest = currentStrings()
            updateNotification(
                latest.notifOpenTitle(latest.networkLabel(netType)),
                latest.strategyLabel(updatedCfg.strategy),
                latest.notifStopAction
            )
        }
    }

    private fun runAutoTuneBlocking(
        baseCfg: DpiConfig,
        protectWithVpn: Boolean
    ): AutoTuneResult? {
        val cfgJson = SettingsRepository.json.encodeToString(baseCfg)
        val callback = buildNativeCallback(protectWithVpn)
        return runCatching {
            val raw = NativeBridge.nativeAutoTune(cfgJson, callback)
            SettingsRepository.json.decodeFromString<AutoTuneResult>(raw)
        }.getOrNull()
    }

    private fun buildNativeCallback(protectWithVpn: Boolean): NativeCallback {
        return object : NativeCallback {
            override fun protectSocket(fd: Int): Boolean {
                if (protectWithVpn && !protect(fd)) {
                    return false
                }
                val net = networkMonitor.activeNetwork.value
                if (net != null) {
                    runCatching {
                        ParcelFileDescriptor.fromFd(fd).use { dup ->
                            net.bindSocket(dup.fileDescriptor)
                        }
                    }
                }
                return true
            }

            override fun resolveDoh(query: ByteArray, providerUrl: String): ByteArray? {
                return dohClient.resolve(query, providerUrl)
            }
        }
    }

    private fun startObservers() {
        networkObserverJob?.cancel()
        networkObserverJob = serviceScope.launch {
            combine(networkMonitor.activeNetwork, networkMonitor.activeIpSupport) { net, _ ->
                net
            }.collectLatest { net ->
                if (_state.value != VpnState.CONNECTED) return@collectLatest
                val nextType = networkMonitor.activeNetworkType.value
                setUnderlyingNetworks(net?.let { arrayOf(it) })

                val networkSwitched = nextType != lastObservedNetType || net != lastObservedNet
                val currentSettings = settingsRepo.settings.value
                val s = resolveAppStrings(currentSettings.language)
                val cfg = effectiveConfig(nextType)

                if (networkSwitched) {
                    val typeChanged = nextType != lastObservedNetType
                    lastObservedNet = net
                    lastObservedNetType = nextType
                    _currentNetworkType.value = nextType
                    dohClient.resetConnections()

                    NativeBridge.nativeOnNetworkChanged(
                        SettingsRepository.json.encodeToString(cfg),
                        nextType.code
                    )
                    updateNotification(
                        s.notifOpenTitle(s.networkLabel(nextType)),
                        s.strategyLabel(cfg.strategy),
                        s.notifStopAction
                    )

                    if (typeChanged &&
                        nextType != NetworkType.UNKNOWN &&
                        currentSettings.autoTuneOnConnect &&
                        !currentSettings.isCalibratedFor(nextType)
                    ) {
                        val tuneResult = runAutoTuneBlocking(cfg, protectWithVpn = true)
                        if (tuneResult != null && tuneResult.passed > 0) {
                            settingsRepo.recordCalibration(
                                isMobile = nextType == NetworkType.MOBILE,
                                strategy = tuneResult.strategy,
                                latencyMs = tuneResult.latencyMs
                            )
                            val tunedCfg = effectiveConfig(nextType)
                            NativeBridge.nativeUpdateConfig(
                                SettingsRepository.json.encodeToString(tunedCfg),
                                nextType.code
                            )
                            val latest = currentStrings()
                            updateNotification(
                                latest.notifOpenTitle(latest.networkLabel(nextType)),
                                latest.strategyLabel(tunedCfg.strategy),
                                latest.notifStopAction
                            )
                        }
                    }
                } else {
                    NativeBridge.nativeUpdateConfig(
                        SettingsRepository.json.encodeToString(cfg),
                        nextType.code
                    )
                }
            }
        }

        settingsObserverJob?.cancel()
        settingsObserverJob = serviceScope.launch {
            settingsRepo.settings.collectLatest { appSettings ->
                if (_state.value != VpnState.CONNECTED) return@collectLatest
                val netType = networkMonitor.activeNetworkType.value
                val cfg = effectiveConfig(netType)
                val s = resolveAppStrings(appSettings.language)
                NativeBridge.nativeUpdateConfig(
                    SettingsRepository.json.encodeToString(cfg),
                    netType.code
                )
                updateNotification(
                    s.notifOpenTitle(s.networkLabel(netType)),
                    s.strategyLabel(cfg.strategy),
                    s.notifStopAction
                )
            }
        }
    }

    private fun stopVpnInternal() {
        startupJob?.cancel()
        startupJob = null
        recalibrateJob?.cancel()
        recalibrateJob = null
        networkObserverJob?.cancel()
        networkObserverJob = null
        settingsObserverJob?.cancel()
        settingsObserverJob = null

        if (_state.value == VpnState.CONNECTED || _state.value == VpnState.CONNECTING) {
            runCatching { NativeBridge.nativeStop() }
        }
        _state.value = VpnState.DISCONNECTED
        _statusDetail.value = ""
        _startedAtMs.value = 0L
        stopForegroundCompat()
        stopSelf()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.vpn_notification_channel),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(title: String, subtitle: String, stopLabel: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, KostebekVpnService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_kostebek_tile)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, stopLabel, stopIntent)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun startForegroundNotification(title: String, subtitle: String, stopLabel: String) {
        val notif = buildNotification(title, subtitle, stopLabel)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notif)
        }
    }

    private fun updateNotification(title: String, subtitle: String, stopLabel: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm?.notify(NOTIFICATION_ID, buildNotification(title, subtitle, stopLabel))
    }

    private fun stopForegroundCompat() {
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    companion object {
        const val ACTION_START = "com.kostebek.dpi.action.START"
        const val ACTION_START_RECALIBRATE = "com.kostebek.dpi.action.START_RECALIBRATE"
        const val ACTION_RECALIBRATE_LIVE = "com.kostebek.dpi.action.RECALIBRATE_LIVE"
        const val ACTION_STOP = "com.kostebek.dpi.action.STOP"
        private const val CHANNEL_ID = "kostebek_vpn_channel"
        private const val NOTIFICATION_ID = 1001

        @Volatile
        private var activeInstance: KostebekVpnService? = null

        private val _state = MutableStateFlow(VpnState.DISCONNECTED)
        val state: StateFlow<VpnState> = _state.asStateFlow()

        private val _statusDetail = MutableStateFlow("")
        val statusDetail: StateFlow<String> = _statusDetail.asStateFlow()

        private val _startedAtMs = MutableStateFlow(0L)
        val startedAtMs: StateFlow<Long> = _startedAtMs.asStateFlow()

        private val _currentNetworkType = MutableStateFlow(NetworkType.UNKNOWN)
        val currentNetworkType: StateFlow<NetworkType> = _currentNetworkType.asStateFlow()

        private val _lastError = MutableStateFlow<String?>(null)
        val lastError: StateFlow<String?> = _lastError.asStateFlow()

        fun protectExternalFd(fd: Int): Boolean {
            return activeInstance?.protect(fd) ?: true
        }

        fun start(context: Context, forceTune: Boolean = false) {
            val intent = Intent(context, KostebekVpnService::class.java).apply {
                action = if (forceTune) ACTION_START_RECALIBRATE else ACTION_START
            }
            startForegroundCompat(context, intent)
        }

        fun recalibrate(context: Context) {
            val intent = Intent(context, KostebekVpnService::class.java).apply {
                action = ACTION_RECALIBRATE_LIVE
            }
            startForegroundCompat(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, KostebekVpnService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        private fun startForegroundCompat(context: Context, intent: Intent) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun readStats(): DpiStats {
            if (_state.value != VpnState.CONNECTED) return DpiStats()
            return runCatching {
                val raw = NativeBridge.nativeGetStatsJson()
                SettingsRepository.json.decodeFromString<DpiStats>(raw)
            }.getOrElse { DpiStats() }
        }
    }
}
