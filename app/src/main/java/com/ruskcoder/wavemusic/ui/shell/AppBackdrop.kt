package com.ruskcoder.wavemusic.ui.shell

import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import coil.memory.MemoryCache
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.ruskcoder.wavemusic.R
import com.ruskcoder.wavemusic.data.BackgroundStyle
import com.ruskcoder.wavemusic.ui.components.TrimLetterbox
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors
import kotlin.math.cos
import kotlin.math.sin

/** What the backdrop is showing; a change crossfades between them. */
private sealed interface Backdrop {
    data object Plain : Backdrop
    data object Smoke : Backdrop
    /** The smoke picture in the accent's hue. */
    data object AccentSmoke : Backdrop
    /** One state for every song, so a song change fades picture to picture inside [ArtLayer]. */
    data object Art : Backdrop
    data object Colors : Backdrop
}

/**
 * The app background behind the tabs and every page: the playing song's art blurred, or a slow
 * drift of its colours, per [style]. With nothing playing the art styles fall back to a blurred
 * smoke picture. Everything sits under a scrim of the theme's background so text stays readable.
 */
@Composable
fun BoxScope.AppBackdrop(
    style: BackgroundStyle,
    artUrl: String?,
    seed: Int?,
    dark: Int?,
    light: Int?,
    /** The scrim's strength, 0–100: 50 is each style's usual cover. */
    tint: Int = 50,
    /** The picture's blur, 0–100: 50 is the usual. */
    blur: Int = 50,
) {
    // 50% is the usual 36dp; Modifier.blur only works on Android 12 and up.
    val blurRadius = 72.dp * (blur / 100f)
    val colors = LocalWaveColors.current
    val target = when {
        style == BackgroundStyle.Solid -> Backdrop.Plain
        style == BackgroundStyle.Accent -> Backdrop.AccentSmoke
        artUrl == null -> Backdrop.Smoke
        style == BackgroundStyle.Artwork -> Backdrop.Art
        else -> Backdrop.Colors
    }
    Box(Modifier.matchParentSize().background(colors.background)) {
        Crossfade(targetState = target, animationSpec = tween(700), label = "backdrop") { b ->
            Box(Modifier.fillMaxSize()) {
                when (b) {
                    Backdrop.Plain -> Unit
                    Backdrop.Smoke -> SmokeLayer(blur = blurRadius)
                    Backdrop.AccentSmoke -> SmokeLayer(colors.accent, blurRadius)
                    Backdrop.Art -> ArtLayer(artUrl, blurRadius)
                    Backdrop.Colors -> ColorsLayer(seed, dark, light)
                }
                val scrim = when (b) {
                    Backdrop.Plain -> null
                    Backdrop.Smoke -> 0.5f
                    Backdrop.AccentSmoke -> 0.4f
                    Backdrop.Art -> 0.66f
                    Backdrop.Colors -> 0.5f
                }
                // The tint setting scales each style's usual cover (at 50%) up or down.
                if (scrim != null) Scrim((scrim * tint / 50f).coerceIn(0f, 0.95f))
            }
        }
    }
}

/** The theme background over the picture: lighter at the top, heavier toward the bars at the bottom. */
@Composable
private fun BoxScope.Scrim(top: Float) {
    val colors = LocalWaveColors.current
    val base = colors.background
    // Light theme needs much more cover over a dark picture to stay readable.
    val t = if (colors.isDark) top else (top + 0.35f).coerceAtMost(0.9f)
    Box(
        Modifier
            .matchParentSize()
            .background(
                Brush.verticalGradient(
                    0f to base.copy(alpha = t),
                    0.6f to base.copy(alpha = (t + 0.08f).coerceAtMost(0.95f)),
                    1f to base.copy(alpha = (t + 0.22f).coerceAtMost(0.95f)),
                ),
            ),
    )
}

/**
 * The grey smoke picture. With [hue], it takes that colour's hue and saturation while keeping its
 * own light and shade, and follows the colour as it changes.
 */
@Composable
private fun SmokeLayer(hue: Color? = null, blur: androidx.compose.ui.unit.Dp = 0.dp) {
    // Pre-blurred and small; scaling it up softens it further.
    Image(
        painter = painterResource(R.drawable.bg_smoke),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        colorFilter = hue?.let { androidx.compose.ui.graphics.ColorFilter.tint(it, androidx.compose.ui.graphics.BlendMode.Color) },
        // The picture is pre-blurred; this softens it further, from half the setting.
        modifier = Modifier
            .fillMaxSize()
            .then(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blur > 36.dp) Modifier.blur(blur - 36.dp) else Modifier),
    )
}

