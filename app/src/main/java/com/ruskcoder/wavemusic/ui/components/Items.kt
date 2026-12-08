package com.ruskcoder.wavemusic.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.ruskcoder.wavemusic.data.Song
import com.ruskcoder.wavemusic.data.Thumbnails
import com.ruskcoder.wavemusic.data.formatDuration
import com.ruskcoder.wavemusic.data.innertube.AlbumItem
import com.ruskcoder.wavemusic.data.innertube.ArtistItem
import com.ruskcoder.wavemusic.data.innertube.PlaylistItem
import com.ruskcoder.wavemusic.data.innertube.SongItem
import com.ruskcoder.wavemusic.data.innertube.YtItem
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors

/** What's loaded in the player, so any list can highlight it. */
@Immutable
data class NowPlaying(val videoId: String?, val isPlaying: Boolean, val loading: Boolean = false)

val LocalNowPlaying = staticCompositionLocalOf { NowPlaying(null, false) }

/** Every song's download state, so rows can mark the ones saved on the phone. */
val LocalDownloads = staticCompositionLocalOf<Map<String, com.ruskcoder.wavemusic.data.DownloadState>> { emptyMap() }

/** A song's art: square album art when known, otherwise the video frame. */
fun Song.artUrl(): String = thumbnailUrl ?: Thumbnails.url(videoId, small = true)

/** Pixel size song-row art is fetched at: enough for the 52dp slot, far lighter than 544px. */
private const val ROW_ART_PX = 160

/** A song's art at the small size its list row needs. */
fun Song.rowArtUrl(): String = thumbnailUrl?.let { com.ruskcoder.wavemusic.data.innertube.Thumbs.square(it, ROW_ART_PX) } ?: Thumbnails.url(videoId, small = true)

/**
 * An album, artist or playlist's art at [px]. Parsed thumbnails are the largest the server
 * lists (often 1000px+), far too heavy for a list row.
 */
fun YtItem.artUrl(px: Int = ROW_ART_PX): String? =
    if (this is SongItem) song.thumbnailUrl?.let { com.ruskcoder.wavemusic.data.innertube.Thumbs.square(it, px) } ?: Thumbnails.url(song.videoId, small = true)
    else thumbnail?.let { com.ruskcoder.wavemusic.data.innertube.Thumbs.square(it, px) }

/**
 * Fetches the row art of [songs] in list order, a few at a time, so it's on the phone before
 * the rows scroll into view. The first screenfuls go into memory too; the rest only to disk,
 * where they decode in a few ms. Already-cached art costs only a lookup.
 */
suspend fun prefetchRowArt(context: android.content.Context, songs: List<Song>) =
    prefetchArtUrls(context, songs.map { it.rowArtUrl() })

/** [prefetchRowArt] for mixed result lists (songs, albums, artists, playlists). */
suspend fun prefetchItemArt(context: android.content.Context, items: List<YtItem>) =
    prefetchArtUrls(context, items.mapNotNull { it.artUrl() })

private suspend fun prefetchArtUrls(context: android.content.Context, all: List<String>) {
    val loader = coil.Coil.imageLoader(context)
    val urls = all.distinct()
    kotlinx.coroutines.coroutineScope {
        val gate = kotlinx.coroutines.sync.Semaphore(6)
        urls.forEachIndexed { i, url ->
            gate.acquire()
            launch(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    val request = coil.request.ImageRequest.Builder(context)
                        .data(url)
                        .size(ROW_ART_PX)
                        .memoryCachePolicy(if (i < 40) coil.request.CachePolicy.ENABLED else coil.request.CachePolicy.DISABLED)
                        .build()
                    loader.execute(request)
                } finally {
                    gate.release()
                }
            }
        }
    }
}

@Composable
fun Artwork(url: String?, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(10.dp)) {
    val colors = LocalWaveColors.current
    AsyncImage(
        model = url,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .clip(shape)
            .background(colors.inset),
    )
}

