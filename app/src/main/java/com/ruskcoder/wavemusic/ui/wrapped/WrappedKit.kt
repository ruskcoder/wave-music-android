package com.ruskcoder.wavemusic.ui.wrapped

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.ruskcoder.wavemusic.R
import com.ruskcoder.wavemusic.WaveApp
import com.ruskcoder.wavemusic.data.Song
import com.ruskcoder.wavemusic.data.innertube.Thumbs
import com.ruskcoder.wavemusic.data.wrapped.ListeningAge
import com.ruskcoder.wavemusic.data.wrapped.WrappedStats
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

internal val Ink = Color(0xFF1D1D1D)
internal val Violet = Color(0xFFA09CF6)
internal val Salmon = Color(0xFFFF9A8D)
internal val Lime = Color(0xFFCFF56A)
internal val Ice = Color(0xFFAFF8F6)

private val faces = HashMap<Int, FontFamily>()

/** Archivo at a weight (100 to 900) and width (62 to 125), as the font itself draws them. */
@OptIn(ExperimentalTextApi::class)
private fun archivo(width: Int): FontFamily = faces.getOrPut(width) {
    FontFamily(
        listOf(300, 400, 500, 600, 700, 800, 900).map { w ->
            Font(R.font.archivo, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w), FontVariation.width(width.toFloat())))
        },
    )
}

/** Figtree, for sentences: Archivo is made for headlines and looks stiff at reading size. */
@OptIn(ExperimentalTextApi::class)
private val reading = FontFamily(
    listOf(300, 400, 500, 600, 700).map { w -> Font(R.font.figtree, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w))) },
)

/**
 * Archivo, drawn wide for headlines (1.2) or narrow for the trading cards (0.52). Past the widths
 * the font has, the rest is made up by stretching.
 */
internal fun face(size: TextUnit, weight: Int, wide: Float = 1f, line: TextUnit = size * 1.2f): TextStyle {
    if (weight <= 700 && wide in 0.8f..1.0f) {
        return TextStyle(fontFamily = reading, fontWeight = FontWeight(weight), fontSize = size, lineHeight = line, letterSpacing = size * -0.012f)
    }
    val want = wide * 104f
    val width = want.coerceIn(62f, 125f)
    val tracking = if (weight >= 900 && size.value >= 50f) -0.045f else if (wide > 1.1f) -0.015f else -0.01f
    return TextStyle(
        fontFamily = archivo(width.roundToInt()),
        fontWeight = FontWeight(weight),
        fontSize = size,
        lineHeight = line,
        letterSpacing = size * tracking,
        textGeometricTransform = TextGeometricTransform(scaleX = want / width),
    )
}

/** What the network adds once Wrapped opens; pages do without whatever didn't arrive. */
class WrappedExtras(
    val age: ListeningAge? = null,
    val artistArt: Map<String, String> = emptyMap(),
)

/** What a page is given: its clock, its background, and the way to the rest of the app. */
@Stable
class PageScope(
    val wave: WaveApp,
    val stats: WrappedStats,
    val extras: WrappedExtras,
    val audio: WrappedAudio,
    val look: Look,
    /** Seconds since this page came up, or 0 before it has. */
    val clock: State<Float>,
    /** Set by pages that wait for the listener: false holds back Next, true lets it show. */
    val gate: MutableState<Boolean?>,
    val toast: (String) -> Unit,
) {
    /** 0 to 1 over [over] seconds from [at], easing out. */
    fun ease(at: Float, over: Float = 0.7f): Float = Out.transform(((clock.value - at) / over).coerceIn(0f, 1f))

    fun artistArt(name: String, fallback: List<Song>): String? = extras.artistArt[name] ?: fallback.firstNotNullOfOrNull { it.thumbnailUrl }
}

internal val Out = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
internal val InOut = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)
internal fun lerp(a: Float, b: Float, p: Float) = a + (b - a) * p

/** Fades in while rising into place, from [at] on the page's clock; leaves the same way at [until]. */
internal fun Modifier.rise(scope: PageScope, at: Float, until: Float = Float.MAX_VALUE, by: Dp = 26.dp): Modifier = graphicsLayer {
    val p = scope.ease(at)
    val gone = if (until == Float.MAX_VALUE) 0f else ((scope.clock.value - until) / 0.35f).coerceIn(0f, 1f)
    alpha = p * (1 - gone)
    translationY = ((1 - p) - gone * 0.6f) * by.toPx()
}

