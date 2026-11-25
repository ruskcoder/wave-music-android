package dev.wave.music.ui.player

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import dev.wave.music.R

/*
 * The play and pause shapes of immersive_play / immersive_pause, in their 960-unit viewport.
 *
 * Each is two four-point shapes so one can turn into the other point by point: pause is its two
 * bars; play is its triangle cut into a left and a right half. The halves overlap a little, so
 * the corners rounded where they meet are covered by the other half and no seam shows.
 * The right half's tip is two points a hair apart rather than one, so its rounding stays defined.
 */
private val PlayShapes = arrayOf(
    floatArrayOf(320f, 233f, 540f, 347f, 540f, 613f, 320f, 727f),
    floatArrayOf(505f, 365f, 725f, 478f, 725f, 482f, 505f, 595f),
)
private val PauseShapes = arrayOf(
    floatArrayOf(240f, 200f, 400f, 200f, 400f, 760f, 240f, 760f),
    floatArrayOf(560f, 200f, 720f, 200f, 720f, 760f, 560f, 760f),
)

/** Corner rounding: play's soft corners, pause's fully round bar ends (half the bar width). */
private const val PlayCorner = 44f
private const val PauseCorner = 80f

/**
 * The player's play/pause button icon, morphing between the two when [isPlaying] changes.
 * When [isEnded] it shows the replay icon instead, faded in.
 */
@Composable
internal fun PlayPauseIcon(
    isPlaying: Boolean,
    isEnded: Boolean,
    tint: Color,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    Crossfade(targetState = isEnded, animationSpec = tween(200), label = "replay", modifier = modifier) { ended ->
        if (ended) {
            Icon(
                painter = painterResource(R.drawable.immersive_replay),
                contentDescription = "Replay",
                tint = tint,
                modifier = Modifier.size(size),
            )
        } else {
            PlayPauseMorph(isPlaying = isPlaying, tint = tint, modifier = Modifier.size(size))
        }
    }
}

@Composable
private fun PlayPauseMorph(isPlaying: Boolean, tint: Color, modifier: Modifier) {
    // 0 = play, 1 = pause.
    val t by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "playPause",
    )
    val path = remember { Path() }
    val paint = remember { Paint() }
    Canvas(modifier.semantics { contentDescription = if (isPlaying) "Pause" else "Play" }) {
        val scale = this.size.minDimension / 960f
        path.reset()
        for (s in 0..1) {
            val from = PlayShapes[s]
            val to = PauseShapes[s]
            for (p in 0 until 4) {
                val x = (from[p * 2] + (to[p * 2] - from[p * 2]) * t) * scale
                val y = (from[p * 2 + 1] + (to[p * 2 + 1] - from[p * 2 + 1]) * t) * scale
                if (p == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
        }
        paint.color = tint
        paint.isAntiAlias = true
        paint.pathEffect = PathEffect.cornerPathEffect((PlayCorner + (PauseCorner - PlayCorner) * t) * scale)
        drawIntoCanvas { it.drawPath(path, paint) }
    }
}