/**
 * A song in a list. The current song gets a tinted rounded highlight, and its art a dark overlay
 * with white bouncing bars while playing (a white play icon while paused). With [index], a track
 * number replaces the art (album pages).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SongRow(
    song: Song,
    onClick: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
    index: Int? = null,
    subtitle: String? = null,
    swipeActions: Boolean = true,
    /** Overrides matching by video ID, for lists where one song can appear twice (the queue). */
    current: Boolean? = null,
    /** What the swipes do, where [song] can't go in the queue as it is (a Spotify row). */
    onPlayNext: (() -> Unit)? = null,
    onAddToQueue: (() -> Unit)? = null,
    /** Set, a swipe either way slides the row off and removes it (the queue) instead. */
    onSwipeRemove: (() -> Unit)? = null,
    /** After the menu button, moving with the row: the queue's drag handle. */
    trailing: (@Composable () -> Unit)? = null,
    /** In multi-select: whether this row is picked (a check over its art). Null outside it. */
    selected: Boolean? = null,
    /** Holding the row; null opens its menu. */
    onLongClick: (() -> Unit)? = null,
    /** The row's menu button; hidden in the queue's multi-select, where the drag handle takes its place. */
    showMore: Boolean = true,
) {
    val colors = LocalWaveColors.current
    val now = LocalNowPlaying.current
    val isCurrent = current ?: (now.videoId == song.videoId)
    val content: @Composable (Modifier) -> Unit = { m ->
        SongRowContent(song, onClick, onMore, m, index, subtitle, isCurrent, now, highlight = true, trailing = trailing, selected = selected, onLongClick = onLongClick, showMore = showMore)
    }
    if (!swipeActions) {
        content(modifier.padding(horizontal = RowOuterInset))
        return
    }
    // Picking songs, a sideways swipe does nothing. The row keeps its shape either way, so its
    // animations carry on into multi-select instead of starting over.
    val swipes = selected == null
    val app = com.ruskcoder.wavemusic.ui.nav.LocalApp.current
    // The current song's highlight is part of the row, so it moves with the row when swiped.
    if (onSwipeRemove != null) {
        SwipeActions(
            modifier = modifier.padding(horizontal = RowOuterInset),
            onSwipeLeft = onSwipeRemove,
            onSwipeRight = onSwipeRemove,
            leftAction = SwipeRemove,
            rightAction = SwipeRemove,
            dismiss = true,
            actionColor = RemoveColor,
            enabled = swipes,
        ) { rowModifier -> content(rowModifier) }
        return
    }
    SwipeActions(
        modifier = modifier.padding(horizontal = RowOuterInset),
        onSwipeLeft = { onPlayNext?.invoke() ?: app.playNext(listOf(song)) },
        onSwipeRight = { onAddToQueue?.invoke() ?: app.addToQueue(listOf(song)) },
        enabled = swipes,
    ) { rowModifier -> content(rowModifier) }
}

/** The playing song's dominant artwork colour (null with nothing playing), for swipe actions. */
val LocalPlayingArtColor = androidx.compose.runtime.compositionLocalOf<Color?> { null }

/** Behind a swiped row: the action's icon and label on the side the row uncovers. */
private val SwipeLeft = Icons.ListStart to "Play next"
private val SwipeRight = Icons.ListEnd to "Add to queue"
private val SwipeRemove = Icons.Trash to "Remove"
private val RemoveColor = Color(0xFFE5484D)

/**
 * Swipe a row left to play it next, right to add it to the queue. Behind the row the action
 * shows on the uncovered side; past the threshold it fills in and the phone ticks, and letting
 * go there runs it. The row always springs back.
 */
