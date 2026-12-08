package com.ruskcoder.wavemusic.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import com.ruskcoder.wavemusic.ui.components.dragSelect
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.ruskcoder.wavemusic.ui.menus.showSongsMenu
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeSourceSelection
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import com.ruskcoder.wavemusic.ui.components.Icons
import com.ruskcoder.wavemusic.ui.components.SongRow
import com.ruskcoder.wavemusic.ui.components.RowRadius
import sh.calvin.reorderable.ReorderableItem
import com.ruskcoder.wavemusic.ui.components.rememberSheetDragState
import com.ruskcoder.wavemusic.ui.components.sheetDragAll
import com.ruskcoder.wavemusic.ui.menus.ExtraAction
import com.ruskcoder.wavemusic.ui.menus.showSongMenu
import com.ruskcoder.wavemusic.ui.nav.LocalApp
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.CoroutineScope
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.util.lerp
import kotlin.math.roundToInt

/**
 * Open state of the queue sheet, shared by the sheet and the full player's chevron.
 * [progress] is 0 closed, 1 open; dragging the chevron moves it with the finger, and the sheet
 * crossfades by it while the chevron morphs into the sheet's handle.
 */
@Stable
class QueueController(private val scope: CoroutineScope) {
    val progress = Animatable(0f)

    /** Where the sheet is headed; drives the back handler and scrolling to the current song. */
    var isOpen by mutableStateOf(false)
        private set

    /** Centre of the full player's chevron and of the sheet's handle, in root coordinates. */
    var chevronCenter by mutableStateOf<Offset?>(null)

    /** Distance the sheet rises when opening, in px: a chevron drag of this much opens it fully. */
    var travelPx = 1000f

    private val settleSpec = com.ruskcoder.wavemusic.ui.components.WaveMotion.sheet<Float>()

    private var settleJob: kotlinx.coroutines.Job? = null

    fun open() {
        val fromClosed = progress.value <= 0f
        isOpen = true
        settleJob?.cancel()
        settleJob = scope.launch {
            // Opening from shut (a tap on the chevron), the sheet isn't composed yet: its first
            // frame builds the whole queue list and blur, which takes long enough that a spring
            // started now would be nearly done by the time anything draws, so it looked like a
            // snap. Let that frame (and one more) go by, then rise.
            if (fromClosed) {
                androidx.compose.runtime.withFrameNanos { }
                androidx.compose.runtime.withFrameNanos { }
            }
            progress.animateTo(1f, settleSpec)
        }
    }

    fun close() {
        isOpen = false
        settleJob?.cancel()
        settleJob = scope.launch { progress.animateTo(0f, settleSpec) }
    }

    /** Moves the sheet up by [px] (negative: down), with the finger. */
    fun dragBy(px: Float) {
        // Builds on the last target, not progress.value: several moves can arrive before the
        // previous snap has run, and reading the stale value would drop them.
        val base = if (dragTarget.isNaN()) progress.value else dragTarget
        val next = (base + px / travelPx).coerceIn(0f, 1f)
        dragTarget = next
        scope.launch { progress.snapTo(next) }
    }

    private var dragTarget = Float.NaN

    /** Ends a chevron drag; [upVelocity] is px/s, positive upward. */
    fun settle(upVelocity: Float) {
        val current = if (dragTarget.isNaN()) progress.value else dragTarget
        dragTarget = Float.NaN
        // A flick opens or shuts it; otherwise it goes where the finger would have carried it.
        val projected = current + upVelocity * 0.2f / travelPx
        when {
            upVelocity > 350f -> open()
            upVelocity < -350f -> close()
            projected > 0.35f -> open()
            else -> close()
        }
    }
}

val LocalQueue = staticCompositionLocalOf<QueueController?> { null }

