package com.ruskcoder.wavemusic.ui.components

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Drag-down-to-close for a bottom sheet. [offset] is how far the sheet has been pulled down, in
 * px. Drags anywhere on the sheet move it: on fixed parts through [Modifier.sheetDrag], and on
 * scrolling content once it's scrolled to the top (overscroll) through [connection].
 */
@Stable
class SheetDragState internal constructor(
    private val scope: CoroutineScope,
    private val thresholdPx: Float,
    private val onDismiss: () -> Unit,
) {
    var offset by mutableFloatStateOf(0f)
        private set
    private var settle: Job? = null

    /** Puts the sheet back at rest with no animation (after it has closed). */
    fun reset() {
        settle?.cancel()
        offset = 0f
    }

    fun dragBy(delta: Float) {
        settle?.cancel()
        offset = (offset + delta).coerceAtLeast(0f)
    }

    /** Ends a drag: closes past the threshold or on a downward fling, else springs back. */
    fun release(velocity: Float) {
        if (offset <= 0f) return
        if (offset > thresholdPx || velocity > 1500f) {
            onDismiss()
        } else {
            settle?.cancel()
            settle = scope.launch { animate(offset, 0f, animationSpec = WaveMotion.sheet()) { v, _ -> offset = v } }
        }
    }

    val connection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            // Pulled down and now pushed back up: lift the sheet before the list scrolls.
            if (source == NestedScrollSource.UserInput && offset > 0f && available.y < 0f) {
                val used = maxOf(available.y, -offset)
                dragBy(used)
                return Offset(0f, used)
            }
            return Offset.Zero
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            // The list is at its top and the finger keeps going down: pull the sheet.
            if (source == NestedScrollSource.UserInput && available.y > 0f) {
                dragBy(available.y)
                return Offset(0f, available.y)
            }
            return Offset.Zero
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (offset > 0f) {
                release(available.y)
                return available
            }
            return Velocity.Zero
        }
    }
}

@Composable
fun rememberSheetDragState(onDismiss: () -> Unit): SheetDragState {
    val scope = rememberCoroutineScope()
    val threshold = with(LocalDensity.current) { 120.dp.toPx() }
    val dismiss by rememberUpdatedState(onDismiss)
    return remember { SheetDragState(scope, threshold) { dismiss() } }
}

/** Lets a fixed (non-scrolling) part of the sheet drag it down. */
@Composable
fun Modifier.sheetDrag(state: SheetDragState): Modifier =
    draggable(
        orientation = Orientation.Vertical,
        state = rememberDraggableState { state.dragBy(it) },
        onDragStopped = { state.release(it) },
    )

/** Both: drags on fixed parts and overscroll from scrolling children. */
@Composable
fun Modifier.sheetDragAll(state: SheetDragState): Modifier =
    nestedScroll(state.connection).sheetDrag(state)