@Composable
private fun SwipeActions(
    modifier: Modifier,
    onSwipeLeft: () -> Unit,
    onSwipeRight: () -> Unit,
    highlight: Color = Color.Transparent,
    leftAction: Pair<Int, String> = SwipeLeft,
    rightAction: Pair<Int, String> = SwipeRight,
    /** Past the threshold, the row slides the rest of the way off before the action runs. */
    dismiss: Boolean = false,
    /** The strip's colour; null picks it from the background. */
    actionColor: Color? = null,
    /** Off, the row doesn't swipe (multi-select). */
    enabled: Boolean = true,
    content: @Composable (Modifier) -> Unit,
) {
    val colors = LocalWaveColors.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    val left by rememberUpdatedState(onSwipeLeft)
    val right by rememberUpdatedState(onSwipeRight)
    var width by remember { mutableIntStateOf(0) }
    val maxThreshold = with(LocalDensity.current) { 110.dp.toPx() }
    val threshold = if (width > 0) minOf(width * 0.28f, maxThreshold) else maxThreshold
    val x = offset.value
    val armed = kotlin.math.abs(x) >= threshold
    // The background's own colour right where this row sits (picked when the swipe starts), else
    // the page's art colour, else the app accent; the label and icon go black or white on it.
    val backdrop = LocalBackdropColors.current
    val fallback = LocalPageTint.current ?: LocalPlayingArtColor.current ?: colors.accent
    var coords by remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
    var picked by remember { mutableStateOf<Color?>(null) }
    fun pick() {
        val c = coords?.takeIf { it.isAttached } ?: return
        val centre = c.localToRoot(androidx.compose.ui.geometry.Offset(0f, c.size.height / 2f)).y
        picked = backdrop?.colorAt(centre)?.let { swipeTone(it, colors.isDark) }
    }
    val stripColor = actionColor ?: picked ?: fallback
    val onAction = if (stripColor.luminance() > 0.45f) Color.Black else Color.White
    // Fades in with the swipe, then fills in once it would trigger.
    val fill by androidx.compose.animation.core.animateFloatAsState(if (armed) 1f else 0f, label = "swipeFill")
    val reveal = (kotlin.math.abs(x) / threshold).coerceIn(0f, 1f)

    Box(
        modifier
            .fillMaxWidth()
            .background(highlight, RoundedCornerShape(RowRadius))
            .onSizeChanged { width = it.width }
            .onGloballyPositioned { coords = it }
            .pointerInput(threshold, enabled) {
                if (!enabled) return@pointerInput
                var wasArmed = false
                detectHorizontalDragGestures(
                    onDragStart = {
                        wasArmed = false
                        pick()
                    },
                    onDragEnd = {
                        val v = offset.value
                        val run = if (kotlin.math.abs(v) >= threshold) (if (v < 0) left else right) else null
                        if (run != null && dismiss) {
                            scope.launch {
                                // Off the edge, then gone: the list closes the gap.
                                offset.animateTo(
                                    if (v < 0) -width.toFloat() else width.toFloat(),
                                    androidx.compose.animation.core.tween(200, easing = androidx.compose.animation.core.FastOutLinearInEasing),
                                )
                                run()
                                // Still here (it couldn't be removed): come back.
                                kotlinx.coroutines.delay(400)
                                offset.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                            }
                        } else {
                            run?.invoke()
                            scope.launch { offset.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
                        }
                    },
                    onDragCancel = { scope.launch { offset.animateTo(0f) } },
                ) { change, amount ->
                    change.consume()
                    // Resist past the threshold so the row doesn't fly off.
                    val cur = offset.value
                    val resisted = if (kotlin.math.abs(cur) > threshold) amount * 0.35f else amount
                    val next = cur + resisted
                    scope.launch { offset.snapTo(next) }
                    val nowArmed = kotlin.math.abs(next) >= threshold
                    if (nowArmed != wasArmed) {
                        wasArmed = nowArmed
                        if (nowArmed) haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                    }
                }
            },
    ) {
        if (x != 0f) {
            val (icon, label) = if (x < 0) leftAction else rightAction
            val tint = androidx.compose.ui.graphics.lerp(colors.content.copy(alpha = 0.4f + 0.6f * reveal), onAction, fill)
            Row(
                Modifier
                    .matchParentSize()
                    // Everywhere but under the moved row, cut along the row's own rounded outline:
                    // the strip fills its corners too, so only the rounded row appears to move.
                    .drawWithContent {
                        val radius = RowRadius.toPx()
                        val rowShape = androidx.compose.ui.graphics.Path().apply {
                            addRoundRect(
                                androidx.compose.ui.geometry.RoundRect(
                                    left = offset.value,
                                    top = 0f,
                                    right = offset.value + size.width,
                                    bottom = size.height,
                                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius),
                                ),
                            )
                        }
                        clipPath(rowShape, clipOp = androidx.compose.ui.graphics.ClipOp.Difference) {
                            this@drawWithContent.drawContent()
                        }
                    }
                    .clip(RoundedCornerShape(RowRadius))
                    .background(stripColor.copy(alpha = 0.06f + 0.22f * reveal + 0.72f * fill))
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (x < 0) Arrangement.End else Arrangement.Start,
            ) {
                WaveIcon(icon, size = 20.dp, tint = tint)
                Spacer(Modifier.width(8.dp))
                Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = tint, maxLines = 1)
            }
        }
        content(
            Modifier
                .offset { IntOffset(offset.value.roundToInt(), 0) },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SongRowContent(
    song: Song,
    onClick: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier,
    index: Int?,
    subtitle: String?,
    isCurrent: Boolean,
    now: NowPlaying,
    highlight: Boolean,
    trailing: (@Composable () -> Unit)? = null,
    selected: Boolean? = null,
    onLongClick: (() -> Unit)? = null,
    showMore: Boolean = true,
) {
    val colors = LocalWaveColors.current
    val settings by com.ruskcoder.wavemusic.ui.nav.LocalApp.current.player.settings.collectAsState()
    // With the setting on, the playing song's title fades into the accent; off, every title stays plain.
    val accentTitles = settings.accentSongTitles && settings.accentMode != com.ruskcoder.wavemusic.data.AccentMode.None
    val download = LocalDownloads.current[song.videoId]
    val downloaded = download is com.ruskcoder.wavemusic.data.DownloadState.Done
    val downloading = download != null && !downloaded
    // The now-playing look (tint, art overlay, accent title) fades in and out with the song.
    val current by androidx.compose.animation.core.animateFloatAsState(
        if (isCurrent) 1f else 0f,
        androidx.compose.animation.core.tween(320),
        label = "currentRow",
    )
    // Multi-select fading in: the checkbox over the art, as the playing marks fade out.
    val picking by androidx.compose.animation.core.animateFloatAsState(
        if (selected != null) 1f else 0f,
        androidx.compose.animation.core.tween(260),
        label = "picking",
    )
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(RowRadius))
            .then(
                if (highlight) Modifier.drawBehind { if (current > 0f) drawRect(colors.accent.copy(alpha = 0.12f * current)) }
                else Modifier,
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick ?: onMore)
            // 13dp outside + 7dp inside: art starts at 20dp, in line with headers and buttons,
            // with the highlight the same 7dp from the art on the left as above and below.
            .padding(start = RowInset, top = RowInset, bottom = RowInset),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (index != null) {
            androidx.compose.animation.Crossfade(targetState = isCurrent && selected == null, animationSpec = androidx.compose.animation.core.tween(320), label = "currentIndex") { cur ->
            Box(Modifier.size(width = 36.dp, height = 48.dp), contentAlignment = Alignment.Center) {
                if (cur) {
                    if (now.loading) {
                        CircularProgressIndicator(color = colors.accent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    } else if (now.isPlaying) {
                        EqualizerBars(colors.accent, Modifier.size(18.dp))
                    } else {
                        WaveIcon(Icons.PlayFilled, size = 18.dp, tint = colors.accent)
                    }
                } else {
                    Text("$index", fontSize = 15.sp, color = colors.contentDim, textAlign = TextAlign.Center)
                }
            }
            }
        } else {
            Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                Artwork(song.rowArtUrl(), Modifier.fillMaxSize(), RoundedCornerShape(10.dp))
                // Picking songs, the checkbox takes the playing marks' place: one fades into the other.
                if (current > 0f && picking < 1f) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = current * (1f - picking) }
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.Black.copy(alpha = 0.5f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        // A spinner while the song is being found and buffered.
                        if (now.loading) {
                            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                        } else if (now.isPlaying) {
                            EqualizerBars(Color.White, Modifier.size(20.dp))
                        } else {
                            WaveIcon(Icons.PlayFilled, size = 20.dp, tint = Color.White)
                        }
                    }
                }
                SelectionMark(selected, picking)
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                song.title,
                fontSize = 16.sp,
                lineHeight = RowTitleLine.value.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (accentTitles) androidx.compose.ui.graphics.lerp(colors.content, colors.accent, current) else colors.content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // (saved icon) (explicit icon) 3:15 • artist
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (downloaded) {
                    WaveIcon(Icons.CircleCheck, size = 13.dp, tint = colors.contentDim)
                    Spacer(Modifier.width(5.dp))
                } else if (downloading) {
                    // Spins while the song is waiting or downloading; the check replaces it when done.
                    CircularProgressIndicator(color = colors.contentDim, strokeWidth = 1.5.dp, modifier = Modifier.size(11.dp))
                    Spacer(Modifier.width(6.dp))
                }
                if (song.explicit) {
                    WaveIcon(Icons.Explicit, size = 13.dp, tint = colors.contentDim)
                    Spacer(Modifier.width(5.dp))
                }
                Text(
                    subtitle ?: listOf(
                        song.durationSec.takeIf { it > 0 }?.let(::formatDuration),
                        song.artist.ifBlank { null },
                    ).filterNotNull().joinToString(" • "),
                    fontSize = 13.sp,
                    lineHeight = RowSubtitleLine.value.sp,
                    color = colors.contentDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (showMore) IconCircle(Icons.More, onClick = onMore, tint = colors.contentDim)
        trailing?.invoke()
    }
}

/**
 * Over a row's art in multi-select: a checkbox, the art dimmed under it, more so once picked.
 */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.SelectionMark(selected: Boolean?, picking: Float) {
    val picked by androidx.compose.animation.core.animateFloatAsState(if (selected == true) 1f else 0f, label = "picked")
    if (picking <= 0f) return
    Box(
        Modifier
            .matchParentSize()
            .clip(RoundedCornerShape(10.dp))
            // Every cover dims in multi-select, a little more once picked.
            .background(Color.Black.copy(alpha = 0.4f * picking + 0.2f * picked)),
        contentAlignment = Alignment.Center,
    ) {
        // Not clickable itself: the row's tap picks it.
        androidx.compose.material3.Checkbox(
            checked = selected == true,
            onCheckedChange = null,
            colors = selectionCheckboxColors(uncheckedColor = LocalWaveColors.current.accent),
            modifier = Modifier.graphicsLayer { alpha = picking },
        )
    }
}

/**
 * List row geometry. The highlight sits [RowInset] from the 52dp art on the left, top and bottom,
 * and its corners are the art's (10dp) plus that inset, so both curves share a centre.
 */
val RowInset = 7.dp
val RowOuterInset = 13.dp
val RowRadius = 17.dp

/** Line heights of a song row's title and subtitle: tight, so the two read as one block. */
internal val RowTitleLine = 20.dp
internal val RowSubtitleLine = 17.dp

/** An album, artist or playlist as a list row. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ItemRow(
    item: YtItem,
    onClick: () -> Unit,
    onMore: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /** False where holding the row picks it up to move instead of opening the menu. */
    longPressMenu: Boolean = true,
) {
    val colors = LocalWaveColors.current
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = RowOuterInset)
            .clip(RoundedCornerShape(RowRadius))
            .combinedClickable(onClick = onClick, onLongClick = onMore.takeIf { longPressMenu })
            .padding(start = RowInset, top = RowInset, bottom = RowInset, end = if (onMore == null) 14.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(item.artUrl(), Modifier.size(52.dp), if (item is ArtistItem) CircleShape else RoundedCornerShape(10.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, fontSize = 16.sp, lineHeight = RowTitleLine.value.sp, fontWeight = FontWeight.SemiBold, color = colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(itemSubtitle(item), fontSize = 13.sp, lineHeight = RowSubtitleLine.value.sp, color = colors.contentDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onMore != null) IconCircle(Icons.More, onClick = onMore, tint = colors.contentDim)
    }
}

fun itemSubtitle(item: YtItem): String = when (item) {
    is SongItem -> item.subtitle.ifBlank { item.song.artist }
    is AlbumItem -> item.subtitle.ifBlank { listOfNotNull(item.type, item.artists.joinToString(", ") { it.name }.ifBlank { null }, item.year).joinToString(" • ") }
    is ArtistItem -> item.subtitle.ifBlank { "Artist" }
    is PlaylistItem -> item.subtitle.ifBlank { "Playlist" }
}

/** A card in a carousel or grid: square art (round for artists, wide for videos) and two lines. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ItemCard(item: YtItem, onClick: () -> Unit, onLongClick: (() -> Unit)?, modifier: Modifier = Modifier, width: Dp = 152.dp) {
    val colors = LocalWaveColors.current
    val wide = item is SongItem && item.song.isVideo
    Column(
        modifier
            .width(if (wide) width * 1.45f else width)
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(6.dp),
        horizontalAlignment = if (item is ArtistItem) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Artwork(
            item.thumbnail,
            Modifier
                .fillMaxWidth()
                .aspectRatio(if (wide) 16f / 9f else 1f),
            if (item is ArtistItem) CircleShape else RoundedCornerShape(12.dp),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            item.title,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.content,
            maxLines = if (item is ArtistItem) 1 else 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = if (item is ArtistItem) TextAlign.Center else TextAlign.Start,
        )
        Text(
            itemSubtitle(item),
            fontSize = 12.sp,
            color = colors.contentDim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = if (item is ArtistItem) TextAlign.Center else TextAlign.Start,
        )
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, strapline: String? = null, onMore: (() -> Unit)? = null) {
    val colors = LocalWaveColors.current
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onMore != null) Modifier.clickable(onClick = onMore) else Modifier)
            .padding(start = 20.dp, end = 12.dp, top = 18.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            if (strapline != null) Text(strapline.uppercase(), fontSize = 11.sp, letterSpacing = 1.sp, color = colors.contentDim, maxLines = 1)
            Text(title, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onMore != null) WaveIcon(Icons.ChevronRight, size = 22.dp, tint = colors.contentDim)
    }
}

@Composable
fun IconCircle(icon: Int, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = LocalWaveColors.current.content, size: Dp = 44.dp, iconSize: Dp = 20.dp, background: Color = Color.Transparent, enabled: Boolean = true) {
    Box(
        modifier
            .size(size)
            .graphicsLayer { alpha = if (enabled) 1f else 0.5f }
            .clip(CircleShape)
            .background(background)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        WaveIcon(icon, size = iconSize, tint = tint)
    }
}

/** A pill button: the accent fill for the main action, glass film for the rest. */
@Composable
fun PillButton(text: String, icon: Int?, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = false, enabled: Boolean = true) {
    val colors = LocalWaveColors.current
    Row(
        modifier
            .height(48.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.5f }
            .clip(CircleShape)
            .background(if (primary) colors.accent else controlTint())
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            WaveIcon(icon, size = 18.dp, tint = if (primary) colors.onAccent else colors.content)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = if (primary) colors.onAccent else colors.content, maxLines = 1)
    }
}

