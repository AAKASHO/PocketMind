package com.akash.pocketmind.coredesignsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Warm neutrals + one deep-teal accent. Mirrors the Figma file "PocketMind — Design System &
// Screens v2" (Primitives -> Color Light / Color Dark). No dynamic colour so Android and iOS match.
private object Neutral {
    val n0 = Color(0xFFFFFFFF); val n25 = Color(0xFFFBFBF9); val n50 = Color(0xFFF4F4F1)
    val n100 = Color(0xFFEBEBE6); val n200 = Color(0xFFDCDCD5); val n300 = Color(0xFFC2C3BC)
    val n400 = Color(0xFFA3A6A0); val n500 = Color(0xFF868A84); val n600 = Color(0xFF626662)
    val n800 = Color(0xFF2C302E); val n850 = Color(0xFF212523); val n900 = Color(0xFF181B1A)
    val n950 = Color(0xFF0F1211)
}

private object Teal {
    val t50 = Color(0xFFE7F5F2); val t200 = Color(0xFF98D6CC); val t300 = Color(0xFF62BDB0)
    val t600 = Color(0xFF0F6B60); val t700 = Color(0xFF0B544C); val t800 = Color(0xFF09433D)
    val t900 = Color(0xFF072F2B)
}

private val Light = lightColorScheme(
    primary = Teal.t600, onPrimary = Neutral.n0,
    primaryContainer = Teal.t50, onPrimaryContainer = Teal.t700,
    secondary = Neutral.n600, onSecondary = Neutral.n0,
    secondaryContainer = Neutral.n100, onSecondaryContainer = Neutral.n900,
    tertiary = Color(0xFF2E9E5B), tertiaryContainer = Color(0xFFE8F6EE), onTertiaryContainer = Color(0xFF12331F),
    background = Neutral.n25, onBackground = Neutral.n900,
    surface = Neutral.n25, onSurface = Neutral.n900,
    surfaceVariant = Neutral.n50, onSurfaceVariant = Neutral.n600,
    surfaceContainerLowest = Neutral.n0, surfaceContainerLow = Neutral.n0,
    surfaceContainer = Neutral.n50, surfaceContainerHigh = Neutral.n100, surfaceContainerHighest = Neutral.n100,
    outline = Neutral.n300, outlineVariant = Neutral.n200,
    error = Color(0xFFC23B2E), onError = Neutral.n0,
    errorContainer = Color(0xFFFCEBE8), onErrorContainer = Color(0xFF3A1B17),
)

private val Dark = darkColorScheme(
    primary = Teal.t300, onPrimary = Neutral.n950,
    primaryContainer = Teal.t900, onPrimaryContainer = Teal.t200,
    secondary = Neutral.n400, onSecondary = Neutral.n950,
    secondaryContainer = Neutral.n800, onSecondaryContainer = Neutral.n50,
    tertiary = Color(0xFF4FC183), tertiaryContainer = Color(0xFF12331F), onTertiaryContainer = Color(0xFFE8F6EE),
    background = Neutral.n950, onBackground = Neutral.n50,
    surface = Neutral.n950, onSurface = Neutral.n50,
    surfaceVariant = Neutral.n850, onSurfaceVariant = Neutral.n400,
    surfaceContainerLowest = Neutral.n900, surfaceContainerLow = Neutral.n900,
    surfaceContainer = Neutral.n850, surfaceContainerHigh = Neutral.n800, surfaceContainerHighest = Neutral.n800,
    outline = Neutral.n500, outlineVariant = Neutral.n800,
    error = Color(0xFFF0968B), onError = Neutral.n950,
    errorContainer = Color(0xFF3A1B17), onErrorContainer = Color(0xFFFCEBE8),
)

/** Colour of the user's chat bubble (teal, darker in dark mode so white text stays readable). */
object PocketColors {
    @Composable fun userBubble(): Color = if (isSystemInDarkTheme()) Teal.t800 else Teal.t600
    @Composable fun onUserBubble(): Color = if (isSystemInDarkTheme()) Neutral.n50 else Neutral.n0
}

// Type scale from the Figma text styles (display/hero, title/*, body/*, label/*).
private val AppTypography = Typography(
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.1.sp),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp),
)

private val AppShapes = Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
    small = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
)

@Composable
fun PocketMindTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) Dark else Light,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
