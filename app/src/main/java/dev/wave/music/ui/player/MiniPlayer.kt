package dev.wave.music.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.delay
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.getValue
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.wave.music.data.Thumbnails
import dev.wave.music.data.innertube.Thumbs
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import dev.wave.music.ui.components.rememberArtRequest
import dev.wave.music.ui.components.artUrl
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.wave.music.ui.Status
import dev.wave.music.ui.UiState
import dev.wave.music.ui.components.WaveIcon
import dev.wave.music.ui.theme.LocalWaveColors

/** Text and scrim colours over the player's artwork backgrounds, per theme. */
internal data class OnArt(val content: Color, val dim: Color, val scrim: Color, val button: Color)

@Composable
internal fun onArtColors(): OnArt {
    val dark = LocalWaveColors.current.isDark
    val content = if (dark) Color.White else Color(0xFF0A0A0A)
    return OnArt(
        content = content,
        dim = content.copy(alpha = 0.7f),
        scrim = if (dark) Color.Black.copy(alpha = 0.42f) else Color.White.copy(alpha = 0.55f),
        button = content.copy(alpha = 0.14f),
    )
}

/**
 * Song art filling its box (cropped so the height fills), blurred by [blur], under a flat scrim.
 * Scaled up slightly so the blur doesn't pull in transparent edges.
 */
@Composable
internal fun BoxScope.ArtBackdrop(url: String?, blur: Dp, scrim: Color, fallback: String? = null, onError: () -> Unit = {}) {
    // The list's own copy of the art (already in memory) underneath, so the pill never shows
    // its empty colour while the larger picture loads.
    if (fallback != null && fallback != url) {
        AsyncImage(
            model = fallback,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize().graphicsLayer { scaleX = 1.08f; scaleY = 1.08f }.blur(blur),
        )
    }
    // Crossfades between songs instead of cutting.
    dev.wave.music.ui.components.CrossfadeImage(
        key = url,
        model = rememberArtRequest(url),
        onError = onError,
        modifier = Modifier.matchParentSize(),
        imageModifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = 1.08f
                scaleY = 1.08f
            }
            .blur(blur),
    )
    Box(
        Modifier
            .matchParentSize()
            .background(scrim),
    )
}

/**
 * Collapsed player: a pill backed by the blurred song art. Swipe left for the next song: it slides
 * in over the current one, which stays still and is hidden behind the incoming cover. Swipe right
 * for the previous: both songs slide together. Each carries its own buttons, and letting go past
 * a third of the way switches songs.
 */
