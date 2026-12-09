package com.kostebek.dpi.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kostebek.dpi.model.AppFilterMode
import com.kostebek.dpi.model.AppLanguage
import com.kostebek.dpi.model.AppSettings
import com.kostebek.dpi.model.DiagnosticsReport
import com.kostebek.dpi.model.DohProvider
import com.kostebek.dpi.model.DpiConfig
import com.kostebek.dpi.model.DpiPreset
import com.kostebek.dpi.model.DpiStats
import com.kostebek.dpi.model.NetworkType
import com.kostebek.dpi.model.SplitPosition
import com.kostebek.dpi.model.StrategyMode
import com.kostebek.dpi.service.VpnState
import com.kostebek.dpi.ui.i18n.LocalStrings
import com.kostebek.dpi.ui.theme.BoneWhite
import com.kostebek.dpi.ui.theme.CarbonBg
import com.kostebek.dpi.ui.theme.DangerRed
import com.kostebek.dpi.ui.theme.HairlineStroke
import com.kostebek.dpi.ui.theme.SaffronAmber
import com.kostebek.dpi.ui.theme.SignalCoral
import com.kostebek.dpi.ui.theme.SignalCoralDark
import com.kostebek.dpi.ui.theme.StoneGray
import com.kostebek.dpi.ui.theme.SurfaceGraphite
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    activeNetworkType: NetworkType,
    vpnState: VpnState,
    settings: AppSettings,
    stats: DpiStats,
    diagnosticDomains: List<String>,
    diagnosticsRunning: Boolean,
    diagnosticsReport: DiagnosticsReport?,
    onBack: () -> Unit,
    onOpenApps: () -> Unit,
    onSetLanguage: (AppLanguage) -> Unit,
    onSetAutoTune: (Boolean) -> Unit,
    onSetDohUrl: (String) -> Unit,
    onSelectPreset: (Boolean, DpiPreset) -> Unit,
    onUpdateConfig: (Boolean, DpiConfig) -> Unit,
    onAddDomain: (String) -> Unit,
    onRemoveDomain: (String) -> Unit,
    onRunDiagnostics: () -> Unit,
    onApplyRecommended: (Boolean, StrategyMode) -> Unit
) {
    val s = LocalStrings.current
    val context = LocalContext.current
    var showAdvanced by remember { mutableStateOf(false) }
    var editingMobile by remember(activeNetworkType) {
        mutableStateOf(activeNetworkType == NetworkType.MOBILE)
    }
    var domainInput by remember { mutableStateOf("") }

    val cfg = if (editingMobile) settings.mobileConfig else settings.wifiConfig
    val preset = if (editingMobile) settings.mobilePreset else settings.wifiPreset
    val activeNetLabel = s.networkLabel(activeNetworkType)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CarbonBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = s.backLabel,
                    tint = BoneWhite
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = s.settingsTitle,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = BoneWhite
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        SettingsCard(s.generalSettingsTitle) {
            Text(
                text = s.languageTitle,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = BoneWhite
            )
            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                AppLanguage.entries.forEach { lang ->
                    FilterChip(
                        selected = settings.language == lang,
                        onClick = { onSetLanguage(lang) },
                        label = { Text(s.languageOptionLabel(lang)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SignalCoralDark,
                            selectedLabelColor = BoneWhite
                        )
                    )
                }
            }

            HorizontalDivider(color = HairlineStroke, modifier = Modifier.padding(vertical = 10.dp))

            SettingSwitchRow(
                title = s.autoTuneTitle,
                subtitle = s.autoTuneSubtitle,
                checked = settings.autoTuneOnConnect,
                onCheckedChange = onSetAutoTune
            )

            HorizontalDivider(color = HairlineStroke, modifier = Modifier.padding(vertical = 10.dp))

            Text(
                text = s.dohTitle,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = BoneWhite
            )
            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                DohProvider.entries.forEach { provider ->
                    val selected = settings.wifiConfig.dohUrl == provider.url
                    FilterChip(
                        selected = selected,
                        onClick = { onSetDohUrl(provider.url) },
                        label = { Text(provider.shortLabel) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SignalCoralDark,
                            selectedLabelColor = BoneWhite
                        )
                    )
                }
            }

            HorizontalDivider(color = HairlineStroke, modifier = Modifier.padding(vertical = 10.dp))

            val filterSummary = if (settings.filteredPackages.isEmpty()) {
                s.appFilterAll
            } else {
                val count = settings.filteredPackages.size
                if (settings.appFilterMode == AppFilterMode.EXCLUDE_SELECTED) {
                    s.appFilterExcludedCount(count)
                } else {
                    s.appFilterIncludedCount(count)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenApps)
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = s.appFilterTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = BoneWhite
                    )
                    Text(
                        text = filterSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = StoneGray
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = StoneGray
                )
            }

            HorizontalDivider(color = HairlineStroke, modifier = Modifier.padding(vertical = 10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                            runCatching {
                                val pkgIntent = Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:${context.packageName}")
                                )
                                context.startActivity(pkgIntent)
                            }.onFailure {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                    )
                                }
                            }
                        }
                    }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.BatteryChargingFull,
                    contentDescription = null,
                    tint = SaffronAmber,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = s.batteryTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = BoneWhite
                    )
                    Text(
                        text = s.batterySubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = StoneGray
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = StoneGray
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Surface(
            onClick = { showAdvanced = !showAdvanced },
            shape = RoundedCornerShape(16.dp),
            color = SurfaceGraphite,
            border = BorderStroke(1.dp, HairlineStroke),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = s.advancedTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = BoneWhite
                    )
                    Text(
                        text = s.advancedSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = StoneGray
                    )
                }
                Icon(
                    imageVector = if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = BoneWhite
                )
            }
        }

        AnimatedVisibility(visible = showAdvanced) {
            Column(modifier = Modifier.padding(top = 12.dp)) {
                if (vpnState == VpnState.CONNECTED) {
                    SettingsCard(s.liveMetricsTitle) {
                        Text(
                            text = s.liveMetricsSummary1(
                                stats.bypassedTotal,
                                stats.autoEscalations,
                                stats.quicBlocked
                            ),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = BoneWhite
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = s.liveMetricsSummary2(
                                stats.dnsQueries,
                                stats.dnsCacheHits,
                                stats.activeTcp,
                                stats.activeUdp
                            ),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            color = StoneGray
                        )
                        if (stats.recentEvents.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            stats.recentEvents.take(5).forEach { ev ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = ev.domain,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = BoneWhite
                                    )
                                    Text(
                                        text = s.strategyLabel(ev.strategy),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SignalCoral
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }

                SettingsCard(s.manualProfileTitle) {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = !editingMobile,
                            onClick = { editingMobile = false },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.Wifi,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        ) {
                            Text(s.wifiTab)
                        }
                        SegmentedButton(
                            selected = editingMobile,
                            onClick = { editingMobile = true },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.SignalCellularAlt,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        ) {
                            Text(s.mobileTab)
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DpiPreset.entries.forEach { p ->
                            FilterChip(
                                selected = preset == p,
                                onClick = { onSelectPreset(editingMobile, p) },
                                label = { Text(s.presetTitle(p)) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))

                    StrategyMode.entries.forEach { mode ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onUpdateConfig(
                                        editingMobile,
                                        cfg.copy(
                                            strategy = mode,
                                            tlsRecordSplit = mode != StrategyMode.DisorderOnly && mode != StrategyMode.Direct
                                        )
                                    )
                                }
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = cfg.strategy == mode,
                                onClick = {
                                    onUpdateConfig(
                                        editingMobile,
                                        cfg.copy(
                                            strategy = mode,
                                            tlsRecordSplit = mode != StrategyMode.DisorderOnly && mode != StrategyMode.Direct
                                        )
                                    )
                                }
                            )
                            Column(modifier = Modifier.padding(start = 4.dp)) {
                                Text(
                                    text = s.strategyLabel(mode),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = BoneWhite
                                )
                                Text(
                                    text = s.strategyDesc(mode),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StoneGray
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = s.sniSplitLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = BoneWhite
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SplitPosition.entries.forEach { pos ->
                            FilterChip(
                                selected = cfg.splitPosition == pos,
                                onClick = { onUpdateConfig(editingMobile, cfg.copy(splitPosition = pos)) },
                                label = { Text(s.splitPositionLabel(pos)) }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = s.disorderTtlLabel(cfg.disorderTtl),
                        style = MaterialTheme.typography.labelLarge,
                        color = SignalCoral
                    )
                    Slider(
                        value = cfg.disorderTtl.toFloat(),
                        onValueChange = { v ->
                            onUpdateConfig(
                                editingMobile,
                                cfg.copy(disorderTtl = v.roundToInt().coerceIn(1, 12))
                            )
                        },
                        valueRange = 1f..12f,
                        steps = 10
                    )

                    Text(
                        text = s.mtuLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = BoneWhite
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1280, 1380, 1420, 1500).forEach { mtuVal ->
                            FilterChip(
                                selected = cfg.mtu == mtuVal,
                                onClick = { onUpdateConfig(editingMobile, cfg.copy(mtu = mtuVal)) },
                                label = { Text(mtuVal.toString()) }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    SettingSwitchRow(
                        title = s.autoEscalateTitle,
                        subtitle = s.autoEscalateSubtitle,
                        checked = cfg.autoEscalate,
                        onCheckedChange = { onUpdateConfig(editingMobile, cfg.copy(autoEscalate = it)) }
                    )
                    SettingSwitchRow(
                        title = s.tlsSplitTitle,
                        subtitle = s.tlsSplitSubtitle,
                        checked = cfg.tlsRecordSplit,
                        onCheckedChange = { onUpdateConfig(editingMobile, cfg.copy(tlsRecordSplit = it)) }
                    )
                    SettingSwitchRow(
                        title = s.blockQuicTitle,
                        subtitle = s.blockQuicSubtitle,
                        checked = cfg.blockQuic,
                        onCheckedChange = { onUpdateConfig(editingMobile, cfg.copy(blockQuic = it)) }
                    )
                    SettingSwitchRow(
                        title = s.udpBurstTitle,
                        subtitle = s.udpBurstSubtitle,
                        checked = cfg.udpFakeBurst,
                        onCheckedChange = { onUpdateConfig(editingMobile, cfg.copy(udpFakeBurst = it)) }
                    )
                    SettingSwitchRow(
                        title = s.forceIpv4Title,
                        subtitle = s.forceIpv4Subtitle,
                        checked = cfg.forceIpv4Dns,
                        onCheckedChange = { onUpdateConfig(editingMobile, cfg.copy(forceIpv4Dns = it)) }
                    )
                    SettingSwitchRow(
                        title = s.httpMixTitle,
                        subtitle = s.httpMixSubtitle,
                        checked = cfg.httpHostMix,
                        onCheckedChange = { onUpdateConfig(editingMobile, cfg.copy(httpHostMix = it)) }
                    )
                    SettingSwitchRow(
                        title = s.httpNoSpaceTitle,
                        subtitle = s.httpNoSpaceSubtitle,
                        checked = cfg.httpRemoveSpace,
                        onCheckedChange = { onUpdateConfig(editingMobile, cfg.copy(httpRemoveSpace = it)) }
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                SettingsCard(s.detailedTestTitle) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        diagnosticDomains.forEach { domain ->
                            InputChip(
                                selected = false,
                                onClick = { onRemoveDomain(domain) },
                                label = { Text(domain) },
                                trailingIcon = {
                                    if (diagnosticDomains.size > 1) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = s.removeLabel,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = domainInput,
                            onValueChange = { domainInput = it },
                            placeholder = { Text(s.domainPlaceholder) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        IconButton(
                            onClick = {
                                onAddDomain(domainInput)
                                domainInput = ""
                            }
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = s.addLabel, tint = SignalCoral)
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = onRunDiagnostics,
                        enabled = !diagnosticsRunning,
                        colors = ButtonDefaults.buttonColors(containerColor = SignalCoral),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (diagnosticsRunning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = BoneWhite
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(s.testingLabel)
                        } else {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(s.runAllStrategiesLabel(activeNetLabel))
                        }
                    }

                    if (diagnosticsReport != null) {
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = {
                                onApplyRecommended(
                                    activeNetworkType == NetworkType.MOBILE,
                                    diagnosticsReport.recommendedStrategy
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                s.applyRecommendedLabel(
                                    s.strategyLabel(diagnosticsReport.recommendedStrategy)
                                )
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        diagnosticsReport.strategies.forEach { strat ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (strat.passed == strat.total && strat.total > 0) {
                                        Icons.Rounded.CheckCircle
                                    } else {
                                        Icons.Rounded.Cancel
                                    },
                                    contentDescription = null,
                                    tint = if (strat.passed > 0) SignalCoral else DangerRed,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = s.strategyLabel(strat.strategy),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = BoneWhite,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "${strat.passed}/${strat.total} · ${strat.avgLatencyMs} ms",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = StoneGray
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = SurfaceGraphite,
        border = BorderStroke(1.dp, HairlineStroke),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = BoneWhite
            )
            Spacer(modifier = Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = BoneWhite
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = StoneGray
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
