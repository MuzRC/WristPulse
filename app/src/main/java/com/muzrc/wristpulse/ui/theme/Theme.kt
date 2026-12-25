package com.muzrc.wristpulse.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.muzrc.wristpulse.model.AppThemeMode

val EmeraldPrimary = Color(0xFF10B981)
val CyanSecondary = Color(0xFF22D3EE)
val DarkBg = Color(0xFF090E14)
val DarkSurface = Color(0xFF121A24)
val DarkSurfaceVariant = Color(0xFF1B2634)
val DarkTerminalBg = Color(0xFF070B10)
val ErrorRed = Color(0xFFEF4444)
val WarningAmber = Color(0xFFF59E0B)

private val WristPulseDarkScheme = darkColorScheme(
    primary = EmeraldPrimary,
    onPrimary = Color(0xFF032016),
    primaryContainer = Color(0xFF0D362B),
    onPrimaryContainer = Color(0xFF6EE7B7),
    secondary = CyanSecondary,
    onSecondary = Color(0xFF042228),
    secondaryContainer = Color(0xFF10332C),
    onSecondaryContainer = Color(0xFF6EE7B7),
    background = DarkBg,
    onBackground = Color(0xFFE6EDF3),
    surface = DarkSurface,
    onSurface = Color(0xFFE6EDF3),
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF2B3A4C),
    outlineVariant = Color(0xFF1E2B3A),
    error = ErrorRed
)

private val WristPulseLightScheme = lightColorScheme(
    primary = Color(0xFF059669),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD1FAE5),
    onPrimaryContainer = Color(0xFF065F46),
    secondary = Color(0xFF0891B2),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD1FAE5),
    onSecondaryContainer = Color(0xFF065F46),
    background = Color(0xFFF1F5F9),
    onBackground = Color(0xFF0F172A),
    surface = Color.White,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE2E8F0),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFCBD5E1),
    outlineVariant = Color(0xFFE2E8F0),
    error = Color(0xFFDC2626)
)

@Composable
fun WristPulseTheme(
    themeMode: AppThemeMode,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    MaterialTheme(
        colorScheme = if (useDark) WristPulseDarkScheme else WristPulseLightScheme,
        content = content
    )
}