/** A pulsing placeholder block for content that's still loading. */
@Composable
fun Modifier.skeleton(shape: Shape = RoundedCornerShape(6.dp)): Modifier {
    val colors = LocalWaveColors.current
    val pulse by rememberInfiniteTransition(label = "skeleton").animateFloat(
        initialValue = 0.5f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse",
    )
    val base = if (colors.isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.07f)
    return this
        .clip(shape)
        .background(base.copy(alpha = base.alpha * pulse))
}

/** Placeholder for a song row while a list loads: art, title and subtitle bars. */
@Composable
fun SkeletonSongRow(index: Boolean = false, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = RowOuterInset)
            .padding(start = RowInset, top = RowInset, bottom = RowInset),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (index) {
            Box(Modifier.size(width = 36.dp, height = 48.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(width = 14.dp, height = 14.dp).skeleton())
            }
        } else {
            Box(Modifier.size(52.dp).skeleton(RoundedCornerShape(10.dp)))
        }
        Spacer(Modifier.width(14.dp))
        // Same line boxes as SongRow's title and subtitle, with a bar centred in each.
        Column(Modifier.weight(1f)) {
            Box(Modifier.fillMaxWidth().height(RowTitleLine), contentAlignment = Alignment.CenterStart) {
                Box(Modifier.fillMaxWidth(0.62f).height(13.dp).skeleton())
            }
            Box(Modifier.fillMaxWidth().height(RowSubtitleLine), contentAlignment = Alignment.CenterStart) {
                Box(Modifier.fillMaxWidth(0.38f).height(10.dp).skeleton())
            }
        }
        // Stands in for the more button, so the row is as wide and tall as a real one.
        Spacer(Modifier.size(44.dp))
    }
}

