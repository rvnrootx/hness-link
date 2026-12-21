package com.hnesslink.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.hnesslink.FontSizeSetting

/** Honda-inspired dark palette: near-black background, red accent, light cards. */
object HnessColors {
    val Red = Color(0xFFE60012)
    val RedDark = Color(0xFF9E000C)
    val Background = Color(0xFF121212)
    val Surface = Color(0xFF1E1E1E)
    val SurfaceVariant = Color(0xFF2A2A2A)
    val TextPrimary = Color(0xFFF5F5F5)
    val TextSecondary = Color(0xFF9E9E9E)
    val Connected = Color(0xFF4CAF50)
    val Disconnected = Color(0xFFE53935)
    val Warning = Color(0xFFFFC107)
}

private val HnessLinkColors = darkColorScheme(
    primary = HnessColors.Red,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF4A0006),
    onPrimaryContainer = Color(0xFFFFDAD6),
    secondary = Color(0xFFB0B0B0),
    onSecondary = Color(0xFF1A1A1A),
    secondaryContainer = Color(0xFF333333),
    onSecondaryContainer = Color(0xFFE6E6E6),
    tertiary = HnessColors.Warning,
    onTertiary = Color(0xFF2E2200),
    tertiaryContainer = Color(0xFF4D3A00),
    onTertiaryContainer = Color(0xFFFFE2A8),
    background = HnessColors.Background,
    onBackground = HnessColors.TextPrimary,
    surface = HnessColors.Surface,
    onSurface = HnessColors.TextPrimary,
    surfaceVariant = HnessColors.SurfaceVariant,
    onSurfaceVariant = HnessColors.TextSecondary,
    outline = Color(0xFF4A4A4A),
    outlineVariant = Color(0xFF333333),
    error = Color(0xFFFF5252),
    onError = Color(0xFF3A0000),
    errorContainer = Color(0xFF5C1414),
    onErrorContainer = Color(0xFFFFDAD6),
    surfaceContainer = HnessColors.Surface,
    surfaceContainerHigh = HnessColors.SurfaceVariant,
    surfaceContainerHighest = Color(0xFF333333),
)

private fun typography(scale: Float): Typography {
    fun style(size: Int, weight: FontWeight = FontWeight.Normal, lineHeight: Int = size + 5) = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = (size * scale).sp,
        lineHeight = (lineHeight * scale).sp,
        fontWeight = weight,
        letterSpacing = 0.sp,
    )
    return Typography(
        displayLarge = style(48, FontWeight.Medium, 54),
        displayMedium = style(40, FontWeight.Medium, 46),
        displaySmall = style(34, FontWeight.Medium, 40),
        headlineLarge = style(30, FontWeight.Medium, 36),
        headlineMedium = style(26, FontWeight.Medium, 32),
        headlineSmall = style(22, FontWeight.Medium, 28),
        titleLarge = style(20, FontWeight.Medium, 26),
        titleMedium = style(17, FontWeight.Medium, 23),
        titleSmall = style(15, FontWeight.Medium, 20),
        bodyLarge = style(16, FontWeight.Normal, 22),
        bodyMedium = style(14, FontWeight.Normal, 20),
        bodySmall = style(12, FontWeight.Normal, 17),
        labelLarge = style(15, FontWeight.Medium, 20),
        labelMedium = style(12, FontWeight.Medium, 16),
        labelSmall = style(11, FontWeight.Medium, 15),
    )
}

@Composable
fun HnessLinkTheme(
    fontSize: FontSizeSetting = FontSizeSetting.NORMAL,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = HnessLinkColors,
        typography = typography(fontSize.scale),
        content = content,
    )
}
