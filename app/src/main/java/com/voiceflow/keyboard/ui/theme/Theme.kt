package com.voiceflow.keyboard.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val VfBgObsidian = Color(0xFF0B0D12)
val VfSurface = Color(0xFF141821)
val VfSurfaceElevated = Color(0xFF1C2230)
val VfBorder = Color(0xFF2A3347)

val VfPrimary = Color(0xFF6C7CFF)
val VfPrimaryDim = Color(0xFF252B52)
val VfAccentCyan = Color(0xFF38BDF8)
val VfRecordingRed = Color(0xFFFF4D6A)
val VfSuccess = Color(0xFF22C55E)
val VfWarning = Color(0xFFF59E0B)

val VfTextPrimary = Color(0xFFF1F5F9)
val VfTextSecondary = Color(0xFF94A3B8)
val VfTextMuted = Color(0xFF64748B)

private val VoiceFlowDarkColorScheme = darkColorScheme(
    primary = VfPrimary,
    onPrimary = Color.White,
    primaryContainer = VfPrimaryDim,
    onPrimaryContainer = VfTextPrimary,
    secondary = VfAccentCyan,
    onSecondary = Color(0xFF061523),
    background = VfBgObsidian,
    onBackground = VfTextPrimary,
    surface = VfSurface,
    onSurface = VfTextPrimary,
    surfaceVariant = VfSurfaceElevated,
    onSurfaceVariant = VfTextSecondary,
    outline = VfBorder,
    error = VfRecordingRed,
    onError = Color.White
)

@Composable
fun VoiceFlowTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = VoiceFlowDarkColorScheme,
        content = content
    )
}
