package com.ruskcoder.wavemusic.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.ruskcoder.wavemusic.R
import com.ruskcoder.wavemusic.WaveApp
import com.ruskcoder.wavemusic.data.LyricLine
import com.ruskcoder.wavemusic.data.LyricWord
import com.ruskcoder.wavemusic.data.LyricsResult
import com.ruskcoder.wavemusic.data.LyricsEdit
import com.ruskcoder.wavemusic.data.Romanizer
import com.ruskcoder.wavemusic.data.lines
import androidx.compose.runtime.collectAsState
import com.ruskcoder.wavemusic.ui.UiState
import com.ruskcoder.wavemusic.ui.components.TrimLetterbox
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private val LyricStyle = TextStyle(
    fontFamily = AtFontFamily,
    fontWeight = FontWeight.Bold,
    fontSize = 26.sp,
    lineHeight = 33.sp,
)
private val HeaderTitleStyle = TextStyle(
    fontFamily = AtFontFamily,
    fontWeight = FontWeight.Bold,
    fontSize = 17.sp,
    lineHeight = 22.sp,
)
private val HeaderArtistStyle = TextStyle(
    fontFamily = AtFontFamily,
    fontWeight = FontWeight.Normal,
    fontSize = 14.sp,
    lineHeight = 19.sp,
)

/** How far ahead of the playhead a line lights up, so it doesn't feel late. */
private const val LeadMs = 250L


