package com.ruskcoder.wavemusic.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import com.ruskcoder.wavemusic.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.floor

/**
 * Drives the skip icons' press animation. Each [play] moves the icon on by one triangle; presses
 * in quick succession add up, so the triangles keep going instead of restarting.
 *
 * The press's action starts a moment into the slide, so the song changes alongside it while the
 * icon finishes first. Starting the switch on the same frame as the press stalled the slide's
 * first frames (the switch's work runs on the main thread), so the slide gets a head start.
 */
@Stable
internal class SkipNudge(private val scope: CoroutineScope) {
    private val anim = Animatable(0f)
    private var target = 0f

    /** Whole presses so far plus the current one's progress; the fraction is what's drawn. */
    val phase: () -> Float = { anim.value }

    fun play(then: () -> Unit = {}) {
        target += 1f
        scope.launch { anim.animateTo(target, tween(SlideMs, easing = FastOutSlowInEasing)) }
        scope.launch {
            delay(HeadStartMs)
            then()
        }
    }
}

@Composable
internal fun rememberSkipNudge(): SkipNudge {
    val scope = rememberCoroutineScope()
    return remember { SkipNudge(scope) }
}

/** How long one press's slide takes. */
private const val SlideMs = 320

/** How far into the slide the press's action (the song change) starts. */
private const val HeadStartMs = 70L

// The skip glyphs in their 960-unit viewport: both sit between x 116 and 844 (after the vectors'
// centring shift), and the two triangles start 400 units apart.
private const val Viewport = 960f
private const val Pitch = 400f
private const val GlyphLeft = 116f
private const val GlyphRight = 844f
// Clipped a little outside the glyph so antialiased edges aren't shaved; nothing is drawn in
// that margin at rest (the hidden triangles are further out).
private const val ClipPad = 30f

/**
 * Skip next/previous icon. While [phase] moves through a whole number, the icon slides one
 * triangle in its direction: the leading triangle runs out past the edge and a copy slides in
 * from the other side, both cut to the glyph's own bounds.
 */
@Composable
internal fun SkipIcon(forward: Boolean, phase: () -> Float, size: Dp, tint: Color, modifier: Modifier = Modifier) {
    val painter = painterResource(if (forward) R.drawable.immersive_skip_next else R.drawable.immersive_skip_previous)
    val filter = remember(tint) { ColorFilter.tint(tint) }
    Canvas(modifier.size(size)) {
        val unit = this.size.width / Viewport
        val p = phase()
        val frac = p - floor(p)
        val dir = if (forward) 1f else -1f
        if (frac == 0f) {
            with(painter) { draw(this@Canvas.size, colorFilter = filter) }
            return@Canvas
        }
        val shift = Pitch * unit * frac * dir
        clipRect(left = (GlyphLeft - ClipPad) * unit, right = (GlyphRight + ClipPad) * unit) {
            translate(left = shift) {
                with(painter) { draw(this@Canvas.size, colorFilter = filter) }
            }
            // A second copy two triangles back: its trailing triangle is the one sliding in.
            translate(left = shift - 2 * Pitch * unit * dir) {
                with(painter) { draw(this@Canvas.size, colorFilter = filter) }
            }
        }
    }
}
