package com.kostebek.dpi

import android.Manifest
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kostebek.dpi.service.KostebekVpnService
import com.kostebek.dpi.service.VpnState
import com.kostebek.dpi.ui.MainViewModel
import com.kostebek.dpi.ui.i18n.LocalStrings
import com.kostebek.dpi.ui.i18n.resolveAppStrings
import com.kostebek.dpi.ui.screens.AppsScreen
import com.kostebek.dpi.ui.screens.HomeScreen
import com.kostebek.dpi.ui.screens.SettingsScreen
import com.kostebek.dpi.ui.theme.KostebekTheme

private enum class Route {
    HOME,
    SETTINGS,
    APPS
}

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private var pendingForceTune = false

    private val vpnConsentLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            KostebekVpnService.start(this, forceTune = pendingForceTune)
        }
        pendingForceTune = false
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()

        setContent {
            KostebekTheme {
                KostebekRoot(
                    viewModel = viewModel,
                    onToggleVpn = { toggleVpn() },
                    onRecalibrate = { recalibrate() }
                )
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun toggleVpn() {
        val current = KostebekVpnService.state.value
        if (current == VpnState.CONNECTED || current == VpnState.CONNECTING || current == VpnState.TUNING) {
            KostebekVpnService.stop(this)
            return
        }
        startOrPrepareVpn(forceTune = false)
    }

    private fun recalibrate() {
        val current = KostebekVpnService.state.value
        if (current == VpnState.CONNECTED) {
            KostebekVpnService.recalibrate(this)
            return
        }
        if (current == VpnState.DISCONNECTED || current == VpnState.ERROR) {
            viewModel.clearCalibrationForCurrentNetwork()
            startOrPrepareVpn(forceTune = true)
        }
    }

    private fun startOrPrepareVpn(forceTune: Boolean) {
        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent == null) {
            KostebekVpnService.start(this, forceTune = forceTune)
        } else {
            pendingForceTune = forceTune
            vpnConsentLauncher.launch(prepareIntent)
        }
    }
}

@Composable
private fun KostebekRoot(
    viewModel: MainViewModel,
    onToggleVpn: () -> Unit,
    onRecalibrate: () -> Unit
) {
    var route by rememberSaveable { mutableStateOf(Route.HOME) }

    val vpnState by viewModel.vpnState.collectAsStateWithLifecycle()
    val statusDetail by viewModel.statusDetail.collectAsStateWithLifecycle()
    val startedAtMs by viewModel.startedAtMs.collectAsStateWithLifecycle()
    val networkType by viewModel.liveNetworkType.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val lastError by viewModel.lastError.collectAsStateWithLifecycle()
    val domains by viewModel.diagnosticDomains.collectAsStateWithLifecycle()
    val diagnosticsRunning by viewModel.diagnosticsRunning.collectAsStateWithLifecycle()
    val diagnosticsReport by viewModel.diagnosticsReport.collectAsStateWithLifecycle()
    val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
    val appsLoading by viewModel.appsLoading.collectAsStateWithLifecycle()

    val strings = remember(settings.language) {
        resolveAppStrings(settings.language)
    }

    BackHandler(enabled = route != Route.HOME) {
        route = when (route) {
            Route.APPS -> Route.SETTINGS
            Route.SETTINGS -> Route.HOME
            Route.HOME -> Route.HOME
        }
    }

    CompositionLocalProvider(LocalStrings provides strings) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
        ) {
            when (route) {
                Route.HOME -> HomeScreen(
                    vpnState = vpnState,
                    statusDetail = statusDetail,
                    startedAtMs = startedAtMs,
                    networkType = networkType,
                    settings = settings,
                    lastError = lastError,
                    onToggleVpn = onToggleVpn,
                    onRecalibrate = onRecalibrate,
                    onOpenSettings = { route = Route.SETTINGS }
                )
                Route.SETTINGS -> SettingsScreen(
                    activeNetworkType = networkType,
                    vpnState = vpnState,
                    settings = settings,
                    stats = stats,
                    diagnosticDomains = domains,
                    diagnosticsRunning = diagnosticsRunning,
                    diagnosticsReport = diagnosticsReport,
                    onBack = { route = Route.HOME },
                    onOpenApps = { route = Route.APPS },
                    onSetLanguage = viewModel::setLanguage,
                    onSetAutoTune = viewModel::setAutoTuneOnConnect,
                    onSetDohUrl = viewModel::setDohUrl,
                    onSelectPreset = viewModel::selectPreset,
                    onUpdateConfig = viewModel::updateConfig,
                    onAddDomain = viewModel::addDiagnosticDomain,
                    onRemoveDomain = viewModel::removeDiagnosticDomain,
                    onRunDiagnostics = viewModel::runManualDiagnostics,
                    onApplyRecommended = viewModel::applyRecommendedStrategy
                )
                Route.APPS -> AppsScreen(
                    settings = settings,
                    apps = installedApps,
                    isLoading = appsLoading,
                    onBack = { route = Route.SETTINGS },
                    onSetFilterMode = viewModel::setAppFilterMode,
                    onTogglePackage = viewModel::togglePackage
                )
            }
        }
    }
}
