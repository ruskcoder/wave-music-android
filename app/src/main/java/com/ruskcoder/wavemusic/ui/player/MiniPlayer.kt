package com.ruskcoder.wavemusic.ui.player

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
import androidx.compose.runtime.SideEffect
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
import com.ruskcoder.wavemusic.data.Thumbnails
import com.ruskcoder.wavemusic.data.MiniRounding
import com.ruskcoder.wavemusic.data.innertube.Thumbs
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import com.ruskcoder.wavemusic.ui.components.rememberArtRequest
import com.ruskcoder.wavemusic.ui.components.artUrl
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
import com.ruskcoder.wavemusic.ui.Status
import com.ruskcoder.wavemusic.ui.UiState
import com.ruskcoder.wavemusic.ui.components.WaveIcon
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors
import androidx.compose.ui.graphics.toArgb

/** The mini player's outline for a [MiniRounding]: a full pill, or a softly rounded card. */
internal fun miniShape(rounding: MiniRounding): androidx.compose.ui.graphics.Shape =
    if (rounding == MiniRounding.Full) CircleShape else androidx.compose.foundation.shape.RoundedCornerShape(MiniSlightRadius)

/** The cover's outline inside it: round in a pill, a rounded square (concentric) in a card. */
private fun miniArtShape(rounding: MiniRounding): androidx.compose.ui.graphics.Shape =
    if (rounding == MiniRounding.Full) CircleShape else androidx.compose.foundation.shape.RoundedCornerShape(MiniSlightRadius - 6.dp)

/** Corner radius of the mini player with slight rounding. */
val MiniSlightRadius = 18.dp

