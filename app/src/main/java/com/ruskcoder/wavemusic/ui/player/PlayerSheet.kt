package com.ruskcoder.wavemusic.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlin.math.roundToInt
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Height of the collapsed mini player pill. */
val MiniPlayerHeight = 64.dp

/** Side margin of the pill when collapsed. It shrinks to 0 as the player expands. */
val MiniPlayerMargin = 8.dp

/**
 * Player sheet state, ported from InnerTune's `BottomSheetState`.
 *
 * [value] is the sheet's visible height measured from the bottom of the screen: [collapsedBound]
 * when only the mini player shows, [expandedBound] when the full player fills the screen.
 * Dragging snaps the value along with the finger; letting go springs to whichever end the
 * fling or the position points at.
 */
@Stable
class PlayerSheetState internal constructor(
    private val scope: CoroutineScope,
    private val density: Density,
    private val animatable: Animatable<Dp, AnimationVector1D>,
    private val onAnchorChanged: (expanded: Boolean) -> Unit,
    val collapsedBound: Dp,
    val expandedBound: Dp,
) {
    val value: Dp get() = animatable.value

    val isCollapsed by derivedStateOf { animatable.value == collapsedBound }
    val isExpanded by derivedStateOf { animatable.value == expandedBound }

    /** 0 collapsed, 1 expanded. */
    val progress by derivedStateOf {
        if (expandedBound <= collapsedBound) 0f
        else ((animatable.value - collapsedBound) / (expandedBound - collapsedBound)).coerceIn(0f, 1f)
    }

    fun dispatchRawDelta(deltaPx: Float) {
        scope.launch { animatable.snapTo(animatable.value - with(density) { deltaPx.toDp() }) }
    }

    /** [velocityPx] is the release speed, px/s, positive upward; the spring picks it up so the
     *  sheet keeps the finger's momentum instead of restarting from rest. */
    fun expand(spec: AnimationSpec<Dp> = SheetEaseSpec, velocityPx: Float = 0f) {
        onAnchorChanged(true)
        val v = with(density) { velocityPx.toDp() }
        scope.launch { animatable.animateTo(expandedBound, spec, initialVelocity = v) }
    }

    fun collapse(spec: AnimationSpec<Dp> = SheetEaseSpec, velocityPx: Float = 0f) {
        onAnchorChanged(false)
        val v = with(density) { velocityPx.toDp() }
        scope.launch { animatable.animateTo(collapsedBound, spec, initialVelocity = v) }
    }

    fun expandSoft() = expand(SheetEaseSpec)
    fun collapseSoft() = collapse(SheetEaseSpec)

    /**
     * InnerTune's thresholds: a fling faster than 250 px/s decides on its own; otherwise the
     * sheet goes to the nearer end. (InnerTune compares against half the travel distance
     * rather than the midpoint; this uses the midpoint so both directions feel the same.)
     */
    fun performFling(velocity: Float) {
        when {
            velocity > 250 -> expand(velocityPx = velocity)
            velocity < -250 -> collapse(velocityPx = velocity)
            animatable.value > (collapsedBound + expandedBound) / 2 -> expand(velocityPx = velocity)
            else -> collapse(velocityPx = velocity)
        }
    }
}

/** After a drag: critically damped (no bounce) and gentle, so it glides into place. */
private val SheetSpring = spring<Dp>(dampingRatio = 1f, stiffness = 240f, visibilityThreshold = 0.5.dp)
private val SheetSpringPx = spring<Float>(dampingRatio = 1f, stiffness = 240f, visibilityThreshold = 0.5f)

/** Taps (open the pill, back, collapse button): a timed ease, so it's the same every time. */
private val SheetEaseSpec = com.ruskcoder.wavemusic.ui.components.WaveMotion.sheet<Dp>()

@Composable
fun rememberPlayerSheetState(collapsedBound: Dp, expandedBound: Dp): PlayerSheetState {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var expandedAnchor by rememberSaveable { mutableStateOf(false) }
    val animatable = remember { Animatable(collapsedBound, Dp.VectorConverter) }

    // Bounds change when the tab bar hides (playlist page) or the window resizes. Like
    // InnerTune, rebuild the state and animate to the same anchor at the new bounds.
    return remember(collapsedBound, expandedBound, scope) {
        // Widen the bounds to include where the sheet is now: clamping to a higher collapsed
        // bound (back from a playlist, tab bar returning) would snap the pill up at once.
        // Animate with the tab bar instead, then tighten the bounds.
        val lower = minOf(collapsedBound.coerceAtMost(expandedBound), animatable.value)
        animatable.updateBounds(lower, maxOf(expandedBound, animatable.value))
        scope.launch {
            animatable.animateTo(
                if (expandedAnchor) expandedBound else collapsedBound,
                if (expandedAnchor) spring(stiffness = Spring.StiffnessMediumLow) else tween(280),
            )
            animatable.updateBounds(collapsedBound.coerceAtMost(expandedBound), expandedBound)
        }
        PlayerSheetState(
            scope = scope,
            density = density,
            animatable = animatable,
            onAnchorChanged = { expandedAnchor = it },
            collapsedBound = collapsedBound,
            expandedBound = expandedBound,
        )
    }
}

/**
 * The sheet itself. Collapsed, it's a floating pill; dragged up, the pill grows into the full
 * screen while the mini player fades out (gone by 25% progress) and the full player fades in
 * (from 25% to 50%), the same curve as InnerTune.
 *
 * [background] spans the whole sheet and fades in with progress, so it crossfades with the
 * mini player's own background.
 */