/**
 * Synced lyrics over the player's blurred backdrop. Header with the art left-aligned, the lines
 * (the current one bright and full size, the rest dimmed and slightly smaller), then the full
 * player's seek bar and play button. Swiping down anywhere (the list once it's at the top)
 * drags the page away and closes it back into the full player.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LyricsPage(
    ui: UiState,
    state: V8State,
    actions: V8Actions,
    progress: () -> Float,
    onDragFraction: (Float) -> Unit,
    onClose: () -> Unit,
    onMenuClick: () -> Unit,
    onSeekTo: (Long) -> Unit,
) {
    BackHandler(onBack = onClose)

    val context = LocalContext.current
    val repository = remember { (context.applicationContext as WaveApp).lyrics }
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    // Fetch when the page opens, and again when the song changes. Waits briefly for the
    // duration so the lookup can match on it.
    var result by remember(ui.currentId) { mutableStateOf<LyricsResult?>(null) }
    // The user's changes for this song: lyrics they picked or edited, an offset, romanizing.
    val editStore = remember { (context.applicationContext as WaveApp).lyricsEdits }
    val edits by editStore.edits.collectAsState()
    val edit = ui.currentId?.let { edits[it] } ?: LyricsEdit()
    val shown = edit.override ?: result
    val isSynced = shown is LyricsResult.Synced
    LaunchedEffect(ui.currentId, shown) { editStore.shown.value = ui.currentId?.let { it to shown } }
    val romanizeMode by editStore.romanizeMode.collectAsState()
    val romanizeOn = romanizeMode != com.ruskcoder.wavemusic.data.RomanizeMode.Off
    val romanizeOnly = romanizeMode == com.ruskcoder.wavemusic.data.RomanizeMode.Only
    val romanized by androidx.compose.runtime.produceState<List<String?>?>(null, shown, romanizeOn) {
        value = if (romanizeOn && shown != null) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { shown.lines.map { Romanizer.romanize(it.text) } }
        } else {
            null
        }
    }
    val currentUi by androidx.compose.runtime.rememberUpdatedState(ui)
    LaunchedEffect(ui.currentId) {
        val id = ui.currentId ?: return@LaunchedEffect
        withTimeoutOrNull(4_000) { snapshotFlow { currentUi.durationMs }.first { it > 0 } }
        val now = currentUi
        result = repository.lyricsFor(id, now.title.orEmpty(), now.artist.orEmpty(), now.durationMs)
        // A background look for word sync may still be finishing; take its result if better.
        repository.awaitUpgrade(id)?.let { result = it }
    }

    // Swipe-down-to-close offset in px.
    val dragOffset = remember { Animatable(0f) }
    val closeThresholdPx = with(density) { 140.dp.toPx() }
    fun settle(velocity: Float) {
        scope.launch {
            if (dragOffset.value > closeThresholdPx || velocity > 1_800f) {
                onClose()
                dragOffset.animateTo(dragOffset.value + closeThresholdPx, com.ruskcoder.wavemusic.ui.components.WaveMotion.sheet())
            } else {
                dragOffset.animateTo(0f, com.ruskcoder.wavemusic.ui.components.WaveMotion.sheet())
            }
        }
    }
    // 0..1 over twice the close distance. Shared with the player so the two crossfade.
    fun fractionOf(offset: Float) = (offset / (closeThresholdPx * 2f)).coerceIn(0f, 1f)
    LaunchedEffect(Unit) {
        snapshotFlow { fractionOf(dragOffset.value) }.collect(onDragFraction)
    }
    fun dragBy(delta: Float) {
        scope.launch { dragOffset.snapTo((dragOffset.value + delta).coerceAtLeast(0f)) }
    }

    // Synced lyrics stop following the song once the user scrolls them, until they tap Resync
    // (or a line). A new song follows again.
    var following by remember(ui.currentId) { mutableStateOf(true) }
    val listConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // Dragging back up while the page is pulled down: undo the pull first.
                if (available.y < 0 && dragOffset.value > 0f) {
                    val used = maxOf(available.y, -dragOffset.value)
                    dragBy(used)
                    return Offset(0f, used)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && consumed.y != 0f) following = false
                // The list is at the top and the finger keeps going down: pull the page.
                if (available.y > 0 && source == NestedScrollSource.UserInput) {
                    dragBy(available.y)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (dragOffset.value > 0f) {
                    settle(available.y)
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val p = progress()
                translationY = (1f - p) * 120.dp.toPx() + dragOffset.value
                alpha = p * (1f - fractionOf(dragOffset.value))
            }
            // Drags outside the list (header, controls) pull the page too. The list and the
            // seek bar consume their own drags first, so this only sees the rest.
            .draggable(
                orientation = Orientation.Vertical,
                state = rememberDraggableState { dragBy(it) },
                onDragStopped = { velocity -> settle(velocity) },
            ),
    ) {
        val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val navBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val viewport = maxHeight

        Column(Modifier.fillMaxSize()) {
            LyricsHeader(
                artworkUrl = state.artworkUrl,
                title = state.title,
                artist = state.artists,
                onClose = onClose,
                onMenuClick = onMenuClick,
                modifier = Modifier.padding(top = statusBar + 12.dp, start = 8.dp, end = 8.dp, bottom = 8.dp),
            )

            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when (val r = shown) {
                    null -> CircularWavyProgressIndicator(
                        color = Foreground,
                        modifier = Modifier.size(44.dp).align(Alignment.Center),
                    )

                    LyricsResult.NotFound -> Text(
                        "No lyrics found for this song",
                        style = HeaderArtistStyle,
                        color = Foreground.copy(alpha = 0.72f),
                        modifier = Modifier.align(Alignment.Center),
                    )

                    is LyricsResult.Synced -> SyncedLyrics(
                        lines = r.lines,
                        romanized = romanized,
                        romanizedOnly = romanizeOnly,
                        // A positive offset lights each line up that much sooner.
                        positionMs = (state.sliderPosition ?: state.position) + edit.offsetMs,
                        isPlaying = state.isPlaying && state.sliderPosition == null,
                        topPadding = viewport * 0.12f,
                        bottomPadding = viewport * 0.45f,
                        following = following,
                        onLineClick = { line ->
                            line.timeMs?.let { onSeekTo((it - edit.offsetMs).coerceAtLeast(0)) }
                            following = true
                        },
                        modifier = Modifier.nestedScroll(listConnection),
                    )

                    is LyricsResult.Plain -> PlainLyrics(
                        lines = r.lines,
                        romanized = romanized,
                        romanizedOnly = romanizeOnly,
                        modifier = Modifier.nestedScroll(listConnection),
                    )
                }
            }

            // The full player's seek bar and play button.
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, bottom = navBar + 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val safeDuration = if (state.duration <= 0L) 0f else state.duration.toFloat()
                val shown = state.sliderPosition ?: state.position
                V8FlatSlider(
                    value = shown.toFloat().coerceIn(0f, safeDuration),
                    valueRange = 0f..safeDuration,
                    activeColor = Foreground,
                    inactiveColor = Foreground.copy(alpha = 0.2f),
                    bufferedValue = state.buffered.toFloat().coerceIn(0f, safeDuration),
                    bufferedColor = Foreground.copy(alpha = 0.12f),
                    trackHeight = state.sliderThickness.dp,
                    style = state.sliderStyle,
                    playing = state.isPlaying,
                    onValueChange = { actions.onSliderValueChange(it.toLong()) },
                    onValueChangeFinished = actions.onSliderValueChangeFinished,
                    enabled = safeDuration > 0f,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Text(makeTimeString(shown), style = LabelMedium, color = Foreground)
                    Spacer(Modifier.weight(1f))
                    Text(
                        if (state.duration > 0L) makeTimeString(state.duration) else "",
                        style = LabelMedium,
                        color = Foreground,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    V8PlayButton(
                        isLoading = state.isLoading,
                        isEnded = state.isEnded,
                        isPlaying = state.isPlaying,
                        onClick = actions.onPlayPauseClick,
                    )
                    // Scrolled away from the sung line: back to following the song.
                    androidx.compose.animation.AnimatedVisibility(
                        visible = !following && isSynced,
                        enter = androidx.compose.animation.fadeIn(),
                        exit = androidx.compose.animation.fadeOut(),
                        modifier = Modifier.align(Alignment.CenterEnd),
                    ) {
                        FooterPill(icon = com.ruskcoder.wavemusic.ui.components.Icons.Refresh, label = "Resync", onClick = { following = true })
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricsHeader(
    artworkUrl: String?,
    title: String,
    artist: String,
    onClose: () -> Unit,
    onMenuClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val request = remember(artworkUrl) {
        artworkUrl?.let { ImageRequest.Builder(context).data(it).transformations(TrimLetterbox).build() }
    }
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
            Icon(
                painter = painterResource(R.drawable.immersive_expand_more),
                contentDescription = "Close lyrics",
                tint = Foreground,
                modifier = Modifier.size(30.dp),
            )
        }
        Spacer(Modifier.width(6.dp))
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White.copy(alpha = 0.08f)),
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style = HeaderTitleStyle,
                color = Foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.basicMarquee(),
            )
            Text(
                artist,
                style = HeaderArtistStyle,
                color = Foreground.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onMenuClick, modifier = Modifier.size(48.dp)) {
            Icon(
                painter = painterResource(R.drawable.immersive_more_vert),
                contentDescription = "More options",
                tint = Foreground,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@Composable
private fun SyncedLyrics(
    lines: List<LyricLine>,
    romanized: List<String?>?,
    romanizedOnly: Boolean,
    positionMs: Long,
    isPlaying: Boolean,
    topPadding: androidx.compose.ui.unit.Dp,
    bottomPadding: androidx.compose.ui.unit.Dp,
    following: Boolean,
    onLineClick: (LyricLine) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val activeIndex = lines.indexOfLast { (it.timeMs ?: Long.MAX_VALUE) <= positionMs + LeadMs }

    // The position only ticks a few times a second; word sync runs its own clock between ticks
    // so the fill moves smoothly. Only read while drawing, so it redraws without recomposing.
    val hasWords = remember(lines) { lines.any { it.words != null } }
    val clock = remember { mutableLongStateOf(positionMs) }
    LaunchedEffect(positionMs, isPlaying, hasWords) {
        // Small backward corrections are ignored so the fill never creeps back.
        val base = if (kotlin.math.abs(positionMs - clock.longValue) < 300) maxOf(positionMs, clock.longValue) else positionMs
        clock.longValue = base
        if (!isPlaying || !hasWords) return@LaunchedEffect
        val t0 = withFrameMillis { it }
        while (true) withFrameMillis { t -> clock.longValue = base + (t - t0) }
    }

    // Follow the active line: it sits just under the top padding, a little below the header.
    var first by remember { mutableStateOf(true) }
    // A tapped line stands in for the playing one until the seek shows up in the position (the
    // active line moves off what it was at the tap). Paused, the position can lag the seek, and
    // following the stale line would scroll straight back to it. The tap count makes a second tap
    // on the same line count again; it outlives the tap so clearing it once the seek lands doesn't
    // restart the glide midway (which showed as a jerk).
    data class Tap(val index: Int, val activeAtTap: Int)
    var tap by remember { mutableStateOf<Tap?>(null) }
    var tapCount by remember { mutableIntStateOf(0) }
    tap?.let { if (activeIndex != it.activeAtTap) tap = null }
    val target = (tap?.index ?: activeIndex).coerceAtLeast(0)
    suspend fun glideTo(index: Int) {
        val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
        if (item != null) {
            // A long, eased glide to the line rather than the default quick spring.
            listState.animateScrollBy(item.offset.toFloat(), tween(LyricGlideMs, easing = LyricEase))
        } else {
            listState.animateScrollToItem(index)
        }
    }
    LaunchedEffect(target, following, tapCount) {
        if (first) {
            listState.scrollToItem(target)
            first = false
        } else if (following) {
            glideTo(target)
        }
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = topPadding, bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = modifier
            .fillMaxSize()
            .fadingEdges(),
    ) {
        itemsIndexed(lines, key = { i, _ -> i }) { index, line ->
            val roman = romanized?.getOrNull(index)
            val swapped = romanizedOnly && roman != null
            LyricLineText(
                // Only: the romanized line takes the original's place (lines already in Latin
                // letters have none, so they stay as they are).
                text = (if (swapped && roman != null) roman else line.text).ifBlank { "♪" },
                romanized = roman.takeUnless { romanizedOnly },
                // The words' timing only fits the original text.
                words = line.words.takeUnless { swapped },
                clock = { clock.longValue },
                active = index == (tap?.index ?: activeIndex),
                onClick = {
                    tap = Tap(index, activeIndex)
                    tapCount++
                    onLineClick(line)
                },
            )
        }
    }
}

/** Line changes: the scroll, the highlight and the size all move together on this curve. */
private const val LyricGlideMs = 700
private val LyricEase = androidx.compose.animation.core.CubicBezierEasing(0.33f, 0f, 0.15f, 1f)