/** The corner radius [PlayerSheet] gives the collapsed player. */
fun miniCornerRadius(rounding: MiniRounding): Dp =
    if (rounding == MiniRounding.Full) MiniPlayerHeight / 2 else MiniSlightRadius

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
internal fun BoxScope.ArtBackdrop(url: String?, blur: Dp, scrim: Color, fallback: String? = null, onError: () -> Unit = {}, zoom: Float = 1.08f) {
    // The list's own copy of the art (already in memory) underneath, so the pill never shows
    // its empty colour while the larger picture loads.
    if (fallback != null && fallback != url) {
        AsyncImage(
            model = fallback,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize().graphicsLayer { scaleX = zoom; scaleY = zoom }.blur(blur),
        )
    }
    // Crossfades between songs instead of cutting.
    com.ruskcoder.wavemusic.ui.components.CrossfadeImage(
        key = url,
        model = rememberArtRequest(url),
        onError = onError,
        modifier = Modifier.matchParentSize(),
        imageModifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = zoom
                scaleY = zoom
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
    val app = com.ruskcoder.wavemusic.ui.nav.LocalApp.current
    val appSettings by app.player.settings.collectAsStateWithLifecycle()
    val shape = miniShape(appSettings.miniRounding)
    val artShape = miniArtShape(appSettings.miniRounding)
    val showProgress = appSettings.miniProgress
    val pillBackground = pillBackground(ui, appSettings)
    val queue by app.player.queueState.collectAsStateWithLifecycle()
    val loop by app.player.loopMode.collectAsStateWithLifecycle()
    // Spinners only for a slow start: a preloaded song shows none.
    val loading = app.player.slowLoading.collectAsStateWithLifecycle().value
    val progress = if (ui.durationMs > 0) ui.positionMs.toFloat() / ui.durationMs else 0f
    val next = queue.songs.getOrNull(queue.index + 1)
        ?: queue.songs.firstOrNull()?.takeIf { loop == com.ruskcoder.wavemusic.ui.LoopMode.All && queue.songs.size > 1 }
    val previous = queue.songs.getOrNull(queue.index - 1)


    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    // The song a finished swipe landed on, shown until the player reports it as current. The
    // queue and the now-playing state update a frame or more apart, and without this the strip
    // flashes the song after it in between.
    var arrived by remember { mutableStateOf<com.ruskcoder.wavemusic.data.Song?>(null) }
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
    // Shared by whichever pill is current (and the one fading out), so a press that changes the
    // song doesn't restart the icon's slide.
    val skipNudge = rememberSkipNudge()

    // What the current pill showed last frame, and which pills were swiping in beside it. When
    // the song changes some other way than a finished swipe (the skip button, the song ending,
    // a pick elsewhere), the old pill stays on top as it was and fades out over the new one.
    val currentKey = arrived?.videoId ?: ui.currentId ?: "current"
    val snap = PillSnap(
        key = currentKey,
        art = shownArt,
        fallback = shownFallback,
        title = arrived?.title ?: ui.title ?: "Loading…",
        subtitle = arrived?.artist ?: ui.artist ?: ui.status.label,
        loading = arrived == null && loading,
        progress = if (arrived == null) progress else 0f,
        playing = playing,
        ended = ended,
    )
    val lastSnap = remember { arrayOfNulls<PillSnap>(1) }
    val lastNeighbour = remember { arrayOfNulls<String>(1) }
    val ghost = remember(currentKey) {
        lastSnap[0]?.takeIf { it.key != currentKey && lastNeighbour[0] != currentKey }
    }
    val ghostAlpha = remember(currentKey) { Animatable(1f) }
    var ghostShown by remember(currentKey) { mutableStateOf(true) }
    LaunchedEffect(ghost) {
        if (ghost != null) {
            ghostAlpha.animateTo(0f, androidx.compose.animation.core.tween(380))
            ghostShown = false
        }
    }

    // Cut to the current pill's outline: an incoming pill is only seen where it overlaps it.
    Box(
        Modifier
            .fillMaxSize()
            .clip(shape),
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
                                    x < 0 && target != null && (x < -width * 0.5f || (v < -650f && x < -width * 0.12f)) -> {
                                        offset.animateTo(-step(), settle, initialVelocity = v * 0.6f)
                                        // The incoming pill now sits exactly where the current one
                                        // was; it becomes the current pill (same composition, so
                                        // its picture stays loaded) and the offset resets.
                                        arrived = target
                                        offset.snapTo(0f)
                                        skip()
                                    }
                                    x > 0 && back != null && (x > width * 0.5f || (v > 650f && x > width * 0.12f)) -> {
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
                        // Tracks the finger 1:1 when there's a song on that side.
                        scope.launch { offset.snapTo(cur + amount * if (blocked) 0.25f else 1f) }
                    }
                },
        ) {
            val x = offset.value
            val neighbour = if (x < 0) nextShown else if (x > 0) previousShown else null
            val forward = x < 0
            val neighbourKey = neighbour?.let { if (it.videoId == currentKey) "${it.videoId}#next" else it.videoId }
            // The fading pill keeps its key (and so its loaded pictures); dropped if a swiped-in
            // neighbour happens to be that same song.
            val fading = ghost?.takeIf { ghostShown && it.key != neighbourKey }

            // One keyed call site for every pill, so the incoming one keeps its composition (and
            // loaded picture) when it becomes the current pill, and the outgoing one keeps its
            // while it fades.
            val pills = buildList<Triple<String, com.ruskcoder.wavemusic.data.Song?, PillSnap?>> {
                add(Triple(currentKey, null, snap))
                if (neighbour != null) add(Triple(neighbourKey!!, neighbour, null))
                if (fading != null) add(Triple(fading.key, null, fading))
            }
            SideEffect {
                lastSnap[0] = snap
                lastNeighbour[0] = neighbourKey
            }
            pills.forEach { (key, song, still) ->
                androidx.compose.runtime.key(key) {
                    val isCurrent = song == null
                    val isGhost = still != null && still !== snap
                    SongPill(
                        art = if (isCurrent) still!!.art else artOf(song!!),
                        fallback = if (isCurrent) still!!.fallback else song!!.artUrl(),
                        inset = inset,
                        on = on,
                        shape = shape,
                        background = pillBackground,
                        // Forward: the next pill slides in over the current one, which stays
                        // still. Backward: the previous pill waits still underneath and the
                        // current one slides off to the right, uncovering it. A fading pill sits
                        // on top of the current one and moves with it.
                        zIndex = if (isGhost) 0.5f else if (isCurrent) 0f else if (forward) 1f else -1f,
                        alpha = if (isGhost) ({ ghostAlpha.value }) else ({ 1f }),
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
                            val s = still!!
                            SongStrip(
                                art = s.art,
                                fallback = s.fallback,
                                title = s.title,
                                subtitle = s.subtitle,
                                loading = s.loading,
                                progress = s.progress,
                                playing = s.playing,
                                ended = s.ended,
                                // The fading pill is only a picture of what was there.
                                onTogglePlay = if (isGhost) null else onTogglePlay,
                                // Its skip button is drawn above every pill instead (below).
                                onNext = null,
                                skipPhase = null,
                                on = on,
                                artShape = artShape,
                                showProgress = showProgress,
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
                                skipPhase = { 0f },
                                on = on,
                                artShape = artShape,
                                showProgress = showProgress,
                            )
                        }
                    }
                }
            }
            // The current song's skip button, kept out of the pills so it never fades with a
            // song change: it moves with the current pill, above the one fading out but under a
            // next pill swiping in over it.
            Box(
                Modifier
                    .zIndex(0.75f)
                    .align(Alignment.CenterEnd)
                    .offset { IntOffset(offset.value.let { if (it < 0) 0f else it }.roundToInt(), 0) }
                    .padding(end = 6.dp)
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable { skipNudge.play(onNext) },
                contentAlignment = Alignment.Center,
            ) {
                SkipIcon(forward = true, phase = skipNudge.phase, size = 28.dp, tint = on.content)
            }
        }
    }
}