@Composable
fun PlayerSheet(
    state: PlayerSheetState,
    modifier: Modifier = Modifier,
    onDismiss: () -> Unit = {},
    /** 0..1 as the collapsed pill is pulled down to dismiss (the song fades out with it). */
    onDismissProgress: (Float) -> Unit = {},
    /** Corner radius of the collapsed pill (a full pill by default). */
    collapsedRadius: Dp = MiniPlayerHeight / 2,
    background: @Composable BoxScope.() -> Unit,
    collapsedContent: @Composable BoxScope.() -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val dismiss by androidx.compose.runtime.rememberUpdatedState(onDismiss)
    // How far the collapsed pill has been pulled down to dismiss it, in px.
    val dismissOffset = remember { Animatable(0f) }
    val dismissThreshold = with(density) { 40.dp.toPx() }
    val dismissTravel = with(density) { (MiniPlayerHeight * 2).toPx() }
    val dismissProgress by androidx.compose.runtime.rememberUpdatedState(onDismissProgress)
    androidx.compose.runtime.LaunchedEffect(dismissOffset) {
        androidx.compose.runtime.snapshotFlow { (dismissOffset.value / dismissTravel).coerceIn(0f, 1f) }
            .collect { dismissProgress(it) }
    }
    Box(
        modifier
            .fillMaxSize()
            .offset {
                val y = (state.expandedBound - state.value).roundToPx().coerceAtLeast(0)
                IntOffset(0, y + dismissOffset.value.roundToInt())
            }
            .pointerInput(state) {
                val tracker = VelocityTracker()
                // Decided on the first movement: pulling a collapsed pill down dismisses it,
                // anything else drags the sheet.
                var dismissing: Boolean? = null
                var armed = false
                detectVerticalDragGestures(
                    onDragStart = {
                        dismissing = null
                        armed = false
                    },
                    onVerticalDrag = { change, dragAmount ->
                        tracker.addPointerInputChange(change)
                        if (dismissing == null) dismissing = state.isCollapsed && dragAmount > 0
                        if (dismissing == true) {
                            val next = (dismissOffset.value + dragAmount).coerceAtLeast(0f)
                            scope.launch { dismissOffset.snapTo(next) }
                            val past = next > dismissThreshold
                            if (past != armed) {
                                armed = past
                                if (past) haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                            }
                        } else {
                            state.dispatchRawDelta(dragAmount)
                        }
                    },
                    onDragCancel = {
                        tracker.resetTracking()
                        if (dismissing == true) scope.launch { dismissOffset.animateTo(0f, SheetSpringPx) } else state.collapse()
                    },
                    onDragEnd = {
                        val velocity = -tracker.calculateVelocity().y
                        tracker.resetTracking()
                        if (dismissing == true) {
                            if (dismissOffset.value > dismissThreshold || velocity < -1200f) {
                                // Carries on down from the finger's speed (never slower than a
                                // gentle push) until the pill is fully below the screen edge.
                                val offscreen = state.value.toPx() + 8.dp.toPx()
                                val minSpeed = 900.dp.toPx()
                                scope.launch {
                                    var gone = false
                                    dismissOffset.animateTo(
                                        offscreen * 1.25f,
                                        spring(dampingRatio = 1f, stiffness = 140f),
                                        initialVelocity = maxOf(-velocity, minSpeed),
                                    ) {
                                        if (!gone && value >= offscreen) {
                                            gone = true
                                            dismiss()
                                        }
                                    }
                                    if (!gone) dismiss()
                                }
                            } else {
                                scope.launch { dismissOffset.animateTo(0f, SheetSpringPx, initialVelocity = -velocity) }
                            }
                        } else {
                            state.performFling(velocity)
                        }
                    },
                )
            }
            .graphicsLayer {
                // Reading progress here keeps the morph in the draw phase: no relayout per frame.
                // A new shape each frame, so the layer sees the outline changed.
                shape = SheetShape(state.progress, collapsedRadius)
                clip = true
            },
    ) {
        if (!state.isCollapsed) {
            BackHandler(onBack = state::collapseSoft)
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = (state.progress * 4).coerceAtMost(1f) },
                content = background,
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = ((state.progress - 0.25f) * 4).coerceIn(0f, 1f) },
                content = content,
            )
        }
        if (!state.isExpanded) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(MiniPlayerHeight)
                    .padding(horizontal = MiniPlayerMargin)
                    .graphicsLayer { alpha = 1f - (state.progress * 4).coerceAtMost(1f) }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = state::expandSoft,
                    ),
                content = collapsedContent,
            )
        }
    }
}

/** Rounded rect that grows from the mini player pill to the full screen as progress goes 0 → 1. */
private class SheetShape(private val progress: Float, private val collapsedRadius: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val p = progress
        val side = with(density) { lerp(MiniPlayerMargin, 0.dp, p).toPx() }
        val collapsedHeight = with(density) { MiniPlayerHeight.toPx() }
        val height = lerp(collapsedHeight, size.height, p)
        val radius = with(density) { lerp(collapsedRadius, 0.dp, p).toPx() }
        return Outline.Rounded(
            RoundRect(
                left = side,
                top = 0f,
                right = size.width - side,
                bottom = height,
                cornerRadius = CornerRadius(radius),
            ),
        )
    }
}
