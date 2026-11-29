package com.ruskcoder.wavemusic.ui.components

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween

/**
 * The one curve for things that open and close: the player, menu sheets and the queue. A soft
 * start and a long, gentle landing.
 */
object WaveMotion {
    val Ease = CubicBezierEasing(0.38f, 0f, 0f, 1f)
    const val DurationMs = 480

    fun <T> sheet(durationMs: Int = DurationMs): FiniteAnimationSpec<T> = tween(durationMs, easing = Ease)
}
