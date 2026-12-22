package com.hnesslink.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import com.hnesslink.FontSizeSetting

/** RoadSync-style dark palette: charcoal background, dark tiles, bright text, mint accent. */
object HnessColors {
    val Red = Color(0xFFE8483F)
    val RedDark = Color(0xFF9E000C)
    val Background = Color(0xFF1E1F1E)
    val BackgroundDeep = Color(0xFF181918)
    val Surface = Color(0xFF2C2D2C)
    val SurfaceVariant = Color(0xFF3A3B3A)
    val SelectedSurface = Color(0xFF355246)
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFD4D8D6)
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
    outline = Color(0xFF6A6C6A),
    outlineVariant = Color(0xFF444544),
    error = HnessColors.Red,
    onError = Color.White,
    errorContainer = Color(0xFF5C1414),
    onErrorContainer = Color(0xFFFFDAD6),
    surfaceContainer = HnessColors.Surface,
    surfaceContainerHigh = HnessColors.SurfaceVariant,
    surfaceContainerHighest = Color(0xFF4A4C4A),
)

private fun typography(): Typography {
    fun style(size: Int, weight: FontWeight = FontWeight.Normal, lineHeight: Int = size + 6) = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = size.sp,
        lineHeight = lineHeight.sp,
        fontWeight = weight,
        letterSpacing = 0.sp,
    )
    return Typography(
        displayLarge = style(52, FontWeight.Bold, 58),
        displayMedium = style(44, FontWeight.Bold, 50),
        displaySmall = style(36, FontWeight.Bold, 42),
        headlineLarge = style(32, FontWeight.Bold, 38),
        headlineMedium = style(28, FontWeight.Bold, 34),
        headlineSmall = style(24, FontWeight.SemiBold, 30),
        titleLarge = style(22, FontWeight.SemiBold, 28),
        titleMedium = style(19, FontWeight.SemiBold, 25),
        titleSmall = style(17, FontWeight.SemiBold, 22),
        bodyLarge = style(18, FontWeight.Normal, 24),
        bodyMedium = style(16, FontWeight.Normal, 22),
        bodySmall = style(14, FontWeight.Normal, 19),
        labelLarge = style(16, FontWeight.SemiBold, 21),
        labelMedium = style(14, FontWeight.Medium, 18),
        labelSmall = style(12, FontWeight.Medium, 16),
    )
}

/**
 * App theme. The font size setting scales every text on every screen by
 * changing the density font scale, so hardcoded sp sizes scale too.
 */
@Composable
fun HnessLinkTheme(
    fontSize: FontSizeSetting = FontSizeSetting.NORMAL,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(
            density = density.density,
            fontScale = density.fontScale * fontSize.scale,
        ),
    ) {
        MaterialTheme(
            colorScheme = RoadSyncColors,
            typography = typography(),
            content = content,
        )
    }
}
