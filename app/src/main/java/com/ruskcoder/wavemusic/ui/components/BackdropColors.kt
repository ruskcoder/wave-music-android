package com.ruskcoder.wavemusic.ui.components

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The colours of a blurred-art background, top to bottom, so something drawn over it (the swipe
 * actions behind song rows) can take the colour of the background right where it sits.
 *
 * The art is drawn centre-cropped to the background's box and zoomed by [zoom] about its centre;
 * [bands] follow the same mapping, each the average of the art across the visible width.
 */
@Stable
class BackdropColors internal constructor(internal val zoom: Float) {
    internal var bands by mutableStateOf<List<Color>>(emptyList())
    internal var aspect by mutableFloatStateOf(0.5f)
    // Where the background is on screen; read only when a swipe starts, so not state.
    internal var top = 0f
    internal var height = 1f

    /** The background's colour at [rootY] (px from the window's top), or null with no art. */
    fun colorAt(rootY: Float): Color? {
        val b = bands
        if (b.isEmpty()) return null
        val f = ((rootY - top) / height).coerceIn(0f, 1f) * b.size - 0.5f
        val i = f.toInt().coerceIn(0, b.size - 1)
        val j = (i + 1).coerceAtMost(b.size - 1)
        return androidx.compose.ui.graphics.lerp(b[i], b[j], (f - i).coerceIn(0f, 1f))
    }
}

val LocalBackdropColors = staticCompositionLocalOf<BackdropColors?> { null }

private const val Bands = 16

@Composable
fun rememberBackdropColors(art: String?, zoom: Float): BackdropColors {
    val context = LocalContext.current
    val state = remember(zoom) { BackdropColors(zoom) }
    val aspect = state.aspect
    LaunchedEffect(art, aspect) {
        if (art == null) {
            state.bands = emptyList()
            return@LaunchedEffect
        }
        val bands = withContext(Dispatchers.Default) {
            runCatching {
                val request = coil.request.ImageRequest.Builder(context).data(art).allowHardware(false).size(64).build()
                val result = coil.Coil.imageLoader(context).execute(request) as? coil.request.SuccessResult
                val bitmap = (result?.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return@runCatching null
                sample(bitmap, aspect, zoom)
            }.getOrNull()
        }
        // Keeps the last colours if this art couldn't be read.
        if (bands != null) state.bands = bands
    }
    return state
}

/** Records where the background sits, for [BackdropColors.colorAt]. */
fun Modifier.backdropColors(state: BackdropColors): Modifier = onGloballyPositioned {
    val r = it.boundsInRoot()
    state.top = r.top
    state.height = r.height.coerceAtLeast(1f)
    if (r.height > 0f) {
        val a = r.width / r.height
        if (kotlin.math.abs(a - state.aspect) > 0.02f) state.aspect = a
    }
}

private fun sample(bitmap: Bitmap, aspect: Float, zoom: Float): List<Color> {
    val w = bitmap.width
    val h = bitmap.height
    // Centre crop to the box's aspect, then the zoom.
    val (cropW, cropH) = if (w.toFloat() / h > aspect) (h * aspect) to h.toFloat() else w.toFloat() to (w / aspect)
    val visW = cropW / zoom
    val visH = cropH / zoom
    val x0 = ((w - visW) / 2f).toInt().coerceIn(0, w - 1)
    val x1 = ((w + visW) / 2f).toInt().coerceIn(x0 + 1, w)
    val yTop = (h - visH) / 2f
    // Each band also takes in its neighbours, roughly as the heavy blur does.
    val reach = visH / Bands * 1.5f
    return List(Bands) { i ->
        val cy = yTop + visH * (i + 0.5f) / Bands
        val y0 = (cy - reach).toInt().coerceIn(0, h - 1)
        val y1 = (cy + reach).toInt().coerceIn(y0 + 1, h)
        var r = 0L
        var g = 0L
        var b = 0L
        var n = 0L
        for (y in y0 until y1) for (x in x0 until x1) {
            val p = bitmap.getPixel(x, y)
            r += (p shr 16) and 0xFF
            g += (p shr 8) and 0xFF
            b += p and 0xFF
            n++
        }
        if (n == 0L) Color.Gray else Color((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
    }
}

/**
 * [base] turned into a swipe-action fill that reads as that colour but stands out from the
 * dimmed background: same hue, a little more saturated, lifted (dark theme) or deepened (light).
 */
fun swipeTone(base: Color, dark: Boolean): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(
        android.graphics.Color.rgb((base.red * 255).toInt(), (base.green * 255).toInt(), (base.blue * 255).toInt()),
        hsv,
    )
    hsv[1] = (hsv[1] * 1.35f).coerceIn(0f, 0.85f)
    hsv[2] = if (dark) hsv[2].coerceIn(0.62f, 0.9f) else hsv[2].coerceIn(0.35f, 0.62f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}
