package com.ruskcoder.wavemusic.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
internal class SkipNudge(private val scope: CoroutineScope, private val animated: () -> Boolean) {
    private val anim = Animatable(0f)
    private var target = 0f

    /** Whole presses so far plus the current one's progress; the fraction is what's drawn. */
    val phase: () -> Float = { anim.value }

    fun play(then: () -> Unit = {}) {
        if (!animated()) {
            then()
            return
        }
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
    val animated = rememberUpdatedState(LocalButtonMotion.current.skip)
    return remember { SkipNudge(scope) { animated.value } }
}

/** Whether the play/pause and skip buttons animate when pressed (Settings > Appearance). */
@androidx.compose.runtime.Immutable
internal data class ButtonMotion(
    val playPause: Boolean = true,
    val skip: Boolean = true,
    /** Skip icons as a triangle and a bar (see [SkipIcon]). */
    val classicSkip: Boolean = false,
)

internal val LocalButtonMotion = androidx.compose.runtime.staticCompositionLocalOf { ButtonMotion() }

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

// The classic glyphs (one triangle and a bar) span x 236 to 724; a press slides the whole icon
// out and a second copy in, [ClassicPitch] units behind it.
private const val ClassicLeft = 236f
private const val ClassicRight = 724f
private const val ClassicPitch = 600f

/**
 * Skip next/previous icon. With classic icons on (Appearance settings) it's a triangle and a bar,
 * and a press slides the whole icon out its side while a copy slides in from the other. While [phase] moves through a whole number, the icon slides one
 * triangle in its direction: the leading triangle runs out past the edge and a copy slides in
 * from the other side, both cut to the glyph's own bounds.
 */
@Composable
internal fun SkipIcon(forward: Boolean, phase: () -> Float, size: Dp, tint: Color, modifier: Modifier = Modifier) {
    val classic = LocalButtonMotion.current.classicSkip
    val painter = painterResource(
        when {
            classic && forward -> R.drawable.classic_skip_next
            classic -> R.drawable.classic_skip_previous
            forward -> R.drawable.immersive_skip_next
            else -> R.drawable.immersive_skip_previous
        },
    )
    val pitch = if (classic) ClassicPitch else Pitch
    val left = if (classic) ClassicLeft else GlyphLeft
    val right = if (classic) ClassicRight else GlyphRight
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
        val shift = pitch * unit * frac * dir
        clipRect(left = (left - ClipPad) * unit, right = (right + ClipPad) * unit) {
            translate(left = shift) {
                with(painter) { draw(this@Canvas.size, colorFilter = filter) }
            }
            // A second copy behind it: two triangles back (its trailing triangle is the one
            // sliding in), or for the classic icon, one whole icon back.
            translate(left = shift - (if (classic) 1 else 2) * pitch * unit * dir) {
                with(painter) { draw(this@Canvas.size, colorFilter = filter) }
            }
        }
    }
}

/**
 * The player's previous, play/pause and next icons in a row, for Appearance settings: press them
 * to see how they animate with the current settings. They don't touch playback.
 */
@Composable
internal fun TransportIconsPreview() {
    val tint = com.ruskcoder.wavemusic.ui.theme.LocalWaveColors.current.content
    var playing by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val previous = rememberSkipNudge()
    val next = rememberSkipNudge()
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().padding(vertical = 10.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly,
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        PreviewPress({ previous.play() }) { SkipIcon(forward = false, phase = previous.phase, size = 36.dp, tint = tint) }
        PreviewPress({ playing = !playing }) { PlayPauseIcon(isPlaying = playing, isEnded = false, tint = tint, size = 44.dp) }
        PreviewPress({ next.play() }) { SkipIcon(forward = true, phase = next.phase, size = 36.dp, tint = tint) }
    }
}

@Composable
private fun PreviewPress(onClick: () -> Unit, content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Box(
        Modifier
            .size(60.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) { content() }
}
