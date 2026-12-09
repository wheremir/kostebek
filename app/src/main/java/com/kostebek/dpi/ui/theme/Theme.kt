package com.kostebek.dpi.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val CarbonBg = Color(0xFF0C0C0E)
val SurfaceGraphite = Color(0xFF151519)
val SurfaceElevated = Color(0xFF1E1E24)
val HairlineStroke = Color(0xFF282830)
val BoneWhite = Color(0xFFF3F1EC)
val StoneGray = Color(0xFF8C8C96)
val SignalCoral = Color(0xFFFF4F2B)
val SignalCoralDark = Color(0xFF2B1511)
val SaffronAmber = Color(0xFFF2A93B)
val DangerRed = Color(0xFFE5484D)

private val KostebekDarkColors = darkColorScheme(
    primary = SignalCoral,
    onPrimary = BoneWhite,
    primaryContainer = SignalCoralDark,
    onPrimaryContainer = Color(0xFFFFB2A2),
    secondary = SaffronAmber,
    onSecondary = Color(0xFF1F1605),
    background = CarbonBg,
    onBackground = BoneWhite,
    surface = SurfaceGraphite,
    onSurface = BoneWhite,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = StoneGray,
    outline = HairlineStroke,
    error = DangerRed,
    onError = BoneWhite
)

@Composable
fun KostebekTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = KostebekDarkColors,
        content = content
    )
}