/** The play queue as a tall glass sheet: tap a song to jump to it, its menu to remove or move it. */
@Composable
fun QueueSheet(controller: QueueController, hazeState: HazeState) {
    val app = LocalApp.current
    val colors = LocalWaveColors.current
    val queue by app.player.queueState.collectAsStateWithLifecycle()
    val open = controller.isOpen
    // Registered only while open, so it's the newest handler and wins over the player's.
    if (open) BackHandler(onBack = controller::close)
    val shuffled by app.player.shuffled.collectAsStateWithLifecycle()
    // Hold a song to pick several; then rows drag by their handle and the header has their menu.
    val selection = com.ruskcoder.wavemusic.ui.components.rememberSelection()
    // Registered after the sheet's, so back leaves multi-select first.
    if (open && selection.active) BackHandler(onBack = selection::exit)
    LaunchedEffect(open) { if (!open) selection.exit() }
    // Keys follow the song, not its slot (the nth copy of a song keeps the nth key), so shuffling
    // animates each row to its new place instead of redrawing in place.
    val keys = remember(queue.songs) {
        val seen = HashMap<String, Int>()
        queue.songs.map { s ->
            val n = seen.merge(s.videoId, 1, Int::plus)!!
            "q-${s.videoId}-$n"
        }
    }
    LaunchedEffect(keys) { selection.retain(keys) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val screenHeight = with(density) { maxHeight.toPx() }
        val sheetHeight = screenHeight * SheetFraction
        // Where the handle sits when the sheet is fully open.
        val handleRest = Offset(
            with(density) { maxWidth.toPx() } / 2,
            screenHeight - sheetHeight + with(density) { (HandleTop + HandleHeight / 2).toPx() },
        )
        // The sheet rises from the chevron to its open place, so its handle stays under the
        // finger the whole way. Without a chevron (player collapsed) it rises its full height.
        val chevron = controller.chevronCenter
        val travel = (chevron?.let { it.y - handleRest.y } ?: sheetHeight).coerceAtLeast(1f)
        SideEffect { controller.travelPx = travel }

        val closed = controller.progress.value <= 0f
        if (closed && !open) return@BoxWithConstraints

        // Drag the header down, or overscroll the list past its top, to close.
        val drag = rememberSheetDragState(onDismiss = controller::close)
        val listState = rememberLazyListState()
        val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
        // Drag a row by its handle to move it; the list's rows are the queue's, in order.
        val reorder = sh.calvin.reorderable.rememberReorderableLazyListState(listState) { from, to ->
            app.player.moveInQueue(from.index, to.index)
            haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.SegmentFrequentTick)
        }
        LaunchedEffect(open) {
            if (open && queue.index > 0) listState.scrollToItem((queue.index - 1).coerceAtLeast(0))
        }
        // Once fully closed, put a dragged-down sheet back for next time.
        LaunchedEffect(closed) { if (closed) drag.reset() }
        /** How far below its open place the sheet is now, in px. */
        fun sheetShift(): Float {
            val p = controller.progress.value
            return (1f - p) * travel + drag.offset * p
        }

        // Scrim, faded by progress.
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = controller.progress.value }
                .background(Color.Black.copy(alpha = 0.4f))
                .then(
                    if (open) {
                        Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = controller::close)
                    } else {
                        Modifier
                    },
                ),
        )
        val sheetTint = colors.background.copy(alpha = if (colors.isDark) 0.55f else 0.7f)
        val style = remember(colors) {
            HazeBlurStyle {
                blurRadius(36.dp)
                noiseFactor(0f)
                backgroundColor(colors.background)
            }
        }
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .offset { IntOffset(0, sheetShift().roundToInt()) }
                // Fades in over the first part of the rise so its bottom edge isn't a hard line.
                .graphicsLayer { alpha = (controller.progress.value * 4f).coerceAtMost(1f) }
                .fillMaxWidth()
                .fillMaxHeight(SheetFraction)
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .hazeBlur(HazeInput.Sources(hazeState, HazeSourceSelection.All), style = style, performanceMode = HazePerformanceMode.Balanced)
                .background(sheetTint)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .sheetDragAll(drag),
        ) {
            Column(Modifier.fillMaxWidth()) {
                Box(Modifier.fillMaxWidth().padding(top = HandleTop, bottom = 8.dp), contentAlignment = Alignment.Center) {
                    // The real handle appears only at the very end, once the morphing chevron
                    // (drawn above the sheet) has landed on it.
                    Box(
                        Modifier
                            .size(width = HandleWidth, height = HandleHeight)
                            .graphicsLayer { alpha = if (controller.chevronCenter == null) 1f else handleAlpha(controller.progress.value) }
                            .clip(CircleShape)
                            .background(colors.contentDim.copy(alpha = 0.5f)),
                    )
                }
                Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 10.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Up next", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = colors.content)
                        val left = (queue.songs.size - queue.index - 1).coerceAtLeast(0)
                        Text(
                            when {
                                selection.active -> "${selection.keys.size} selected"
                                left == 1 -> "1 song remaining"
                                else -> "$left songs remaining"
                            },
                            fontSize = 13.sp,
                            color = colors.contentDim,
                            maxLines = 1,
                        )
                    }
                    androidx.compose.animation.AnimatedContent(
                        targetState = selection.active,
                        transitionSpec = { androidx.compose.animation.fadeIn() togetherWith androidx.compose.animation.fadeOut() },
                        label = "queueActions",
                    ) { picking ->
                        if (picking) {
                            Row {
                                // The picked songs' menu, then leave multi-select.
                                com.ruskcoder.wavemusic.ui.components.IconCircle(
                                    Icons.More,
                                    onClick = {
                                        val picked = keys.withIndex().filter { it.value in selection }.map { it.index }
                                        app.showSongsMenu(
                                            picked.mapNotNull { queue.songs.getOrNull(it) },
                                            listOf(ExtraAction(Icons.Trash, "Remove from queue", destructive = true) { app.player.removeManyFromQueue(picked.toSet()) }),
                                            onDone = selection::exit,
                                            queueActions = false,
                                        )
                                    },
                                    tint = colors.content,
                                    size = 44.dp,
                                    iconSize = 22.dp,
                                )
                                com.ruskcoder.wavemusic.ui.components.IconCircle(Icons.Close, onClick = selection::exit, tint = colors.content, size = 44.dp, iconSize = 22.dp)
                            }
                        } else {
                            // Shuffle toggle: bright when on, dim when off.
                            com.ruskcoder.wavemusic.ui.components.IconCircle(
                                Icons.Shuffle,
                                onClick = app.player::toggleShuffle,
                                tint = if (shuffled) colors.content else colors.contentDim.copy(alpha = 0.6f),
                                size = 44.dp,
                                iconSize = 22.dp,
                            )
                        }
                    }
                }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().then(Modifier.dragSelect(listState, selection, keys)),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                itemsIndexed(queue.songs, key = { i, _ -> keys[i] }) { i, song ->
                    ReorderableItem(reorder, key = keys[i]) { dragging ->
                        val lift by androidx.compose.animation.core.animateFloatAsState(if (dragging) 1f else 0f, label = "queueLift")
                        val playing = i == queue.index
                        val key = keys[i]
                        val picking = selection.active
                        SongRow(
                            song,
                            modifier = Modifier
                                .graphicsLayer {
                                    scaleX = 1f + 0.02f * lift
                                    scaleY = 1f + 0.02f * lift
                                }
                                .background(colors.content.copy(alpha = 0.08f * lift), RoundedCornerShape(RowRadius)),
                            // The playing song can't be removed, so it doesn't swipe.
                            swipeActions = !playing,
                            onSwipeRemove = { app.player.removeFromQueue(i) },
                            // The same song can be queued twice; only the entry playing now is current.
                            current = playing,
                            selected = if (picking) key in selection else null,
                            onLongClick = { selection.hold(key) },
                            // Picking, the handle takes the menu button's place.
                            showMore = !picking,
                            onClick = { if (picking) selection.toggle(key) else app.player.playAt(i) },
                            onMore = {
                                val extras = buildList {
                                    if (!playing) {
                                        add(ExtraAction(Icons.Trash, "Remove from queue", destructive = true) { app.player.removeFromQueue(i) })
                                    }
                                }
                                app.showSongMenu(song, extras)
                            },
                            trailing = if (!picking) null else ({
                                Box(
                                    Modifier
                                        .size(width = 40.dp, height = 44.dp)
                                        .draggableHandle(
                                            onDragStarted = { haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.GestureThresholdActivate) },
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    com.ruskcoder.wavemusic.ui.components.WaveIcon(Icons.Grip, size = 20.dp, tint = colors.contentDim)
                                }
                            }),
                        )
                    }
                }
                item { Box(Modifier.navigationBarsPadding()) }
            }
        }

        // The chevron morphing into the handle. It rides on the handle (the sheet rises from
        // the chevron), its legs flattening and its colour turning to the handle's grey.
        if (chevron != null) {
            val handleColor = colors.contentDim.copy(alpha = 0.5f)
            Canvas(Modifier.fillMaxSize()) {
                val t = controller.progress.value
                val alpha = 1f - handleAlpha(t)
                if (alpha <= 0f) return@Canvas
                val center = Offset(androidx.compose.ui.util.lerp(chevron.x, handleRest.x, t), handleRest.y + sheetShift())
                val width = lerp(ChevronWidth.toPx(), HandleWidth.toPx(), t)
                val rise = lerp(ChevronRise.toPx(), 0f, t)
                val stroke = lerp(ChevronStroke.toPx(), HandleHeight.toPx(), t)
                val color = androidx.compose.ui.graphics.lerp(Foreground, handleColor, t)
                val path = Path().apply {
                    moveTo(center.x - width / 2 + stroke / 2, center.y + rise / 2)
                    lineTo(center.x, center.y - rise / 2)
                    lineTo(center.x + width / 2 - stroke / 2, center.y + rise / 2)
                }
                drawPath(
                    path,
                    color = color.copy(alpha = color.alpha * alpha),
                    style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
        }
    }
}

private const val SheetFraction = 0.86f
private val HandleTop = 10.dp

/** The handle takes over from the morphing chevron over the last 8% of the opening. */
private fun handleAlpha(progress: Float) = ((progress - 0.92f) / 0.08f).coerceIn(0f, 1f)

internal val HandleWidth = 36.dp
internal val HandleHeight = 4.dp
internal val ChevronWidth = 22.dp
internal val ChevronRise = 9.dp
internal val ChevronStroke = 2.5.dp

/** The chevron as drawn in the player's footer: the morph's starting shape. */
@Composable
internal fun ChevronGlyph(modifier: Modifier = Modifier) {
    Canvas(modifier.size(width = ChevronWidth, height = 20.dp)) {
        val stroke = ChevronStroke.toPx()
        val rise = ChevronRise.toPx()
        val c = center
        val path = Path().apply {
            moveTo(stroke / 2, c.y + rise / 2)
            lineTo(c.x, c.y - rise / 2)
            lineTo(size.width - stroke / 2, c.y + rise / 2)
        }
        drawPath(path, color = Foreground, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