/**
 * One line. Line-synced, the active line is bright. Word-synced, it stays gray at full size and
 * turns white word by word as each is sung: a white copy of the text drawn over it, clipped to
 * what's been sung by [clock].
 */
@Composable
private fun LyricLineText(
    text: String,
    romanized: String?,
    words: List<LyricWord>?,
    clock: () -> Long,
    active: Boolean,
    onClick: () -> Unit,
) {
    val ranges = remember(text, words) { words?.let { wordRanges(text, it) } }
    val wordMode = ranges != null
    val dim = Foreground.copy(alpha = 0.42f)
    val color by animateColorAsState(
        targetValue = if (active && !wordMode) Foreground else dim,
        animationSpec = tween(LyricGlideMs, easing = LyricEase),
        label = "lyricColor",
    )
    val romanColor by animateColorAsState(
        targetValue = if (active) Foreground else dim,
        animationSpec = tween(LyricGlideMs, easing = LyricEase),
        label = "lyricRomanColor",
    )
    // The white fill shows on the active line and fades out as the next line takes over.
    val fill by animateFloatAsState(
        targetValue = if (active && wordMode) 1f else 0f,
        animationSpec = tween(LyricGlideMs, easing = LyricEase),
        label = "lyricFill",
    )
    val scale by animateFloatAsState(
        targetValue = if (active) 1f else 0.9f,
        animationSpec = tween(LyricGlideMs, easing = LyricEase),
        label = "lyricScale",
    )
    Column(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0.5f)
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
    ) {
        Box {
            var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
            Text(text, style = LyricStyle, color = color, onTextLayout = { layout = it })
            if (ranges != null && words != null && fill > 0f) {
                Text(
                    text,
                    style = LyricStyle,
                    color = Foreground,
                    modifier = Modifier
                        .graphicsLayer { alpha = fill }
                        .drawWithContent {
                            val l = layout ?: return@drawWithContent
                            val sung = sungPath(l, ranges, words, clock(), size.width)
                            clipPath(sung) { this@drawWithContent.drawContent() }
                        },
                )
            }
        }
        // The romanized line under the original, the same size, a touch dimmer.
        if (romanized != null) Text(romanized, style = LyricStyle, color = romanColor.copy(alpha = romanColor.alpha * 0.8f), modifier = Modifier.padding(top = 2.dp))
    }
}