@Composable
fun MiniPlayer(ui: UiState, onTogglePlay: () -> Unit, onNext: () -> Unit) {
    val on = onArtColors()
    val app = dev.wave.music.ui.nav.LocalApp.current
    val queue by app.player.queueState.collectAsStateWithLifecycle()
    val loop by app.player.loopMode.collectAsStateWithLifecycle()
    // Spinners only for a slow start: a preloaded song shows none.
    val loading = app.player.slowLoading.collectAsStateWithLifecycle().value
    val progress = if (ui.durationMs > 0) ui.positionMs.toFloat() / ui.durationMs else 0f
    val next = queue.songs.getOrNull(queue.index + 1)
        ?: queue.songs.firstOrNull()?.takeIf { loop == dev.wave.music.ui.LoopMode.All && queue.songs.size > 1 }
    val previous = queue.songs.getOrNull(queue.index - 1)


    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    // The song a finished swipe landed on, shown until the player reports it as current. The
    // queue and the now-playing state update a frame or more apart, and without this the strip
    // flashes the song after it in between.
    var arrived by remember { mutableStateOf<dev.wave.music.data.Song?>(null) }
    LaunchedEffect(ui.currentId) {
        offset.snapTo(0f)
        if (arrived?.videoId == ui.currentId) arrived = null
    }
    // In case the switch never lands (the song failed to start): fall back to what's playing.
    LaunchedEffect(arrived) {
        if (arrived != null) {
            delay(2_000)
            arrived = null
        }
    }
    val playing = arrived != null || ui.isPlaying
    val ended = arrived == null && ui.status == Status.Ended
    val shownArt = arrived?.let(::artOf) ?: ui.thumbnailUrl
    // The playing song's art as list rows load it (in memory already when it was tapped there).
    val shownFallback = (arrived ?: queue.songs.getOrNull(queue.index)?.takeIf { it.videoId == ui.currentId })?.artUrl()
    // Neighbours come from the queue, which may already have moved on while a swipe lands.
    val nextShown = next.takeIf { arrived == null }
    val previousShown = previous.takeIf { arrived == null }

    val gapPx = with(LocalDensity.current) { PillGap.toPx() }
    val inset = LocalWaveColors.current.inset

    // Cut to the current pill's outline: an incoming pill is only seen where it overlaps it.
    Box(
        Modifier
            .fillMaxSize()
            .clip(CircleShape),
    ) {
        var width by remember { mutableIntStateOf(1) }
        val nextNow by rememberUpdatedState(nextShown)
        val previousNow by rememberUpdatedState(previousShown)
        val skip by rememberUpdatedState(onNext)
        val index by rememberUpdatedState(queue.index)
        // How far a pill travels to take the current one's place.
        val step = { width + gapPx }
        Box(
            Modifier
                .fillMaxSize()
                .onSizeChanged { width = it.width.coerceAtLeast(1) }
                .pointerInput(Unit) {
                    val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
                    detectHorizontalDragGestures(
                        onDragStart = { tracker.resetTracking() },
                        onDragCancel = { scope.launch { offset.animateTo(0f, spring()) } },
                        onDragEnd = {
                            val v = tracker.calculateVelocity().x
                            val x = offset.value
                            // No bounce, starting from the finger's speed so the pill glides on.
                            val settle = spring<Float>(dampingRatio = 1f, stiffness = 340f, visibilityThreshold = 0.5f)
                            scope.launch {
                                val target = nextNow
                                val back = previousNow
                                when {
                                    x < 0 && target != null && (x < -width * 0.5f || (v < -1100f && x < -width * 0.12f)) -> {
                                        offset.animateTo(-step(), settle, initialVelocity = v * 0.6f)
                                        // The incoming pill now sits exactly where the current one
                                        // was; it becomes the current pill (same composition, so
                                        // its picture stays loaded) and the offset resets.
                                        arrived = target
                                        offset.snapTo(0f)
                                        skip()
                                    }
                                    x > 0 && back != null && (x > width * 0.5f || (v > 1100f && x > width * 0.12f)) -> {
                                        offset.animateTo(step(), settle, initialVelocity = v * 0.6f)
                                        arrived = back
                                        offset.snapTo(0f)
                                        app.player.playAt(index - 1)
                                    }
                                    else -> offset.animateTo(0f, settle, initialVelocity = v * 0.6f)
                                }
                            }
                        },
                    ) { change, amount ->
                        change.consume()
                        tracker.addPosition(change.uptimeMillis, change.position)
                        val cur = offset.value
                        // Nothing on that side: resist instead of sliding off.
                        val blocked = (cur + amount < 0 && nextNow == null) || (cur + amount > 0 && previousNow == null)
                        // Heavier than the finger, so a song change takes a deliberate flick
                        // (or a long pull), not a brush.
                        scope.launch { offset.snapTo(cur + amount * if (blocked) 0.25f else 0.6f) }
                    }
                },
        ) {
            val shown = arrived
            val currentKey = shown?.videoId ?: ui.currentId ?: "current"
            val x = offset.value
            val neighbour = if (x < 0) nextShown else if (x > 0) previousShown else null
            val forward = x < 0

            // One keyed call site for both pills, so the incoming one keeps its composition (and
            // loaded picture) when it becomes the current pill.
            val pills = buildList {
                add(currentKey to null)
                if (neighbour != null) add((if (neighbour.videoId == currentKey) "${neighbour.videoId}#next" else neighbour.videoId) to neighbour)
            }
            pills.forEach { (key, song) ->
                androidx.compose.runtime.key(key) {
                    val isCurrent = song == null
                    SongPill(
                        art = if (isCurrent) shownArt else artOf(song!!),
                        fallback = if (isCurrent) shownFallback else song!!.artUrl(),
                        inset = inset,
                        on = on,
                        // Forward: the next pill slides in over the current one, which stays
                        // still. Backward: the previous pill waits still underneath and the
                        // current one slides off to the right, uncovering it.
                        zIndex = if (isCurrent) 0f else if (forward) 1f else -1f,
                        offsetX = {
                            val o = offset.value
                            when {
                                isCurrent -> if (o < 0) 0f else o
                                o < 0 -> o + step()
                                else -> 0f
                            }
                        },
                    ) {
                        if (isCurrent) {
                            SongStrip(
                                art = shownArt,
                                fallback = shownFallback,
                                title = shown?.title ?: ui.title ?: "Loading…",
                                subtitle = shown?.artist ?: ui.artist ?: ui.status.label,
                                loading = shown == null && loading,
                                progress = if (shown == null) progress else 0f,
                                playing = playing,
                                ended = ended,
                                onTogglePlay = onTogglePlay,
                                onNext = onNext,
                                on = on,
                            )
                        } else {
                            // Its buttons ride in with it and take over once it lands; until then
                            // they're only a picture of what's coming, so they don't take taps.
                            SongStrip(
                                art = artOf(song!!),
                                fallback = song.artUrl(),
                                title = song.title,
                                subtitle = song.artist,
                                loading = false,
                                progress = 0f,
                                playing = true,
                                ended = false,
                                onTogglePlay = null,
                                onNext = null,
                                on = on,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Space between two pills while one swipes in. */
private val PillGap = 6.dp

/** One song's whole pill: its own blurred-art background, scrim and strip, moved as one. */
@Composable
private fun SongPill(
    art: String?,
    fallback: String?,
    inset: Color,
    on: OnArt,
    zIndex: Float,
    offsetX: () -> Float,
    content: @Composable () -> Unit,
) {
    Box(
        Modifier
            .then(Modifier.zIndex(zIndex))
            .fillMaxSize()
            .offset { IntOffset(offsetX().roundToInt(), 0) }
            .clip(CircleShape)
            .background(inset),
    ) {
        ArtBackdrop(art, blur = 24.dp, scrim = on.scrim, fallback = fallback)
        content()
    }
}

private fun artOf(song: dev.wave.music.data.Song): String =
    song.thumbnailUrl?.let { Thumbs.square(it, 226) } ?: Thumbnails.url(song.videoId, small = true)

/**
 * Round cover with a Material loading ring around it while the stream is found and buffered.
 * When it's ready the cover grows back out to fill the ring's space.
 */
@Composable
private fun SongArt(art: String?, fallback: String?, loading: Boolean, on: OnArt) {
    val artSize by animateDpAsState(
        targetValue = if (loading) 42.dp else 52.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "miniArt",
    )
    Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
        val shape = Modifier.size(artSize).clip(CircleShape).background(on.button)
        if (fallback != null && fallback != art) {
            AsyncImage(model = fallback, contentDescription = null, contentScale = ContentScale.Crop, modifier = shape)
        }
        AsyncImage(
            model = rememberArtRequest(art),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(artSize)
                .clip(CircleShape)
                // The empty colour only when there's no list copy showing underneath.
                .then(if (fallback == null || fallback == art) Modifier.background(on.button) else Modifier),
        )
        androidx.compose.animation.AnimatedVisibility(visible = loading, enter = fadeIn(), exit = fadeOut()) {
            CircularProgressIndicator(
                modifier = Modifier.size(52.dp),
                color = on.content,
                trackColor = on.content.copy(alpha = 0.15f),
                strokeWidth = 2.5.dp,
            )
        }
    }
}

/** Cover, title, artist and progress centred on the pill's height, then the song's buttons. */
@Composable
private fun SongStrip(
    art: String?,
    fallback: String?,
    title: String,
    subtitle: String,
    loading: Boolean,
    progress: Float,
    playing: Boolean,
    ended: Boolean,
    onTogglePlay: (() -> Unit)?,
    onNext: (() -> Unit)?,
    on: OnArt,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxSize().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        SongArt(art, fallback, loading, on)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Text(
                title,
                fontSize = 15.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = on.content,
                maxLines = 1,
                modifier = Modifier.basicMarquee(),
            )
            Text(
                subtitle,
                fontSize = 13.sp,
                lineHeight = 15.sp,
                color = on.dim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(5.dp))
            // Keeps its space while loading (the ring shows that), so the block doesn't jump.
            val barAlpha by animateFloatAsState(if (loading) 0f else 1f, label = "miniBar")
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp)
                    .height(2.5.dp)
                    .graphicsLayer { alpha = barAlpha },
                color = on.content.copy(alpha = 0.9f),
                trackColor = on.content.copy(alpha = 0.18f),
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }
        // The full player's icons, so both players match.
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .then(if (onTogglePlay != null) Modifier.clickable(onClick = onTogglePlay) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            PlayPauseIcon(isPlaying = playing, isEnded = ended, tint = on.content, size = 30.dp)
        }
        RoundIconButton(icon = dev.wave.music.R.drawable.immersive_skip_next, onClick = onNext, tint = on.content, iconSize = 28.dp)
    }
}

@Composable
private fun RoundIconButton(icon: Int, onClick: (() -> Unit)?, tint: Color, iconSize: Dp = 22.dp) {
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        WaveIcon(icon, size = iconSize, tint = tint)
    }
}
