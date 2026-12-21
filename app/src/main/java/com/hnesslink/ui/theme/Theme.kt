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

/** RoadSync-style dark palette: charcoal background, dark tiles, mint accent. */
object HnessColors {
    val Red = Color(0xFFE8483F)
    val RedDark = Color(0xFF9E000C)
    val Background = Color(0xFF1E1F1E)
    val BackgroundDeep = Color(0xFF181918)
    val Surface = Color(0xFF2C2D2C)
    val SurfaceVariant = Color(0xFF3A3B3A)
    val TextPrimary = Color(0xFFF2F2F2)
    val TextSecondary = Color(0xFFB0B0B0)
    val Mint = Color(0xFF2BE08F)
    val Connected = Mint
    val Disconnected = Color(0xFFE8483F)
    val Warning = Color(0xFFFFC93C)
    val Yellow = Color(0xFFFFC93C)
    val Purple = Color(0xFFB392F0)
    val Blue = Color(0xFF4D8DFF)
    val Orange = Color(0xFFFF7A33)
    val Green = Color(0xFF3DDC84)
}

private val RoadSyncColors = darkColorScheme(
    primary = HnessColors.Mint,
    onPrimary = Color(0xFF04140C),
    primaryContainer = Color(0xFF14392A),
    onPrimaryContainer = Color(0xFFD6FFE9),
    secondary = HnessColors.TextSecondary,
    onSecondary = Color(0xFF1A1A1A),
    secondaryContainer = HnessColors.SurfaceVariant,
    onSecondaryContainer = HnessColors.TextPrimary,
    tertiary = HnessColors.Orange,
    onTertiary = Color(0xFF2A1200),
    tertiaryContainer = Color(0xFF4D2A12),
    onTertiaryContainer = Color(0xFFFFDCC7),
    background = HnessColors.Background,
    onBackground = HnessColors.TextPrimary,
    surface = HnessColors.Surface,
    onSurface = HnessColors.TextPrimary,
    surfaceVariant = HnessColors.SurfaceVariant,
    onSurfaceVariant = HnessColors.TextSecondary,
    outline = Color(0xFF555655),
    outlineVariant = Color(0xFF3A3B3A),
    error = HnessColors.Red,
    onError = Color.White,
    errorContainer = Color(0xFF5C1414),
    onErrorContainer = Color(0xFFFFDAD6),
    surfaceContainer = HnessColors.Surface,
    surfaceContainerHigh = HnessColors.SurfaceVariant,
    surfaceContainerHighest = Color(0xFF444544),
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
        displayLarge = style(48, FontWeight.Bold, 54),
        displayMedium = style(40, FontWeight.Bold, 46),
        displaySmall = style(34, FontWeight.Bold, 40),
        headlineLarge = style(30, FontWeight.Bold, 36),
        headlineMedium = style(26, FontWeight.Bold, 32),
        headlineSmall = style(22, FontWeight.SemiBold, 28),
        titleLarge = style(20, FontWeight.SemiBold, 26),
        titleMedium = style(17, FontWeight.SemiBold, 23),
        titleSmall = style(15, FontWeight.SemiBold, 20),
        bodyLarge = style(16, FontWeight.Normal, 22),
        bodyMedium = style(14, FontWeight.Normal, 20),
        bodySmall = style(12, FontWeight.Normal, 17),
        labelLarge = style(15, FontWeight.SemiBold, 20),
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
        colorScheme = RoadSyncColors,
        typography = typography(fontSize.scale),
        content = content,
    )
}
