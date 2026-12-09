package com.kostebek.dpi.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kostebek.dpi.R
import com.kostebek.dpi.model.AppSettings
import com.kostebek.dpi.model.NetworkType
import com.kostebek.dpi.service.VpnState
import com.kostebek.dpi.ui.i18n.LocalStrings
import com.kostebek.dpi.ui.theme.BoneWhite
import com.kostebek.dpi.ui.theme.CarbonBg
import com.kostebek.dpi.ui.theme.DangerRed
import com.kostebek.dpi.ui.theme.HairlineStroke
import com.kostebek.dpi.ui.theme.SaffronAmber
import com.kostebek.dpi.ui.theme.SignalCoral
import com.kostebek.dpi.ui.theme.StoneGray
import com.kostebek.dpi.ui.theme.SurfaceElevated
import com.kostebek.dpi.ui.theme.SurfaceGraphite
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    vpnState: VpnState,
    statusDetail: String,
    startedAtMs: Long,
    networkType: NetworkType,
    settings: AppSettings,
    lastError: String?,
    onToggleVpn: () -> Unit,
    onRecalibrate: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val s = LocalStrings.current
    val isBusy = vpnState == VpnState.TUNING || vpnState == VpnState.CONNECTING
    val isConnected = vpnState == VpnState.CONNECTED
    val isSwitchOn = isConnected || isBusy

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(vpnState, startedAtMs) {
        while (vpnState == VpnState.CONNECTED && startedAtMs > 0L) {
            nowMs = System.currentTimeMillis()
            delay(1000)
        }
    }

    val uptime = if (isConnected && startedAtMs > 0L) {
        formatDuration((nowMs - startedAtMs).coerceAtLeast(0L) / 1000L)
    } else {
        "00:00:00"
    }

    val calibrated = settings.isCalibratedFor(networkType)
    val latencyMs = settings.latencyFor(networkType)
    val netLabel = s.networkLabel(networkType)

    val trackColor by animateColorAsState(
        targetValue = when (vpnState) {
            VpnState.CONNECTED -> SignalCoral
            VpnState.TUNING, VpnState.CONNECTING -> Color(0xFF281F12)
            VpnState.DISCONNECTED, VpnState.ERROR -> SurfaceGraphite
        },
        animationSpec = tween(260),
        label = "trackColor"
    )
    val trackBorder by animateColorAsState(
        targetValue = when (vpnState) {
            VpnState.CONNECTED -> SignalCoral
            VpnState.TUNING, VpnState.CONNECTING -> SaffronAmber.copy(alpha = 0.7f)
            VpnState.DISCONNECTED, VpnState.ERROR -> HairlineStroke
        },
        animationSpec = tween(260),
        label = "trackBorder"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (isSwitchOn) 137.dp else 9.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "thumbOffset"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CarbonBg)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height * 0.48f)
            val arcColor = if (isConnected) {
                SignalCoral.copy(alpha = 0.14f)
            } else {
                Color(0xFF1A1A22)
            }
            listOf(135.dp.toPx(), 195.dp.toPx(), 260.dp.toPx()).forEach { radius ->
                drawCircle(
                    color = arcColor,
                    radius = radius,
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_kostebek_mark),
                        contentDescription = null,
                        modifier = Modifier.size(26.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = s.brandTitle,
                        color = BoneWhite,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 2.5.sp
                    )
                }

                Surface(
                    onClick = onOpenSettings,
                    shape = RoundedCornerShape(12.dp),
                    color = SurfaceGraphite,
                    border = BorderStroke(1.dp, HairlineStroke),
                    modifier = Modifier.size(42.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = s.settingsLabel,
                            tint = BoneWhite,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = SurfaceGraphite,
                border = BorderStroke(1.dp, HairlineStroke)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(
                                when (vpnState) {
                                    VpnState.CONNECTED -> SignalCoral
                                    VpnState.TUNING, VpnState.CONNECTING -> SaffronAmber
                                    VpnState.ERROR -> DangerRed
                                    VpnState.DISCONNECTED -> StoneGray
                                }
                            )
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = when (vpnState) {
                            VpnState.CONNECTED -> s.badgeConnected
                            VpnState.TUNING -> s.badgeTuning
                            VpnState.CONNECTING -> s.badgeConnecting
                            VpnState.ERROR -> s.badgeError
                            VpnState.DISCONNECTED -> s.badgeDisconnected
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.4.sp,
                        color = BoneWhite
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = when (vpnState) {
                    VpnState.CONNECTED -> s.heroConnected
                    VpnState.TUNING -> s.heroTuning
                    VpnState.CONNECTING -> s.heroConnecting
                    VpnState.DISCONNECTED, VpnState.ERROR -> s.heroDisconnected
                },
                color = BoneWhite,
                fontSize = 30.sp,
                lineHeight = 36.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5).sp,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(34.dp))

            Box(
                modifier = Modifier
                    .width(232.dp)
                    .height(104.dp)
                    .clip(RoundedCornerShape(52.dp))
                    .background(trackColor)
                    .border(1.5.dp, trackBorder, RoundedCornerShape(52.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onToggleVpn
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = s.switchOn,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.2.sp,
                        color = if (isSwitchOn) BoneWhite else Color.Transparent
                    )
                    Text(
                        text = s.switchOff,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.2.sp,
                        color = if (!isSwitchOn) StoneGray else Color.Transparent
                    )
                }

                Box(
                    modifier = Modifier
                        .offset(x = thumbOffset, y = 9.dp)
                        .size(86.dp)
                        .clip(CircleShape)
                        .background(BoneWhite),
                    contentAlignment = Alignment.Center
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(26.dp),
                            strokeWidth = 2.5.dp,
                            color = SignalCoral
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .height(22.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(if (isConnected) SignalCoral else SurfaceElevated)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            val readout = when {
                isConnected && latencyMs > 0L -> "$uptime  ·  $netLabel  ·  ${latencyMs} ms"
                isConnected -> "$uptime  ·  $netLabel"
                isBusy && statusDetail.isNotBlank() -> statusDetail
                else -> s.idleReadout
            }

            Text(
                text = readout,
                fontFamily = if (isConnected) FontFamily.Monospace else FontFamily.Default,
                fontSize = 13.sp,
                color = StoneGray,
                textAlign = TextAlign.Center
            )

            if (!lastError.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = DangerRed.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, DangerRed.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = lastError,
                        color = DangerRed,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = SurfaceGraphite,
                border = BorderStroke(1.dp, HairlineStroke),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = SurfaceElevated,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = when (networkType) {
                                    NetworkType.WIFI -> Icons.Rounded.Wifi
                                    NetworkType.MOBILE -> Icons.Rounded.SignalCellularAlt
                                    else -> Icons.Rounded.Public
                                },
                                contentDescription = null,
                                tint = if (isConnected) SignalCoral else BoneWhite,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = netLabel,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = BoneWhite
                        )
                        val sub = when {
                            networkType == NetworkType.UNKNOWN -> s.netWaiting
                            calibrated && latencyMs > 0L -> s.netCalibratedWithMs(latencyMs)
                            calibrated -> s.netCalibrated
                            else -> s.netAutoTuneHint
                        }
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.bodySmall,
                            color = StoneGray
                        )
                    }

                    OutlinedButton(
                        onClick = onRecalibrate,
                        enabled = !isBusy && networkType != NetworkType.UNKNOWN,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, HairlineStroke),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = BoneWhite,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = s.refreshRoute,
                            color = BoneWhite,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

private fun formatDuration(totalSecs: Long): String {
    val h = totalSecs / 3600
    val m = (totalSecs % 3600) / 60
    val s = totalSecs % 60
    return "%02d:%02d:%02d".format(h, m, s)
}
