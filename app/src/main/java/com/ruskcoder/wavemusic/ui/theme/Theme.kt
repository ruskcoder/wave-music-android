package com.ruskcoder.wavemusic.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.core.graphics.ColorUtils
import com.ruskcoder.wavemusic.R

/** Wave's one typeface, everywhere. Lexend ships as a single variable font, one entry per weight. */
@OptIn(ExperimentalTextApi::class)
val Lexend = FontFamily(
    listOf(300, 400, 500, 600, 700, 800).map { w ->
        Font(
            R.font.lexend,
            FontWeight(w),
            variationSettings = FontVariation.Settings(FontVariation.weight(w)),
        )
    },
)

/** Material's type scale with every style set in Lexend, so plain Text picks it up too. */
private val WaveTypography = Typography().let { t ->
    fun TextStyle.lexend() = copy(fontFamily = Lexend)
    t.copy(
        displayLarge = t.displayLarge.lexend(), displayMedium = t.displayMedium.lexend(), displaySmall = t.displaySmall.lexend(),
        headlineLarge = t.headlineLarge.lexend(), headlineMedium = t.headlineMedium.lexend(), headlineSmall = t.headlineSmall.lexend(),
        titleLarge = t.titleLarge.lexend(), titleMedium = t.titleMedium.lexend(), titleSmall = t.titleSmall.lexend(),
        bodyLarge = t.bodyLarge.lexend(), bodyMedium = t.bodyMedium.lexend(), bodySmall = t.bodySmall.lexend(),
        labelLarge = t.labelLarge.lexend(), labelMedium = t.labelMedium.lexend(), labelSmall = t.labelSmall.lexend(),
    )
}

/** Colors Material's scheme has no slot for, plus the accent in one place. */
@Immutable
data class WaveColors(
    val isDark: Boolean,
    val background: Color,
    /** Tint laid over the blurred backdrop of the top bar and tab bar. */
    val glass: Color,
    /** Used instead of [glass] where blur isn't available (Android 11 and below). */
    val glassFallback: Color,
    /** Background of inset list items. */
    val inset: Color,
    val content: Color,
    val contentDim: Color,
    /** Strong accent: Play button, active tab, current song. White/black when theming is off. */
    val accent: Color,
    val onAccent: Color,
    /** Soft accent for secondary buttons and chips. */
    val accentContainer: Color,
    val onAccentContainer: Color,
)

private val DarkBase = WaveColors(
    isDark = true,
    background = Color.Black,
    glass = Color.Black.copy(alpha = 0.45f),
    glassFallback = Color.Black.copy(alpha = 0.92f),
    inset = Color(0xFF141416),
    content = Color.White,
    contentDim = Color.White.copy(alpha = 0.55f),
    accent = Color.White,
    onAccent = Color.Black,
    accentContainer = Color(0xFF1F1F22),
    onAccentContainer = Color.White,
)

private val LightBase = WaveColors(
    isDark = false,
    background = Color.White,
    glass = Color.White.copy(alpha = 0.55f),
    glassFallback = Color.White.copy(alpha = 0.94f),
    inset = Color(0xFFF2F2F4),
    content = Color(0xFF0A0A0A),
    contentDim = Color(0xFF0A0A0A).copy(alpha = 0.5f),
    accent = Color(0xFF0A0A0A),
    onAccent = Color.White,
    accentContainer = Color(0xFFE6E6EA),
    onAccentContainer = Color(0xFF0A0A0A),
)

val LocalWaveColors = staticCompositionLocalOf { DarkBase }

/** A colour with the seed's hue, a capped saturation and the given lightness. */
private fun tone(hsl: FloatArray, saturationScale: Float, lightness: Float): Color {
    val s = (hsl[1] * saturationScale).coerceIn(0f, 0.85f)
    return Color(ColorUtils.HSLToColor(floatArrayOf(hsl[0], s, lightness)))
}

/**
 * Builds the palette from an optional seed. The seed only sets the hue and how colourful things
 * are; lightness is fixed per role, so any seed (a dark album cover, a pale wallpaper) gives a
 * readable result. [surfaceTint] (0–1) controls how much of the hue bleeds into the backgrounds.
 */