@Composable
private fun ArtLayer(url: String?, blur: androidx.compose.ui.unit.Dp = 36.dp) {
    val context = LocalContext.current
    // Keeps showing the last song's art: it's the new request's placeholder (straight from the
    // memory cache), and the new picture crossfades over it instead of from an empty screen.
    var lastKey by remember { mutableStateOf<MemoryCache.Key?>(null) }
    var lastUrl by remember { mutableStateOf(url) }
    if (url != null) lastUrl = url
    val shownUrl = lastUrl ?: return
    // A tiny decode stretched to full screen is already a soft blur on every Android version;
    // Modifier.blur (API 31+) smooths out the remaining blockiness.
    val request = remember(context, shownUrl) {
        ImageRequest.Builder(context)
            .data(shownUrl)
            .size(48)
            .transformations(TrimLetterbox)
            .placeholderMemoryCacheKey(lastKey)
            .crossfade(500)
            .build()
    }
    AsyncImage(
        model = request,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        onSuccess = { lastKey = it.result.memoryCacheKey },
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = 1.25f
                scaleY = 1.25f
                alpha = 0.8f
            }
            .then(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blur > 0.dp) Modifier.blur(blur) else Modifier),
    )
}

/** Three soft blobs in the art's colours, drifting slowly around the screen. */
@Composable
internal fun ColorsLayer(seed: Int?, dark: Int?, light: Int?, stages: Int = 3, points: List<Int> = emptyList()) {
    // Four or more stages: the artwork's own colours, each where it was taken from on the art.
    if (stages >= 4 && points.size >= stages) {
        SampledColorsLayer(points.take(stages))
        return
    }
    val fallback = Color(0xFF3A3A44)
    val c1 by animateColorAsState(seed?.let(::Color) ?: fallback, tween(900), label = "c1")
    val c2 by animateColorAsState((dark ?: seed)?.let(::Color) ?: fallback, tween(900), label = "c2")
    val c3 by animateColorAsState((light ?: seed)?.let(::Color) ?: fallback, tween(900), label = "c3")
    val phase by rememberInfiniteTransition(label = "drift").animateFloat(
        initialValue = 0f,
        targetValue = (2 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(24_000, easing = LinearEasing), RepeatMode.Restart),
        label = "phase",
    )
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val r = maxOf(w, h) * 0.75f
        fun blob(color: Color, cx: Float, cy: Float, alpha: Float) {
            val center = Offset(cx * w, cy * h)
            drawCircle(
                brush = Brush.radialGradient(
                    0f to color.copy(alpha = alpha),
                    1f to color.copy(alpha = 0f),
                    center = center,
                    radius = r,
                ),
                radius = r,
                center = center,
            )
        }
        blob(c2, 0.8f + 0.15f * cos(phase), 0.75f + 0.1f * sin(phase), 0.9f)
        blob(c1, 0.2f + 0.15f * sin(phase), 0.15f + 0.1f * cos(phase), 0.85f)
        if (stages >= 3) blob(c3, 0.5f + 0.25f * cos(phase + 2f), 0.45f + 0.15f * sin(phase * 2f), 0.45f)
        // More stages: patches of the colours mixed, drifting on their own paths.
        if (stages >= 4) blob(androidx.compose.ui.graphics.lerp(c1, c3, 0.5f), 0.85f + 0.1f * sin(phase + 1f), 0.2f + 0.12f * cos(phase + 1f), 0.6f)
        if (stages >= 5) blob(androidx.compose.ui.graphics.lerp(c2, c3, 0.5f), 0.15f + 0.1f * cos(phase + 3f), 0.8f + 0.1f * sin(phase + 3f), 0.6f)
        if (stages >= 6) blob(androidx.compose.ui.graphics.lerp(c1, c2, 0.5f), 0.5f + 0.2f * sin(phase + 4f), 0.95f + 0.05f * cos(phase + 4f), 0.55f)
    }
}

/**
 * A gradient of [points] (colours sampled at [com.ruskcoder.wavemusic.ui.ArtSamplePoints]): each
 * a soft patch at the place on the screen matching where it was on the art, over their average,
 * drifting slowly.
 */
@Composable
private fun SampledColorsLayer(points: List<Int>) {
    val targets = points.map(::Color)
    val animated = targets.mapIndexed { i, c -> animateColorAsState(c, tween(900), label = "p$i").value }
    val phase by rememberInfiniteTransition(label = "drift").animateFloat(
        initialValue = 0f,
        targetValue = (2 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(24_000, easing = LinearEasing), RepeatMode.Restart),
        label = "phase",
    )
    val average = remember(animated) {
        Color(
            red = animated.map { it.red }.average().toFloat(),
            green = animated.map { it.green }.average().toFloat(),
            blue = animated.map { it.blue }.average().toFloat(),
        )
    }
    Canvas(Modifier.fillMaxSize()) {
        drawRect(average)
        val w = size.width
        val h = size.height
        // Fewer, bigger patches for few stages; more stages, smaller and more exact.
        val r = maxOf(w, h) * (1.05f / kotlin.math.sqrt(animated.size.toFloat()))
        animated.forEachIndexed { i, color ->
            val (fx, fy) = com.ruskcoder.wavemusic.ui.ArtSamplePoints[i]
            val a = phase + i * 1.3f
            val center = Offset((fx + 0.05f * cos(a)) * w, (fy + 0.04f * sin(a)) * h)
            drawCircle(
                brush = Brush.radialGradient(
                    0f to color,
                    0.45f to color.copy(alpha = 0.75f),
                    1f to color.copy(alpha = 0f),
                    center = center,
                    radius = r,
                ),
                radius = r,
                center = center,
            )
        }
    }
}