/** Comes out of a blur, as the buttons do. */
internal fun Modifier.unblur(p: () -> Float): Modifier = graphicsLayer {
    val v = p()
    alpha = v
    val r = (1 - v) * 14.dp.toPx()
    renderEffect = if (Build.VERSION.SDK_INT >= 31 && r > 0.5f) BlurEffect(r, r, TileMode.Decal) else null
}

/** "Heard **9** times": the starred part heavier. */
internal fun rich(text: String, weight: Int = 700): AnnotatedString = buildAnnotatedString {
    text.split("**").forEachIndexed { i, part ->
        if (i % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight(weight))) { append(part) } else append(part)
    }
}

@Composable
internal fun Words(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    size: TextUnit = 17.5.sp,
    weight: Int = 400,
    wide: Float = 0.94f,
    lines: Int = Int.MAX_VALUE,
    bold: Int = 700,
    align: TextAlign = TextAlign.Center,
) = Text(rich(text, bold), modifier, color = color, style = face(size, weight, wide), textAlign = align, maxLines = lines, overflow = TextOverflow.Ellipsis)

@Composable
internal fun Head(text: String, color: Color, modifier: Modifier = Modifier, size: TextUnit = 25.sp, weight: Int = 900, lines: Int = Int.MAX_VALUE, align: TextAlign = TextAlign.Center) =
    Words(text, color, modifier, size, weight, 1.2f, lines, 900, align)

@Composable
internal fun Art(url: String?, modifier: Modifier = Modifier, px: Int = 544) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val request = remember(url, px) {
        // Before Android 10 a page can only be turned into a picture from ordinary bitmaps.
        coil.request.ImageRequest.Builder(context).data(url?.let { Thumbs.square(it, px) }).allowHardware(Build.VERSION.SDK_INT >= 29).build()
    }
    AsyncImage(request, null, modifier.background(Color(0xFF2A2A2A)), contentScale = ContentScale.Crop)
}

@Composable
internal fun Pill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, fill: Color = Color.White, ink: Color = Color.Black, busy: Boolean = false) {
    Box(
        modifier.clip(RoundedCornerShape(50)).background(fill).tap(onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (busy) {
            androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), color = ink, strokeWidth = 2.5.dp)
        } else {
            Text(text, color = ink, style = face(17.5.sp, 600, 0.94f), textAlign = TextAlign.Center, maxLines = 2)
        }
    }
}

@Composable
internal fun Modifier.tap(onClick: () -> Unit): Modifier = clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClick)

/**
 * The feathers background as a still picture, for the cards that carry it into a share. The same
 * sums as `feathers` in wrapped_scenes.glsl, worked out small: it's blurry, so it scales up clean.
 */
internal fun heatPicture(turn: Float, lime: Boolean, w: Int = 120, h: Int = 120): ImageBitmap {
    val ember = listOf(0f to 0x1D1D1D, 0.15f to 0x522421, 0.28f to 0xE04D33, 0.40f to 0x17D654, 0.55f to 0x388AF2, 0.80f to 0xABF5FF, 1f to 0x9EADFF)
    val green = listOf(0f to 0x1D1D1D, 0.24f to 0x407524, 0.42f to 0xFA5C45, 0.58f to 0x9987FF, 0.80f to 0xBFF0FF, 1f to 0x30C4CC)
    val stops = if (lime) green else ember
    fun color(v: Float): Int {
        val i = stops.indexOfLast { it.first <= v }.coerceIn(0, stops.size - 2)
        val (a, ca) = stops[i]
        val (b, cb) = stops[i + 1]
        val p = ((v - a) / (b - a)).coerceIn(0f, 1f)
        fun ch(s: Int) = lerp((ca shr s and 255).toFloat(), (cb shr s and 255).toFloat(), p).toInt()
        return (255 shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
    fun smooth(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }
    val px = IntArray(w * h)
    for (y in 0 until h) for (x in 0 until w) {
        val qx = x / w.toFloat() - 0.5f + 0.5f * sin(turn)
        val qy = y / w.toFloat() + 0.55f
        val a = atan2(qx, qy) + turn
        val r = hypot(qx, qy)
        val c = 0.5f + 0.5f * cos(a * 17f + r * 3.4f)
        val edge = 1.28f + 0.16f * sin(a * 5f + 1f)
        px[y * w + x] = color((c.pow(0.7f) * smooth(edge, edge - 0.45f, r) + 0.08f * smooth(edge + 0.3f, edge, r)).coerceIn(0f, 1f))
    }
    return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
}

@Composable
internal fun Centered(modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { content() }
