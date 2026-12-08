package com.ruskcoder.wavemusic.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors

/**
 * Which rows of a song list are picked in multi-select. Holding a row starts it; then a tap picks
 * or drops a row. It stays on (even with nothing picked) until [exit].
 */
@Stable
class Selection {
    var active by mutableStateOf(false)
        private set
    var keys by mutableStateOf(emptySet<Any>())
        private set

    fun start(key: Any) {
        active = true
        keys = setOf(key)
    }

    fun toggle(key: Any) {
        keys = if (key in keys) keys - key else keys + key
    }

    /** Picks all of [all], or drops them all when they're all picked already. */
    fun toggleAll(all: Collection<Any>) {
        keys = if (all.isNotEmpty() && keys.containsAll(all)) emptySet() else all.toSet()
    }

    /** Keeps only keys still in [all] (rows that went away drop out). */
    fun retain(all: Collection<Any>) {
        if (keys.any { it !in all }) keys = keys.filter { it in all }.toSet()
    }

    fun exit() {
        active = false
        keys = emptySet()
        dragBefore = null
    }

    // Holding a row, then sliding across others, picks (or drops) every row between.
    private var dragBefore: Set<Any>? = null
    private var dragAnchor: Any? = null
    private var dragAdding = true

    /** A row was held: starts multi-select on it, or flips it, and lets a slide carry on from it. */
    fun hold(key: Any) {
        val before = if (active) keys else emptySet()
        dragAdding = !(active && key in keys)
        if (active) toggle(key) else start(key)
        dragBefore = before
        dragAnchor = key
    }

    /** The held finger is over [key]: every row from the held one to it follows the held one. */
    internal fun dragTo(key: Any, rows: List<Any>): Boolean {
        val before = dragBefore ?: return false
        val a = rows.indexOf(dragAnchor)
        val b = rows.indexOf(key)
        if (a < 0 || b < 0) return false
        val range = rows.subList(minOf(a, b), maxOf(a, b) + 1)
        val next = if (dragAdding) before + range else before - range.toSet()
        if (next == keys) return false
        keys = next
        return true
    }

    internal fun endDrag() {
        dragBefore = null
        dragAnchor = null
    }

    operator fun contains(key: Any) = key in keys
}

@Composable
fun rememberSelection() = remember { Selection() }

/**
 * Lets a held finger slide across [list]'s rows to pick many at once. The row's own hold starts it
 * ([Selection.hold]) and keeps the list from scrolling; this follows the finger to the row under it.
 * [rows] are the keys of the list's song rows, in order, matching their lazy item keys.
 */
@Composable
fun Modifier.dragSelect(list: LazyListState, selection: Selection, rows: List<Any>): Modifier {
    val haptics = LocalHapticFeedback.current
    val currentRows by rememberUpdatedState(rows)
    return pointerInput(list, selection) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            try {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.pressed } ?: break
                    val y = change.position.y.toInt() + list.layoutInfo.viewportStartOffset
                    val item = list.layoutInfo.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size }
                    if (item != null && selection.dragTo(item.key, currentRows)) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }
            } finally {
                selection.endDrag()
            }
        }
    }
}

/** The bar's pick-all checkbox: Material's, in the accent. */
@Composable
fun SelectCheckbox(checked: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    androidx.compose.material3.Checkbox(
        checked = checked,
        onCheckedChange = { onClick() },
        colors = selectionCheckboxColors(uncheckedColor = LocalWaveColors.current.accent),
        modifier = modifier,
    )
}

/** Checkbox colours for picking songs: the accent when checked. */
@Composable
fun selectionCheckboxColors(uncheckedColor: Color): androidx.compose.material3.CheckboxColors {
    val colors = LocalWaveColors.current
    return androidx.compose.material3.CheckboxDefaults.colors(
        checkedColor = colors.accent,
        checkmarkColor = colors.onAccent,
        uncheckedColor = uncheckedColor,
    )
}
