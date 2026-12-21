package com.hnesslink.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val HnessLinkColors = darkColorScheme(
    primary = Color(0xFFFF5A62),
    onPrimary = Color(0xFF3B0005),
    primaryContainer = Color(0xFF5A1217),
    onPrimaryContainer = Color(0xFFFFDADB),
    secondary = Color(0xFF8FD3B0),
    onSecondary = Color(0xFF073522),
    secondaryContainer = Color(0xFF1D4A35),
    onSecondaryContainer = Color(0xFFC5F2D8),
    tertiary = Color(0xFFFFC857),
    onTertiary = Color(0xFF3F2E00),
    tertiaryContainer = Color(0xFF5B4200),
    onTertiaryContainer = Color(0xFFFFE2A8),
    background = Color(0xFF0B0F13),
    onBackground = Color(0xFFE7EBEF),
    surface = Color(0xFF131A22),
    onSurface = Color(0xFFE7EBEF),
    surfaceVariant = Color(0xFF1C2530),
    onSurfaceVariant = Color(0xFFADB9C6),
    outline = Color(0xFF3D4A58),
    outlineVariant = Color(0xFF283441),
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF3A0000),
    errorContainer = Color(0xFF5C1414),
    onErrorContainer = Color(0xFFFFDAD6),
)

@Composable
fun HnessLinkTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = HnessLinkColors,
        content = content,
    )
}