/** What fills a pill behind its strip: [style], and the playing song's colours for the gradient. */
internal data class PillBackground(
    val style: com.ruskcoder.wavemusic.data.BackgroundStyle = com.ruskcoder.wavemusic.data.BackgroundStyle.Artwork,
    val seed: Int? = null,
    val dark: Int? = null,
    val light: Int? = null,
    val points: List<Int> = emptyList(),
    /** Scrim strength (0.42 is the usual), blur 0 to 1 (of 60dp), zoom, and gradient stages. */
    val tint: Float = 0.42f,
    val blur: Float = 0.4f,
    val zoom: Float = 1.08f,
    val stages: Int = 3,
)

/** The mini player's background as set in Appearance settings. */
internal fun pillBackground(ui: UiState, s: com.ruskcoder.wavemusic.data.SpeedSettings, style: com.ruskcoder.wavemusic.data.BackgroundStyle = s.miniBackground) =
    PillBackground(
        style = style,
        seed = ui.artSeed,
        dark = ui.artTintDark,
        light = ui.artTintLight,
        points = ui.artPoints,
        tint = (if (style == com.ruskcoder.wavemusic.data.BackgroundStyle.Colors) s.miniColorsTint else s.miniArtTint) / 100f,
        blur = s.miniArtBlur / 100f,
        zoom = s.miniArtZoom / 100f,
        stages = s.miniColorsStages,
    )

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
    alpha: () -> Float = { 1f },
    shape: androidx.compose.ui.graphics.Shape = CircleShape,
    background: PillBackground = PillBackground(),
    content: @Composable () -> Unit,
) {
    Box(
        Modifier
            .then(Modifier.zIndex(zIndex))
            .fillMaxSize()
            .offset { IntOffset(offsetX().roundToInt(), 0) }
            .graphicsLayer { this.alpha = alpha() }
            .clip(shape)
            .background(inset),
    ) {
        when (background.style) {
            // The scrim's strength follows the tint setting, from its usual 0.42.
            com.ruskcoder.wavemusic.data.BackgroundStyle.Artwork -> ArtBackdrop(
                art,
                blur = 60.dp * background.blur,
                scrim = on.scrim.copy(alpha = (on.scrim.alpha * background.tint / 0.42f).coerceIn(0f, 1f)),
                fallback = fallback,
                zoom = background.zoom,
            )
            com.ruskcoder.wavemusic.data.BackgroundStyle.Colors -> {
                com.ruskcoder.wavemusic.ui.shell.ColorsLayer(background.seed, background.dark, background.light, background.stages, background.points)
                Box(Modifier.matchParentSize().background(on.scrim.copy(alpha = (on.scrim.alpha * background.tint / 0.42f).coerceIn(0f, 1f))))
            }
            // The plain fill underneath is all.
            com.ruskcoder.wavemusic.data.BackgroundStyle.Solid, com.ruskcoder.wavemusic.data.BackgroundStyle.Accent -> Unit
        }
        content()
    }
}

private fun artOf(song: com.ruskcoder.wavemusic.data.Song): String =
    song.thumbnailUrl?.let { Thumbs.square(it, 226) } ?: Thumbnails.url(song.videoId, small = true)

/**
 * Round cover with a Material loading ring around it while the stream is found and buffered.
 * When it's ready the cover grows back out to fill the ring's space.
 */
