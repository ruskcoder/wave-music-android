package com.ruskcoder.wavemusic.ui.player

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.ruskcoder.wavemusic.R

/*
 * Play ⇄ pause as one shape changing into the other, like YouTube's button. The play triangle is
 * drawn as two overlapping pieces (a rounded left part and the rounded tip) that together look
 * exactly like the play icon; each pause bar turns into one of them. All four outlines are the
 * app's own icons (immersive_play / immersive_pause) in a 24 × 24 box, rounded corners included.
 */

/** The left pause bar. */
private const val PauseLeft =
    "M6,7Q6,6.175 6.5875,5.5875Q7.175,5 8,5Q8.825,5 9.4125,5.5875Q10,6.175 10,7L10,17Q10,17.825 9.4125,18.4125Q8.825,19 8,19Q7.175,19 6.5875,18.4125Q6,17.825 6,17Z"

/** The right pause bar. */
private const val PauseRight =
    "M14,7Q14,6.175 14.5875,5.5875Q15.175,5 16,5Q16.825,5 17.4125,5.5875Q18,6.175 18,7L18,17Q18,17.825 17.4125,18.4125Q16.825,19 16,19Q15.175,19 14.5875,18.4125Q14,17.825 14,17Z"

/** The play icon's left part: its rounded left corners, cut off where the tip takes over. */
private const val PlayLeft =
    "M8,17.18V6.82C8,6.54 8.1,6.30333 8.3,6.11C8.5,5.91667 8.73333,5.82 9,5.82C9.08667,5.82 9.17333,5.83333 9.26,5.86" +
        "C9.34667,5.88667 9.43667,5.92333 9.53,5.97L12.0967,7.60134L13,8.17547C13.4504,8.46175 13.7232,8.95842 13.7232,9.49213" +
        "V14.5091C13.7232,15.0421 13.4503,15.5379 13,15.823L12.0967,16.395L9.53,18.02C9.44333,18.0733 9.35333,18.1133 9.26,18.14" +
        "C9.17333,18.1667 9.08667,18.18 9,18.18C8.73333,18.18 8.5,18.0833 8.3,17.89C8.1,17.6967 8,17.46 8,17.18Z"

/** The play icon's rounded tip, overlapping the left part. */
private const val PlayRight =
    "M17.68,11.15C17.8333,11.25 17.9467,11.3767 18.02,11.53C18.0933,11.6833 18.13,11.8433 18.13,12.01C18.13,12.1767 18.0933,12.3333 18.02,12.48" +
        "C17.9467,12.6267 17.8333,12.7533 17.68,12.86L13.7232,15.3651L13,15.823C12.6082,16.0711 12.0967,15.7896 12.0967,15.3258" +
        "V8.67167C12.0967,8.20788 12.6086,7.92669 13,8.17547L13.7232,8.63516L17.68,11.15Z"

/** Points per outline; enough that the rounded corners stay smooth at the player's sizes. */
private const val Points = 180

/** Outlines sampled into matching point lists: index i of play goes to index i of pause. */
private class MorphShapes {
    val left: Pair<FloatArray, FloatArray>
    val right: Pair<FloatArray, FloatArray>

    init {
        val pl = sample(PlayLeft)
        val pr = sample(PlayRight)
        left = pl to align(pl, sample(PauseLeft))
        right = pr to align(pr, sample(PauseRight))
    }
}

private val Shapes by lazy { MorphShapes() }

/** Evenly spaced points around [d]'s outline, always clockwise. */
private fun sample(d: String): FloatArray {
    val path = PathParser().parsePathString(d).toPath().asAndroidPath()
    val measure = android.graphics.PathMeasure(path, true)
    val length = measure.length
    val pos = FloatArray(2)
    val out = FloatArray(Points * 2)
    for (i in 0 until Points) {
        measure.getPosTan(length * i / Points, pos, null)
        out[2 * i] = pos[0]
        out[2 * i + 1] = pos[1]
    }
    var area = 0f
    for (i in 0 until Points) {
        val j = (i + 1) % Points
        area += out[2 * i] * out[2 * j + 1] - out[2 * j] * out[2 * i + 1]
    }
    if (area < 0f) {
        val rev = FloatArray(Points * 2)
        for (i in 0 until Points) {
            rev[2 * i] = out[2 * (Points - 1 - i)]
            rev[2 * i + 1] = out[2 * (Points - 1 - i) + 1]
        }
        return rev
    }
    return out
}

/** [to] rotated to start where it best lines up with [from], so the morph doesn't twist. */
private fun align(from: FloatArray, to: FloatArray): FloatArray {
    var best = 0
    var bestCost = Float.MAX_VALUE
    for (shift in 0 until Points) {
        var cost = 0f
        for (i in 0 until Points) {
            val j = (i + shift) % Points
            val dx = from[2 * i] - to[2 * j]
            val dy = from[2 * i + 1] - to[2 * j + 1]
            cost += dx * dx + dy * dy
        }
        if (cost < bestCost) {
            bestCost = cost
            best = shift
        }
    }
    return FloatArray(Points * 2) { k ->
        val i = k / 2
        to[2 * ((i + best) % Points) + k % 2]
    }
}

private val MorphEase = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)

/**
 * The player's play/pause button icon: morphs between play and pause. When [isEnded] it shows
 * the replay icon instead.
 */
@Composable
internal fun PlayPauseIcon(
    isPlaying: Boolean,
    isEnded: Boolean,
    tint: Color,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    if (isEnded) {
        Icon(
            painter = painterResource(R.drawable.immersive_replay),
            contentDescription = "Replay",
            tint = tint,
            modifier = modifier.size(size),
        )
        return
    }
    // 0 is play, 1 is pause.
    val morph = LocalButtonMotion.current.playPause
    val t by animateFloatAsState(
        if (isPlaying) 1f else 0f,
        if (morph) tween(260, easing = MorphEase) else androidx.compose.animation.core.snap(),
        label = "playPause",
    )
    val shapes = Shapes
    val path = remember { Path() }
    Canvas(
        modifier
            .size(size)
            .semantics { contentDescription = if (isPlaying) "Pause" else "Play" },
    ) {
        val scale = this.size.width / 24f
        path.reset()
        fun piece(pair: Pair<FloatArray, FloatArray>) {
            val (a, b) = pair
            for (i in 0 until Points) {
                val x = (a[2 * i] + (b[2 * i] - a[2 * i]) * t) * scale
                val y = (a[2 * i + 1] + (b[2 * i + 1] - a[2 * i + 1]) * t) * scale
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
        }
        piece(shapes.left)
        piece(shapes.right)
        drawPath(path, tint)
    }
}
