package com.akash.pocketmind.coredesignsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import pocketmind.core_designsystem.generated.resources.Res
import pocketmind.core_designsystem.generated.resources.fraunces
import pocketmind.core_designsystem.generated.resources.jetbrains_mono
import pocketmind.core_designsystem.generated.resources.plus_jakarta_sans
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * "Editorial Ink & Clay" (light only). Values come straight from the design package
 * (pocketmind-editorial-clay-tokens.json); do not tweak them here without changing the design.
 */
object PocketMindPalette {
    val Background = Color(0xFFFAF7F2)
    val Surface = Color(0xFFFFFFFF)
    val SurfaceSubtle = Color(0xFFF2ECE3)
    val BorderHairline = Color(0xFFE6DFD3)
    val BorderStrong = Color(0xFFD2C7B7)
    val InkPrimary = Color(0xFF1E1A17)
    val InkSecondary = Color(0xFF574F47)
    val InkMuted = Color(0xFF7C7369)
    val Accent = Color(0xFF9A4A32)
    val OnAccent = Color(0xFFFFFFFF)
    val AccentSoft = Color(0xFFF6E9E4)
    val AccentText = Color(0xFF853E28)
    val Danger = Color(0xFFB42318)
}

@Immutable
data class PocketMindSpacing(
    val screenHorizontal: Dp = 16.dp,
    val cardPadding: Dp = 18.dp,
    val cardGap: Dp = 12.dp,
    val sectionGap: Dp = 24.dp,
    val hairline: Dp = 1.dp,
    val minTouchTarget: Dp = 44.dp,
    val primaryCtaHeight: Dp = 48.dp,
    val bottomNavHeight: Dp = 64.dp,
)

val LocalPocketMindSpacing = staticCompositionLocalOf { PocketMindSpacing() }

/** Radii from the tokens: card 16, control 10, sheet top 24, citation chip 6. */
object PocketShapes {
    val Card = RoundedCornerShape(16.dp)
    val Control = RoundedCornerShape(10.dp)
    val SheetTop = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    val CitationChip = RoundedCornerShape(6.dp)
}

/**
 * Font families. The design asks for Fraunces (display), Plus Jakarta Sans (body) and JetBrains Mono
 * (numbers). Until the font files are bundled as Compose resources these fall back to the platform
 * serif / sans / monospace; set the three vars once and every screen picks them up.
 */
object PocketFonts {
    var display: FontFamily = FontFamily.Serif
    var body: FontFamily = FontFamily.SansSerif
    var mono: FontFamily = FontFamily.Monospace
}

private val ColorScheme = lightColorScheme(
    primary = PocketMindPalette.Accent,
    onPrimary = PocketMindPalette.OnAccent,
    primaryContainer = PocketMindPalette.AccentSoft,
    onPrimaryContainer = PocketMindPalette.AccentText,
    secondary = PocketMindPalette.InkSecondary,
    onSecondary = PocketMindPalette.OnAccent,
    secondaryContainer = PocketMindPalette.SurfaceSubtle,
    onSecondaryContainer = PocketMindPalette.InkPrimary,
    tertiary = PocketMindPalette.AccentText,
    background = PocketMindPalette.Background,
    onBackground = PocketMindPalette.InkPrimary,
    surface = PocketMindPalette.Background,
    onSurface = PocketMindPalette.InkPrimary,
    surfaceVariant = PocketMindPalette.SurfaceSubtle,
    onSurfaceVariant = PocketMindPalette.InkSecondary,
    surfaceContainerLowest = PocketMindPalette.Surface,
    surfaceContainerLow = PocketMindPalette.Surface,
    surfaceContainer = PocketMindPalette.SurfaceSubtle,
    surfaceContainerHigh = PocketMindPalette.SurfaceSubtle,
    surfaceContainerHighest = PocketMindPalette.SurfaceSubtle,
    outline = PocketMindPalette.BorderStrong,
    outlineVariant = PocketMindPalette.BorderHairline,
    error = PocketMindPalette.Danger,
    onError = PocketMindPalette.OnAccent,
    errorContainer = Color(0xFFFBE9E7),
    onErrorContainer = PocketMindPalette.Danger,
)

/** Type scale from the tokens: editorialTitle, screenTitle, cardTitle, bodyProse, metadata, metricTabular. */
fun pocketMindTypography(): Typography {
    val display = PocketFonts.display
    val body = PocketFonts.body
    return Typography(
        displaySmall = TextStyle(fontFamily = display, fontWeight = FontWeight.Medium, fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.4).sp),
        headlineMedium = TextStyle(fontFamily = display, fontWeight = FontWeight.Medium, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.3).sp),
        headlineSmall = TextStyle(fontFamily = display, fontWeight = FontWeight.Medium, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-0.25).sp),
        titleLarge = TextStyle(fontFamily = display, fontWeight = FontWeight.Medium, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-0.25).sp),
        titleMedium = TextStyle(fontFamily = body, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
        titleSmall = TextStyle(fontFamily = body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
        bodyLarge = TextStyle(fontFamily = body, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 25.sp),
        bodyMedium = TextStyle(fontFamily = body, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
        bodySmall = TextStyle(fontFamily = body, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
        labelLarge = TextStyle(fontFamily = body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
        labelMedium = TextStyle(fontFamily = body, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
        labelSmall = TextStyle(fontFamily = body, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp),
    )
}

/** Mono tabular style for tok/s, TTFT, RAM, context size and RRF scores (tokens: metricTabular). */
val MetricTextStyle: TextStyle
    get() = TextStyle(
        fontFamily = PocketFonts.mono, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp,
        fontFeatureSettings = "tnum",
    )

private val Shapes = Shapes(
    extraSmall = PocketShapes.CitationChip,
    small = PocketShapes.Control,
    medium = PocketShapes.Card,
    large = PocketShapes.Card,
    extraLarge = RoundedCornerShape(24.dp),
)

/** Loads the bundled Fraunces / Plus Jakarta Sans / JetBrains Mono (OFL) into [PocketFonts]. */
@Composable
private fun BindBundledFonts() {
    val weights = listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)
    @Composable fun family(res: org.jetbrains.compose.resources.FontResource) = FontFamily(
        weights.map { w -> org.jetbrains.compose.resources.Font(res, weight = w, variationSettings = FontVariation.Settings(FontVariation.weight(w.weight))) },
    )
    val display = family(Res.font.fraunces)
    val body = family(Res.font.plus_jakarta_sans)
    val mono = family(Res.font.jetbrains_mono)
    PocketFonts.display = display; PocketFonts.body = body; PocketFonts.mono = mono
}

@Composable
fun PocketMindTheme(content: @Composable () -> Unit) {
    BindBundledFonts()
    CompositionLocalProvider(LocalPocketMindSpacing provides PocketMindSpacing()) {
        MaterialTheme(colorScheme = ColorScheme, typography = pocketMindTypography(), shapes = Shapes, content = content)
    }
}
