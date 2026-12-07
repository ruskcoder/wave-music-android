package com.ruskcoder.wavemusic.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeSourceSelection
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors

/*
 * The app's frosted glass, after BlueSync's settings pages: every page opened over the tabs is a
 * pane of glass over a blurred copy of what it was opened from, and grouped content sits on
 * "panels", a thicker, darker piece of the same glass. Bars and sheets are glass too.
 *
 * Each stacked page is its own haze source with a higher z-index; a page's frost blurs only the
 * layers below it, so the page never blurs itself.
 */

/** The shell's haze state and the z-index of the layer being drawn. */
@Immutable
data class FrostLayer(
    val state: HazeState,
    val z: Float,
    /**
     * Layers a page's frost leaves out: settings pages under another settings page. Each one is
     * already the tabs blurred under a scrim, so blurring it again stacked a second tint on top.
     */
    val skip: Set<Float> = emptySet(),
)

val LocalFrostLayer = staticCompositionLocalOf<FrostLayer?> { null }

/** How hard the page under a pushed page is blurred, and how much of the page colour sits on it. */
private val PageBlur = 28.dp
private const val PageScrim = 0.62f

/**
 * Background of a pushed page: the pages beneath it, blurred, under a scrim. With [art], the page's
 * own artwork is laid in as a soft colour wash too, so album and artist pages take on their art.
 */
@Composable
fun BoxScope.FrostedPageBackground(art: String? = null) {
    val colors = LocalWaveColors.current
    val layer = LocalFrostLayer.current
    if (layer != null) {
        val style = remember(colors) {
            HazeBlurStyle {
                blurRadius(PageBlur)
                noiseFactor(0f)
                backgroundColor(colors.background)
            }
        }
        Box(
            Modifier
                .matchParentSize()
                .hazeBlur(
                    input = HazeInput.Sources(layer.state, HazeSourceSelection.All.where { it.zIndex < layer.z && it.zIndex !in layer.skip }),
                    style = style,
                    performanceMode = HazePerformanceMode.Balanced,
                ),
        )
    } else {
        Box(Modifier.matchParentSize().background(colors.background))
    }
    if (art != null) {
        // Crossfades rather than blanking when the art changes as the page loads.
        // A tiny decode stretched over the page is already soft, so the blur can be much lighter
        // (a big blur over a full-size picture was costing frames as the page slid in).
        val context = androidx.compose.ui.platform.LocalContext.current
        val washRequest = remember(art) {
            coil.request.ImageRequest.Builder(context).data(art).size(64).transformations(TrimLetterbox).crossfade(true).build()
        }
        CrossfadeImage(
            key = art,
            model = washRequest,
            modifier = Modifier.matchParentSize(),
            imageModifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = 1.3f
                    scaleY = 1.3f
                    alpha = 0.55f
                }
                .blur(40.dp),
        )
    }
    Box(
        Modifier
            .matchParentSize()
            .background(colors.background.copy(alpha = if (art != null) 0.5f else PageScrim)),
    )
}

/** Glass panel tint: darker than the page it sits on in dark mode, lighter in light mode. */
@Composable
fun panelTint(): Color = if (LocalWaveColors.current.isDark) Color.Black.copy(alpha = 0.38f) else Color.White.copy(alpha = 0.62f)

/** A control resting on glass: a pale film rather than a solid fill. */
@Composable
fun controlTint(): Color = if (LocalWaveColors.current.isDark) Color.White.copy(alpha = 0.13f) else Color.Black.copy(alpha = 0.06f)

val PanelShape = RoundedCornerShape(26.dp)

/** A rounded, inset group of rows on a frosted page (BlueSync's settings card). */
@Composable
fun GlassPanel(modifier: Modifier = Modifier, shape: androidx.compose.ui.graphics.Shape = PanelShape, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(shape)
            .background(panelTint()),
        content = content,
    )
}

/**
 * The colour a page takes on from its artwork (the wash behind it), for accents drawn on the
 * page such as the swipe actions behind song rows. Null on pages without art.
 */
val LocalPageTint = staticCompositionLocalOf<Color?> { null }

/** Fills the parent with a frosted background, then the page content. */
@Composable
fun FrostedPage(art: String? = null, content: @Composable BoxScope.() -> Unit) {
    val tint = rememberArtTint(art)
    // The art wash's colours down the page; without art the page shows what's under it, so the
    // shell's backdrop colours carry through.
    val backdrop = rememberBackdropColors(art, zoom = 1.3f)
    val shown = if (art != null) backdrop else LocalBackdropColors.current
    Box(Modifier.fillMaxSize().then(if (art != null) Modifier.backdropColors(backdrop) else Modifier)) {
        FrostedPageBackground(art)
        androidx.compose.runtime.CompositionLocalProvider(LocalPageTint provides tint, LocalBackdropColors provides shown) {
            content()
        }
    }
}

/**
 * The art's most colourful swatch, picked for the theme: a lighter one on dark pages and a
 * deeper one on light pages, so it stands out from the wash it sits on.
 */
@Composable
fun rememberArtTint(art: String?): Color? {
    val context = androidx.compose.ui.platform.LocalContext.current
    val dark = LocalWaveColors.current.isDark
    // Keeps the last colour until the new art's is ready, so it doesn't drop out on a change.
    var tint by androidx.compose.runtime.remember(dark) { androidx.compose.runtime.mutableStateOf<Color?>(null) }
    androidx.compose.runtime.LaunchedEffect(art, dark) {
        if (art == null) return@LaunchedEffect
        tint = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            runCatching {
                val request = coil.request.ImageRequest.Builder(context).data(art).allowHardware(false).size(128).build()
                val result = coil.Coil.imageLoader(context).execute(request) as? coil.request.SuccessResult
                val bitmap = (result?.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return@runCatching null
                val palette = androidx.palette.graphics.Palette.from(bitmap).generate()
                val swatch = if (dark) {
                    palette.lightVibrantSwatch ?: palette.vibrantSwatch ?: palette.lightMutedSwatch ?: palette.dominantSwatch
                } else {
                    palette.darkVibrantSwatch ?: palette.vibrantSwatch ?: palette.darkMutedSwatch ?: palette.dominantSwatch
                }
                swatch?.rgb?.let { Color(it) }
            }.getOrNull()
        }
    }
    return tint
}
