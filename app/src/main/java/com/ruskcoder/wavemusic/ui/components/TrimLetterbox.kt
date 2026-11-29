package com.ruskcoder.wavemusic.ui.components

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import coil.request.ImageRequest
import coil.size.Size
import coil.transform.Transformation
import kotlin.math.abs
import kotlin.math.max

/**
 * Crops black bars off the top and bottom of a thumbnail. Many uploads bake letterboxing into
 * the video, so YouTube's thumbnail has black strips that would otherwise show in the player.
 *
 * Only trims when both bars are present and roughly the same height, which is what letterboxing
 * looks like. That keeps covers that are simply dark at the top or bottom intact.
 */
object TrimLetterbox : Transformation {
    override val cacheKey: String = "trimLetterbox-v1"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val w = input.width
        val h = input.height
        if (w < 8 || h < 8) return input

        val step = max(1, w / 64)
        fun isBar(y: Int): Boolean {
            var dark = 0
            var total = 0
            var x = 0
            while (x < w) {
                val c = input.getPixel(x, y)
                if (max(Color.red(c), max(Color.green(c), Color.blue(c))) < 28) dark++
                total++
                x += step
            }
            return dark >= total * 0.97f
        }

        val limit = (h * 0.3f).toInt()
        var top = 0
        while (top < limit && isBar(top)) top++
        var bottom = 0
        while (bottom < limit && isBar(h - 1 - bottom)) bottom++

        val minBar = h * 0.02f
        val balanced = abs(top - bottom) <= h * 0.04f
        if (top < minBar || bottom < minBar || !balanced) return input

        // One extra row each side clears JPEG fringing at the edge of the bar.
        val y = (top + 1).coerceAtMost(h - 1)
        val height = (h - y - bottom - 1).coerceAtLeast(1)
        return Bitmap.createBitmap(input, 0, y, w, height)
    }
}

/** Image request for player artwork, with letterbox bars removed. */
@Composable
fun rememberArtRequest(url: String?): ImageRequest? {
    val context = LocalContext.current
    return remember(url) {
        url?.let {
            ImageRequest.Builder(context)
                .data(it)
                .transformations(TrimLetterbox)
                .crossfade(true)
                .build()
        }
    }
}