fun waveColors(dark: Boolean, seed: Color?, surfaceTint: Float): WaveColors {
    val base = if (dark) DarkBase else LightBase
    if (seed == null) return base

    val hsl = FloatArray(3).also { ColorUtils.colorToHSL(seed.toArgb(), it) }
    // Near-grey seeds would give muddy accents; give them a little colour to work with.
    if (hsl[1] < 0.25f) hsl[1] = 0.25f
    val t = surfaceTint.coerceIn(0f, 1f)

    return if (dark) {
        val background = lerp(Color.Black, tone(hsl, 0.7f, 0.30f), 0.14f * t)
        base.copy(
            background = background,
            glass = background.copy(alpha = 0.45f),
            glassFallback = background.copy(alpha = 0.92f),
            inset = lerp(base.inset, tone(hsl, 0.7f, 0.30f), 0.30f * t),
            accent = tone(hsl, 1f, 0.74f),
            onAccent = tone(hsl, 0.8f, 0.12f),
            accentContainer = tone(hsl, 0.55f, 0.20f),
            onAccentContainer = tone(hsl, 0.9f, 0.86f),
        )
    } else {
        val background = lerp(Color.White, tone(hsl, 0.8f, 0.88f), 0.45f * t)
        base.copy(
            background = background,
            glass = background.copy(alpha = 0.55f),
            glassFallback = background.copy(alpha = 0.94f),
            inset = lerp(base.inset, tone(hsl, 0.8f, 0.85f), 0.6f * t),
            accent = tone(hsl, 1f, 0.40f),
            onAccent = Color.White,
            accentContainer = tone(hsl, 0.7f, 0.88f),
            onAccentContainer = tone(hsl, 0.9f, 0.20f),
        )
    }
}

/**
 * Where the accent is heading, before the fade: null with no accent colour (None, or no song's
 * colour yet). Colours built from the accent decide from this, not from the mid-fade accent, which
 * can pass through grey between two hues.
 */
val LocalAccentTarget = androidx.compose.runtime.staticCompositionLocalOf<Color?> { null }

@Composable
private fun animate(target: Color): Color =
    animateColorAsState(target, animationSpec = tween(450), label = "theme").value

@Composable
fun WaveTheme(
    dark: Boolean,
    seed: Color? = null,
    surfaceTint: Float = 0.5f,
    content: @Composable () -> Unit,
) {
    val target = waveColors(dark, seed, surfaceTint)
    // Animated so album-art accents fade between songs instead of jumping.
    val background = animate(target.background)
    val inset = animate(target.inset)
    val accent = animate(target.accent)
    val onAccent = animate(target.onAccent)
    val accentContainer = animate(target.accentContainer)
    val onAccentContainer = animate(target.onAccentContainer)
    val colors = target.copy(
        background = background,
        glass = background.copy(alpha = target.glass.alpha),
        glassFallback = background.copy(alpha = target.glassFallback.alpha),
        inset = inset,
        accent = accent,
        onAccent = onAccent,
        accentContainer = accentContainer,
        onAccentContainer = onAccentContainer,
    )

    val scheme = if (dark) {
        darkColorScheme(
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = accentContainer,
            onPrimaryContainer = onAccentContainer,
            secondary = Color(0xFFD4D4D8),
            secondaryContainer = accentContainer,
            onSecondaryContainer = onAccentContainer,
            background = background,
            onBackground = Color.White,
            surface = background,
            onSurface = Color.White,
            surfaceVariant = Color(0xFF1C1C1F),
            onSurfaceVariant = Color(0xFF9A9AA0),
            surfaceContainer = inset,
            surfaceContainerHigh = Color(0xFF1C1C1F),
            surfaceContainerHighest = Color(0xFF26262A),
            outline = Color(0xFF3A3A3F),
            error = Color(0xFFFF6B6B),
        )
    } else {
        lightColorScheme(
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = accentContainer,
            onPrimaryContainer = onAccentContainer,
            secondary = Color(0xFF3F3F46),
            secondaryContainer = accentContainer,
            onSecondaryContainer = onAccentContainer,
            background = background,
            onBackground = Color(0xFF0A0A0A),
            surface = background,
            onSurface = Color(0xFF0A0A0A),
            surfaceVariant = Color(0xFFEDEDF0),
            onSurfaceVariant = Color(0xFF6B6B70),
            surfaceContainer = inset,
            surfaceContainerHigh = Color(0xFFEAEAED),
            surfaceContainerHighest = Color(0xFFE2E2E6),
            outline = Color(0xFFC8C8CD),
            error = Color(0xFFD32F2F),
        )
    }

    CompositionLocalProvider(LocalWaveColors provides colors, LocalAccentTarget provides seed?.let { target.accent }) {
        MaterialTheme(colorScheme = scheme, typography = WaveTypography, content = content)
    }
}
