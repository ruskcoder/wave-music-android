package dev.wave.music.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import dev.wave.music.R
import dev.wave.music.WaveApp
import dev.wave.music.data.LyricLine
import dev.wave.music.data.LyricsResult
import dev.wave.music.ui.UiState
import dev.wave.music.ui.components.TrimLetterbox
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

/** After the user scrolls the lyrics, auto-follow pauses for this long. */
private const val ManualScrollHoldMs = 3_000L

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
    val currentUi by androidx.compose.runtime.rememberUpdatedState(ui)
    LaunchedEffect(ui.currentId) {
        val id = ui.currentId ?: return@LaunchedEffect
        withTimeoutOrNull(4_000) { snapshotFlow { currentUi.durationMs }.first { it > 0 } }
        val now = currentUi
        result = repository.lyricsFor(id, now.title.orEmpty(), now.artist.orEmpty(), now.durationMs)
    }

    // Swipe-down-to-close offset in px.
    val dragOffset = remember { Animatable(0f) }
    val closeThresholdPx = with(density) { 140.dp.toPx() }
    fun settle(velocity: Float) {
        scope.launch {
            if (dragOffset.value > closeThresholdPx || velocity > 1_800f) {
                onClose()
                dragOffset.animateTo(dragOffset.value + closeThresholdPx, tween(200))
            } else {
                dragOffset.animateTo(0f)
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

    var lastUserScrollAt by remember { mutableLongStateOf(0L) }
    val listConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) lastUserScrollAt = System.currentTimeMillis()
                // Dragging back up while the page is pulled down: undo the pull first.
                if (available.y < 0 && dragOffset.value > 0f) {
                    val used = maxOf(available.y, -dragOffset.value)
                    dragBy(used)
                    return Offset(0f, used)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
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
                when (val r = result) {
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
                        positionMs = state.sliderPosition ?: state.position,
                        topPadding = viewport * 0.12f,
                        bottomPadding = viewport * 0.45f,
                        canAutoScroll = { System.currentTimeMillis() - lastUserScrollAt > ManualScrollHoldMs },
                        onLineClick = { line -> line.timeMs?.let(onSeekTo) },
                        modifier = Modifier.nestedScroll(listConnection),
                    )

                    is LyricsResult.Plain -> PlainLyrics(
                        lines = r.lines,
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
                    activeColor = Foreground.copy(alpha = 0.88f),
                    inactiveColor = Foreground.copy(alpha = 0.32f),
                    trackHeight = 9.dp,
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
                V8PlayButton(
                    isLoading = state.isLoading,
                    isEnded = state.isEnded,
                    isPlaying = state.isPlaying,
                    onClick = actions.onPlayPauseClick,
                )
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
    positionMs: Long,
    topPadding: androidx.compose.ui.unit.Dp,
    bottomPadding: androidx.compose.ui.unit.Dp,
    canAutoScroll: () -> Boolean,
    onLineClick: (LyricLine) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val activeIndex = lines.indexOfLast { (it.timeMs ?: Long.MAX_VALUE) <= positionMs + LeadMs }

    // Follow the active line: it sits just under the top padding, a little below the header.
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(activeIndex) {
        val target = activeIndex.coerceAtLeast(0)
        if (first) {
            listState.scrollToItem(target)
            first = false
        } else if (canAutoScroll()) {
            listState.animateScrollToItem(target)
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
            LyricLineText(
                text = line.text.ifBlank { "♪" },
                active = index == activeIndex,
                onClick = { onLineClick(line) },
            )
        }
    }
}

@Composable
private fun LyricLineText(text: String, active: Boolean, onClick: () -> Unit) {
    val color by animateColorAsState(
        targetValue = if (active) Foreground else Foreground.copy(alpha = 0.42f),
        animationSpec = tween(300),
        label = "lyricColor",
    )
    val scale by animateFloatAsState(
        targetValue = if (active) 1f else 0.9f,
        animationSpec = tween(300),
        label = "lyricScale",
    )
    Text(
        text,
        style = LyricStyle,
        color = color,
        modifier = Modifier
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
    )
}

@Composable
private fun PlainLyrics(lines: List<LyricLine>, modifier: Modifier = Modifier) {
    LazyColumn(
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier
            .fillMaxSize()
            .fadingEdges(),
    ) {
        itemsIndexed(lines, key = { i, _ -> i }) { _, line ->
            Text(
                line.text,
                style = LyricStyle.copy(fontSize = 22.sp, lineHeight = 29.sp),
                color = Foreground.copy(alpha = 0.85f),
            )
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