@Composable
private fun SongArt(art: String?, fallback: String?, loading: Boolean, on: OnArt, artShape: androidx.compose.ui.graphics.Shape = CircleShape) {
    val artSize by animateDpAsState(
        targetValue = if (loading) 42.dp else 52.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "miniArt",
    )
    Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
        val shape = Modifier.size(artSize).clip(artShape).background(on.button)
        if (fallback != null && fallback != art) {
            AsyncImage(model = fallback, contentDescription = null, contentScale = ContentScale.Crop, modifier = shape)
        }
        AsyncImage(
            model = rememberArtRequest(art),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(artSize)
                .clip(artShape)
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

/**
 * The theme's accent for the mini player's matched parts, or null to keep [OnArt.content] (the
 * accent is None, or still white/black with no song colour to follow).
 */
@Composable
private fun miniAccent(): Color? {
    val settings by com.ruskcoder.wavemusic.ui.nav.LocalApp.current.player.settings.collectAsStateWithLifecycle()
    if (settings.accentMode == com.ruskcoder.wavemusic.data.AccentMode.None) return null
    // Whether there's a colour comes from where the accent is going, so a fade between two hues
    // (which can pass through grey) doesn't flip it to plain white midway.
    val target = com.ruskcoder.wavemusic.ui.theme.LocalAccentTarget.current ?: return null
    val hsl = FloatArray(3).also { androidx.core.graphics.ColorUtils.colorToHSL(target.toArgb(), it) }
    return LocalWaveColors.current.accent.takeIf { hsl[1] >= 0.05f }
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
    /** Null leaves the skip button's space empty (it's drawn over the strip instead). */
    skipPhase: (() -> Float)?,
    on: OnArt,
    modifier: Modifier = Modifier,
    artShape: androidx.compose.ui.graphics.Shape = CircleShape,
    showProgress: Boolean = true,
) {
    val settings by com.ruskcoder.wavemusic.ui.nav.LocalApp.current.player.settings.collectAsStateWithLifecycle()
    val accent = miniAccent()
    val titleColor = accent?.takeIf { settings.miniAccentTitle } ?: on.content
    val barColor = accent?.takeIf { settings.miniAccentProgress } ?: on.content.copy(alpha = 0.9f)
    val playColor = accent?.takeIf { settings.miniAccentPlay } ?: on.content
    Row(modifier.fillMaxSize().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        SongArt(art, fallback, loading, on, artShape)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Text(
                title,
                fontSize = 15.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = titleColor,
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
            // Without the bar, the title and artist sit centred on their own.
            if (showProgress) {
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
                color = barColor,
                trackColor = on.content.copy(alpha = 0.18f),
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
            }
        }
        // The full player's icons, so both players match.
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .then(if (onTogglePlay != null) Modifier.clickable(onClick = onTogglePlay) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            PlayPauseIcon(isPlaying = playing, isEnded = ended, tint = playColor, size = 30.dp)
        }
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .then(if (onNext != null) Modifier.clickable(onClick = onNext) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            if (skipPhase != null) SkipIcon(forward = true, phase = skipPhase, size = 28.dp, tint = on.content)
        }
    }
}

/** Everything the current pill shows, kept so it can be drawn unchanged while it fades out. */
private data class PillSnap(
    val key: String,
    val art: String?,
    val fallback: String?,
    val title: String,
    val subtitle: String,
    val loading: Boolean,
    val progress: Float,
    val playing: Boolean,
    val ended: Boolean,
)

/**
 * Appearance settings' live preview of the mini player: the playing song's pill, drawn with
 * [rounding] and [showProgress] before they're applied. Nothing in it responds to taps.
 */
@Composable
internal fun MiniPlayerPreview(
    ui: UiState,
    rounding: MiniRounding,
    showProgress: Boolean,
    background: com.ruskcoder.wavemusic.data.BackgroundStyle,
    modifier: Modifier = Modifier,
) {
    val on = onArtColors()
    val inset = LocalWaveColors.current.inset
    val shape = miniShape(rounding)
    val progress = if (ui.durationMs > 0) ui.positionMs.toFloat() / ui.durationMs else 0.38f
    Box(modifier.fillMaxWidth().height(MiniPlayerHeight).clip(shape)) {
        SongPill(
            art = ui.thumbnailUrl,
            fallback = null,
            inset = inset,
            on = on,
            zIndex = 0f,
            offsetX = { 0f },
            shape = shape,
            background = pillBackground(ui, com.ruskcoder.wavemusic.ui.nav.LocalApp.current.player.settings.collectAsStateWithLifecycle().value, background),
        ) {
            SongStrip(
                art = ui.thumbnailUrl,
                fallback = null,
                title = ui.title ?: "Song title",
                subtitle = ui.artist ?: "Artist",
                loading = false,
                progress = progress,
                playing = ui.currentId == null || ui.isPlaying,
                ended = false,
                onTogglePlay = null,
                onNext = null,
                skipPhase = { 0f },
                on = on,
                artShape = miniArtShape(rounding),
                showProgress = showProgress,
            )
        }
    }
}