/** Where each word sits in [text], or null when the words don't spell it out. */
private fun wordRanges(text: String, words: List<LyricWord>): List<IntRange>? {
    var cursor = 0
    return words.map { w ->
        val t = w.text.trim()
        if (t.isEmpty()) return@map cursor until cursor
        val at = text.indexOf(t, cursor)
        if (at < 0) return null
        cursor = at + t.length
        at until cursor
    }
}

/** The part of the line sung by [timeMs]: whole rows above, and the current row up to the playhead. */
private fun sungPath(layout: TextLayoutResult, ranges: List<IntRange>, words: List<LyricWord>, timeMs: Long, width: Float): Path {
    val path = Path()
    var chars = 0f
    for (i in words.indices) {
        val w = words[i]
        val r = ranges[i]
        if (timeMs < w.startMs) break
        if (timeMs >= w.endMs || r.isEmpty()) {
            chars = (r.last + 1).toFloat()
            continue
        }
        val f = (timeMs - w.startMs).toFloat() / (w.endMs - w.startMs).coerceAtLeast(1)
        chars = r.first + f * (r.last + 1 - r.first)
        break
    }
    val length = layout.layoutInput.text.length
    if (chars <= 0f || length == 0) return path
    val index = chars.toInt().coerceIn(0, length - 1)
    val box = layout.getBoundingBox(index)
    val x = if (chars >= length) box.right else box.left + (chars - index) * box.width
    val row = layout.getLineForOffset(index)
    for (i in 0 until row) path.addRect(Rect(0f, layout.getLineTop(i), width, layout.getLineBottom(i)))
    path.addRect(Rect(0f, layout.getLineTop(row), x, layout.getLineBottom(row)))
    return path
}

@Composable
private fun PlainLyrics(lines: List<LyricLine>, romanized: List<String?>?, romanizedOnly: Boolean, modifier: Modifier = Modifier) {
    LazyColumn(
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier
            .fillMaxSize()
            .fadingEdges(),
    ) {
        itemsIndexed(lines, key = { i, _ -> i }) { i, line ->
            val roman = romanized?.getOrNull(i)
            val style = LyricStyle.copy(fontSize = 22.sp, lineHeight = 29.sp)
            Column {
                Text(
                    if (romanizedOnly && roman != null) roman else line.text,
                    style = style,
                    color = Foreground.copy(alpha = 0.85f),
                )
                if (!romanizedOnly && roman != null) Text(roman, style = style, color = Foreground.copy(alpha = 0.62f), modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

/** Fades the list into the backdrop at the top and bottom edges. */
private fun Modifier.fadingEdges(): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            drawRect(
                brush = Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.06f to Color.Black,
                    0.88f to Color.Black,
                    1f to Color.Transparent,
                ),
                blendMode = BlendMode.DstIn,
            )
        }