/** A few skeleton rows (and optionally a section title) standing in for a loading list. */
@Composable
fun SkeletonList(rows: Int = 6, index: Boolean = false, header: Boolean = false) {
    Column(Modifier.fillMaxWidth()) {
        if (header) {
            Box(
                Modifier
                    .padding(start = 20.dp, top = 22.dp, bottom = 12.dp)
                    .size(width = 140.dp, height = 20.dp)
                    .skeleton(),
            )
        }
        repeat(rows) { SkeletonSongRow(index = index) }
    }
}

@Composable
fun LoadingState(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = LocalWaveColors.current.content, strokeWidth = 3.dp, modifier = Modifier.size(36.dp))
    }
}

@Composable
fun ErrorState(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalWaveColors.current
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Couldn't load this", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = colors.content)
        Spacer(Modifier.height(4.dp))
        Text(message, fontSize = 13.sp, color = colors.contentDim, textAlign = TextAlign.Center, maxLines = 3)
        Spacer(Modifier.height(16.dp))
        PillButton("Try again", null, onRetry)
    }
}

@Composable
fun EmptyState(title: String, detail: String? = null, modifier: Modifier = Modifier) {
    val colors = LocalWaveColors.current
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = colors.content, textAlign = TextAlign.Center)
        if (detail != null) {
            Spacer(Modifier.height(4.dp))
            Text(detail, fontSize = 13.sp, color = colors.contentDim, textAlign = TextAlign.Center)
        }
    }
}

/** Three rounded bars bouncing out of phase, bottom-aligned. */
@Composable
fun EqualizerBars(color: Color, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "eq")
    val bars = listOf(520, 380, 450).mapIndexed { i, period ->
        transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(period, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
                initialStartOffset = StartOffset(i * 140),
            ),
            label = "bar$i",
        )
    }
    Canvas(modifier) {
        val barWidth = size.width / 5f
        val gap = (size.width - barWidth * 3) / 2f
        bars.forEachIndexed { i, fraction ->
            val h = size.height * fraction.value
            drawRoundRect(
                color = color,
                topLeft = Offset(i * (barWidth + gap), size.height - h),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2f),
            )
        }
    }
}

/** Standard list padding: page top/bottom insets plus a little air. */
fun PaddingValues.withExtra(top: Dp = 0.dp, bottom: Dp = 0.dp) =
    PaddingValues(top = calculateTopPadding() + top, bottom = calculateBottomPadding() + bottom)
