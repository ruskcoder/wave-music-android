package com.ruskcoder.wavemusic.ui.player

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRouter2
import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ruskcoder.wavemusic.ui.nav.LocalApp
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.clickable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.ruskcoder.wavemusic.R
import com.ruskcoder.wavemusic.ui.PlayerViewModel
import com.ruskcoder.wavemusic.ui.Status
import com.ruskcoder.wavemusic.ui.UiState
import com.ruskcoder.wavemusic.ui.LoopMode
import com.ruskcoder.wavemusic.ui.menus.showSongMenu
import com.ruskcoder.wavemusic.ui.components.TrimLetterbox
import com.ruskcoder.wavemusic.ui.components.CrossfadeImage
import androidx.compose.ui.zIndex
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay

/*
 * Port of ArchiveTune's "Immersive Extended" player (PlayerDesignStyle.V8, rukamori/ArchiveTune,
 * GPL-3.0): V8PlayerBackdrop in ui/player/Player.kt, V8PlayerContent and its parts in
 * ui/player/PlayerComponents.kt, and the footer QueueCollapsedContentV8 in
 * ui/player/QueueComponents.kt. Layout, sizes, blur, scrims, fonts and icons are copied as-is;
 * only the data plumbing is Wave's. Settings use ArchiveTune's defaults (backdrop blur 60, codec
 * row in the footer hidden). Wave changes: no volume bar, the transport row is centred in its
 * space, and the footer has the device pill on the left, the lyrics pill on the right and a
 * queue chevron between them. Canvas (animated artwork) is not ported.
 */

internal val Foreground = Color.White
private val SecondaryForeground = Foreground.copy(alpha = 0.72f)

// ArchiveTune's preference defaults.
private const val BackdropBlurAmount = 60

/** ArchiveTune's QueuePeekHeight, the V8 footer height above the nav bar. */
private val FooterPeekHeight = 64.dp

/*
 * ArchiveTune's app font: a single static Poppins Regular file. Bold text is synthesised from
 * it and Medium renders as Regular, exactly as it does there, so this deliberately isn't a
 * multi-weight family.
 */
internal val AtFontFamily = com.ruskcoder.wavemusic.ui.theme.Lexend

// ArchiveTune's typography (ui/theme/Type.kt), the styles this screen uses.
internal val BodyLarge = TextStyle(
    fontFamily = AtFontFamily, fontWeight = FontWeight.Normal,
    fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.5.sp,
)
private val TitleLarge = TextStyle(
    fontFamily = AtFontFamily, fontWeight = FontWeight.Normal,
    fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = 0.sp,
)
private val TitleMedium = TextStyle(
    fontFamily = AtFontFamily, fontWeight = FontWeight.Medium,
    fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.15.sp,
)
internal val LabelMedium = TextStyle(
    fontFamily = AtFontFamily, fontWeight = FontWeight.Medium,
    fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.5.sp,
)
private val LabelSmall = TextStyle(
    fontFamily = AtFontFamily, fontWeight = FontWeight.Medium,
    fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.5.sp,
)

// ---- Backdrop ---------------------------------------------------------------------------------

/** ArchiveTune's V8PlayerBackdrop: the art full screen, blurred, scaled 1.16x at 66%, under 52% black. */
/** One song's picture in the backdrop. [alpha] is its own fade; a swipe toward it adds to it. */
private class BackdropLayer(val url: String) {
    val alpha = androidx.compose.animation.core.Animatable(0f)
    var loaded by mutableStateOf(false)
    var failed by mutableStateOf(false)
}

@Composable
fun BoxScope.FullPlayerBackground(ui: UiState) {
    var artFailed by remember(ui.artworkUrl) { mutableStateOf(false) }
    val url = if (artFailed) ui.thumbnailUrl else ui.artworkUrl
    val blurRadiusDp = 44.dp * (BackdropBlurAmount.toFloat() / 100f)
    val swipe = LocalArtSwipe.current

    // The song playing, plus the songs either side kept loaded (invisible), so a swipe or a skip
    // can fade one in at once instead of waiting for its picture to load.
    val layers = remember { androidx.compose.runtime.mutableStateListOf<BackdropLayer>() }
    /** The picture fully shown under any fade. */
    var shown by remember { mutableStateOf<String?>(null) }
    val wanted = listOfNotNull(url, swipe?.next, swipe?.previous).distinct()
    LaunchedEffect(wanted, shown) {
        wanted.forEach { u -> if (layers.none { it.url == u }) layers += BackdropLayer(u) }
        layers.removeAll { it.url !in wanted && it.url != shown && it.url != url }
    }

    // A swipe fades the song it's heading for in with the card. Written into the layer's own
    // alpha, so when the song changes the picture stays where the swipe left it. The playing and
    // fully shown pictures are left to the fade below.
    val currentUrl by androidx.compose.runtime.rememberUpdatedState(url)
    val shownUrl by androidx.compose.runtime.rememberUpdatedState(shown)
    if (swipe != null) {
        LaunchedEffect(swipe) {
            androidx.compose.runtime.snapshotFlow { Triple(swipe.target, swipe.progress, layers.toList()) }.collect { (target, progress, all) ->
                all.forEach { l ->
                    if (l.url == currentUrl || l.url == shownUrl || l.alpha.isRunning) return@forEach
                    val v = if (l.url == target) progress else 0f
                    if (l.alpha.value != v) l.alpha.snapTo(v)
                }
            }
        }
    }

    // A new song: fade its picture in from wherever a swipe left it, then drop the old one.
    LaunchedEffect(url) {
        val u = url ?: return@LaunchedEffect
        val layer = layers.firstOrNull { it.url == u } ?: BackdropLayer(u).also { layers += it }
        val start = layer.alpha.value
        androidx.compose.runtime.snapshotFlow { layer.loaded || layer.failed }.first { it }
        if (layer.failed) return@LaunchedEffect
        if (shown == null) {
            layer.alpha.snapTo(1f)
        } else {
            layer.alpha.animateTo(1f, androidx.compose.animation.core.tween((450 * (1f - start)).toInt().coerceAtLeast(120)))
        }
        shown = u
        layers.forEach { if (it !== layer) it.alpha.snapTo(0f) }
    }

    Box(
        modifier =
            Modifier
                .matchParentSize()
                .background(Color.Black),
    ) {
        // ArchiveTune uses RenderEffect blur on API 31+ and a bitmap blur below it. Wave's
        // minimum is 26; below 31 Modifier.blur is a no-op, so older phones get no blur.
        // The 66% is applied to the pictures as one group, not to each: two half-faded pictures
        // each at 66% would let less black through mid-fade, so the screen brightened during the
        // crossfade and snapped dark when the old one dropped.
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = 0.66f
                    compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
                },
        ) {
        layers.forEach { layer ->
            androidx.compose.runtime.key(layer.url) {
                val request = rememberArtworkRequest(layer.url)
                coil.compose.AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    onSuccess = { layer.loaded = true },
                    onError = {
                        layer.failed = true
                        if (layer.url == url && !artFailed) artFailed = true
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        // The shown picture at the bottom, the one fading in on top.
                        .zIndex(
                            when (layer.url) {
                                shown -> 0f
                                url -> 2f
                                else -> 1f
                            },
                        )
                        .then(if (blurRadiusDp > 0.dp) Modifier.blur(blurRadiusDp) else Modifier)
                        .graphicsLayer {
                            scaleX = 1.16f
                            scaleY = 1.16f
                            alpha = layer.alpha.value
                        },
                )
            }
        }
        }

        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.52f)),
        )
    }
}

/** ArchiveTune's artwork request has no crossfade. Wave's letterbox trim is kept for YouTube art. */
@Composable
internal fun rememberArtworkRequest(url: String?): ImageRequest? {
    val context = LocalContext.current
    return remember(context, url) {
        url
            ?.trim()
            ?.takeIf(String::isNotBlank)
            ?.let {
                ImageRequest.Builder(context)
                    .data(it)
                    .transformations(TrimLetterbox)
                    .build()
            }
    }
}

// ---- Content ----------------------------------------------------------------------------------

internal class V8Actions(
    val onMenuClick: () -> Unit,
    val onArtistClick: () -> Unit,
    val onPreviousClick: () -> Unit,
    val onNextClick: () -> Unit,
    val onPlayPauseClick: () -> Unit,
    val onSliderValueChange: (Long) -> Unit,
    val onSliderValueChangeFinished: () -> Unit,
    val onVideoToggle: () -> Unit,
    val onFullscreen: () -> Unit,
    val onSwipeNext: () -> Unit,
    val onSwipePrevious: () -> Unit,
)

internal class V8State(
    /** Music video: the header gets the video toggle. */
    val isVideo: Boolean,
    val videoOn: Boolean,
    val videoLoading: Boolean,
    /** Set while the video is showing inline (not while it's full screen). */
    val videoPlayer: androidx.media3.common.Player?,
    val videoAspect: Float,
    val title: String,
    val artists: String,
    val subtitle: String,
    val artworkUrl: String?,
    val isEnded: Boolean,
    val isPlaying: Boolean,
    val isLoading: Boolean,
    val canSkipPrevious: Boolean,
    val canSkipNext: Boolean,
    val sliderPosition: Long?,
    val position: Long,
    val duration: Long,
    val codecLabel: String?,
    /** The artwork card stack: this song on top, the queue's next songs under it. */
    val stackCurrent: StackCard,
    val stackPrevious: StackCard?,
    val stackNext: List<StackCard>,
    val stackController: ArtworkStackController,
)

/** Expanded player content. The sheet draws the background and handles dragging. */
@Composable
fun FullPlayer(ui: UiState, viewModel: PlayerViewModel, onCollapse: () -> Unit) {
    var sliderPosition by remember(ui.currentId) { mutableStateOf<Long?>(null) }
    var artFailed by remember(ui.artworkUrl) { mutableStateOf(false) }
    var lyricsOpen by remember { mutableStateOf(false) }
    val lyricsProgress by animateFloatAsState(
        targetValue = if (lyricsOpen) 1f else 0f,
        animationSpec = com.ruskcoder.wavemusic.ui.components.WaveMotion.sheet(),
        label = "lyrics",
    )
    // How far the lyrics page has been swiped down, 0..1. The page and the player crossfade on
    // open progress times (1 - this), so swiping the lyrics away reveals the player under it.
    var lyricsDragFraction by remember { mutableFloatStateOf(0f) }
    val lyricsVisibility = { lyricsProgress * (1f - lyricsDragFraction) }
    val playerHidden by remember { derivedStateOf { lyricsVisibility() >= 1f } }
    val context = LocalContext.current
    val app = com.ruskcoder.wavemusic.ui.nav.LocalApp.current

    val videoPlayer by viewModel.videoPlayer.collectAsStateWithLifecycle()
    val videoFullscreen by viewModel.videoFullscreen.collectAsStateWithLifecycle()
    val videoMode by viewModel.videoMode.collectAsStateWithLifecycle()
    val queue by viewModel.queueState.collectAsStateWithLifecycle()
    val loop by viewModel.loopMode.collectAsStateWithLifecycle()
    val shownArt = if (artFailed) ui.thumbnailUrl else ui.artworkUrl
    // Cards are keyed by queue position + song, so the next card is the same composition (with
    // its picture already loaded) once it becomes the song playing.
    val songs = queue.songs
    val index = queue.index.takeIf { it in songs.indices && songs[it].videoId == ui.currentId }
    val stackCurrent = StackCard(if (index != null) "$index:${ui.currentId}" else "solo:${ui.currentId}", shownArt)
    val stackPrevious = index?.let { i ->
        songs.getOrNull(i - 1)?.let { StackCard("${i - 1}:${it.videoId}", viewModel.artworkUrlFor(it), it.title, it.artist) }
    }
    val stackController = remember { ArtworkStackController() }
    val stackNext = if (index == null) {
        emptyList()
    } else {
        (1..2).mapNotNull { step ->
            val raw = index + step
            val pos = when {
                raw < songs.size -> raw
                loop == LoopMode.All -> raw % songs.size
                else -> return@mapNotNull null
            }
            if (pos == index) return@mapNotNull null
            StackCard("$pos:${songs[pos].videoId}", viewModel.artworkUrlFor(songs[pos]), songs[pos].title, songs[pos].artist)
        }
    }
    val state = V8State(
        isVideo = ui.isVideo,
        videoOn = videoMode,
        videoLoading = ui.videoLoading,
        // Only one surface may draw the video: the full-screen one wins.
        videoPlayer = videoPlayer.takeIf { !videoFullscreen },
        videoAspect = ui.videoAspect,
        title = ui.title.orEmpty(),
        artists = ui.artist.orEmpty(),
        subtitle = ui.queueName.orEmpty(),
        artworkUrl = if (artFailed) ui.thumbnailUrl else ui.artworkUrl,
        isEnded = ui.status == Status.Ended,
        isPlaying = ui.isPlaying,
        isLoading = viewModel.slowLoading.collectAsStateWithLifecycle().value,
        canSkipPrevious = true,
        canSkipNext = ui.hasNext,
        sliderPosition = sliderPosition,
        position = ui.positionMs,
        duration = ui.durationMs,
        // "OPUS · 160": the codec, then the bitrate in kbps when it's known.
        codecLabel = ui.codec?.let(::codecLabel)?.let { if (ui.kbps > 0) "$it · ${ui.kbps}" else it },
        stackCurrent = stackCurrent,
        stackPrevious = stackPrevious,
        stackNext = stackNext,
        stackController = stackController,
    )
    val actions = V8Actions(
        onMenuClick = {
            val queue = viewModel.queueState.value
            val song = queue.songs.getOrNull(queue.index)
                ?: ui.currentId?.let { com.ruskcoder.wavemusic.data.Song(it, ui.title.orEmpty(), ui.artist.orEmpty(), (ui.durationMs / 1000).toInt()) }
            song?.let { app.showSongMenu(it, inPlayer = true) }
        },
        onArtistClick = {
            val queue = viewModel.queueState.value
            val song = queue.songs.getOrNull(queue.index)
            val ref = song?.artists?.firstOrNull { it.id != null }
            if (ref?.id != null) {
                app.openArtist(ref.id)
            } else {
                // No artist id (e.g. a pasted video): find the artist by name.
                val name = song?.artists?.firstOrNull()?.name ?: ui.artist
                if (!name.isNullOrBlank()) app.openArtistByName(name)
            }
        },
        // The skip buttons throw the artwork card off, as a swipe does, so the backdrop, title
        // and artist crossfade with it. Previous only throws when it goes back a song:
        // more than 3 seconds into a song it just restarts it.
        onPreviousClick = {
            val thrown = viewModel.previousChangesSong() && stackController.throwPrevious?.invoke() == true
            if (!thrown) viewModel.skipPrevious()
        },
        onNextClick = { if (stackController.throwNext?.invoke() != true) viewModel.skipNext() },
        onPlayPauseClick = {
            if (ui.status == Status.Ended) {
                viewModel.seekTo(0f)
                if (!ui.isPlaying) viewModel.togglePause()
            } else {
                viewModel.togglePause()
            }
        },
        onSliderValueChange = { sliderPosition = it },
        onSliderValueChangeFinished = {
            val target = sliderPosition
            if (target != null && ui.durationMs > 0) {
                viewModel.seekTo((target.toFloat() / ui.durationMs).coerceIn(0f, 1f))
            }
            sliderPosition = null
        },
        onVideoToggle = viewModel::toggleVideo,
        onFullscreen = { viewModel.setVideoFullscreen(true) },
        onSwipeNext = viewModel::skipNext,
        onSwipePrevious = viewModel::playPrevious,
    )

    CompositionLocalProvider(
        LocalTextStyle provides BodyLarge,
        LocalContentColor provides Foreground,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            val navBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val queueCollapsedHeight = FooterPeekHeight + navBar
            val landscape = maxWidth > maxHeight
            val contentModifier =
                Modifier
                    .fillMaxSize()
                    .padding(bottom = queueCollapsedHeight)
                    .padding(top = statusBar)
            // The player fades out as the lyrics page comes in, and isn't composed at all while
            // the lyrics fully cover it, so its buttons can't be hit through them.
            if (!playerHidden) {
                // Under the lyrics the player is blurred rather than faded out: swiping the lyrics
                // away brings it back into focus as they go.
                Box(
                    // Swipe up anywhere on the player to pull the queue up with the finger.
                    Modifier.fillMaxSize().queueSwipe(LocalQueue.current).graphicsLayer {
                        val v = lyricsVisibility()
                        // Fades with the blur, so the lyrics' darker backdrop eases away too.
                        alpha = 1f - v
                        val radius = 32.dp.toPx() * v
                        renderEffect = if (radius > 0.5f && android.os.Build.VERSION.SDK_INT >= 31) {
                            androidx.compose.ui.graphics.BlurEffect(radius, radius, androidx.compose.ui.graphics.TileMode.Decal)
                        } else {
                            null
                        }
                    },
                ) {
                    if (landscape) {
                        V8LandscapeContent(state, actions, contentModifier)
                    } else {
                        V8PortraitContent(state, actions, contentModifier)
                    }
                    QueueCollapsedContentV8(
                        onExpandQueue = app::openQueue,
                        onShowLyrics = { lyricsOpen = true },
                        onDeviceClick = { openMediaOutputSwitcher(context) },
                        device = rememberOutputDevice(),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .height(queueCollapsedHeight)
                            .padding(bottom = navBar),
                    )
                }
            }
            if (lyricsOpen || lyricsProgress > 0f) {
                // Reset when the page leaves, so the next open starts fully visible.
                androidx.compose.runtime.DisposableEffect(Unit) { onDispose { lyricsDragFraction = 0f } }
                LyricsPage(
                    ui = ui,
                    state = state,
                    actions = actions,
                    progress = { lyricsProgress },
                    onDragFraction = { lyricsDragFraction = it },
                    onClose = { lyricsOpen = false },
                    // The lyrics page's menu leads with lyrics tools instead of the song's tiles.
                    onMenuClick = {
                        val q = viewModel.queueState.value
                        val song = q.songs.getOrNull(q.index)?.takeIf { it.videoId == ui.currentId }
                            ?: ui.currentId?.let { com.ruskcoder.wavemusic.data.Song(it, ui.title.orEmpty(), ui.artist.orEmpty(), (ui.durationMs / 1000).toInt(), thumbnailUrl = ui.thumbnailUrl) }
                        song?.let { app.showSongMenu(it, inPlayer = true, lyricsTools = true) }
                    },
                    onSeekTo = { ms ->
                        if (ui.durationMs > 0) viewModel.seekTo((ms.toFloat() / ui.durationMs).coerceIn(0f, 1f))
                    },
                )
            }
        }
    }
}

@Composable
private fun V8PortraitContent(
    state: V8State,
    actions: V8Actions,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val contentPadding = if (maxWidth < 380.dp) 22.dp else 24.dp
        val compactHeight = maxHeight < 760.dp
        val veryCompactHeight = maxHeight < 680.dp
        val headerTop = if (compactHeight) 6.dp else 14.dp
        val headerToArtwork =
            when {
                veryCompactHeight -> 10.dp
                compactHeight -> 14.dp
                else -> 28.dp
            }
        val artworkToMetadata =
            when {
                veryCompactHeight -> 12.dp
                compactHeight -> 16.dp
                else -> 28.dp
            }
        val controlsGap = if (compactHeight) 10.dp else 18.dp
        val progressToTransportGap = if (compactHeight) 8.dp else 18.dp
        val transportToVolumeGap = if (compactHeight) 8.dp else 18.dp
        val bottomGap = if (compactHeight) 8.dp else 16.dp
        // The volume bar is removed, but its space (gap + 30dp slider) is kept so the art and
        // text stay where they were; the transport row is centred in the freed area instead.
        val volumeControlsHeight = transportToVolumeGap + 30.dp
        val reservedControlsHeight =
            headerTop +
                56.dp +
                headerToArtwork +
                artworkToMetadata +
                58.dp +
                controlsGap +
                62.dp +
                progressToTransportGap +
                72.dp +
                volumeControlsHeight +
                bottomGap
        val maxArtworkSize =
            (maxWidth - contentPadding * 2)
                .coerceAtMost(if (compactHeight) 360.dp else 420.dp)
        val artworkSize =
            maxArtworkSize
                .coerceAtMost(maxHeight - reservedControlsHeight)
                .coerceAtLeast(0.dp)

        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = contentPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(headerTop))

            V8Header(title = "Now Playing", subtitle = state.subtitle, trailing = videoToggleFor(state, actions))

            Spacer(Modifier.height(headerToArtwork))
            Spacer(Modifier.weight(1f))

            V8Media(state = state, size = artworkSize, onFullscreen = actions.onFullscreen, onSwipeNext = actions.onSwipeNext, onSwipePrevious = actions.onSwipePrevious)

            Spacer(Modifier.height(artworkToMetadata))

            V8MetadataActions(state = state, actions = actions)

            Spacer(Modifier.height(controlsGap))

            V8PlaybackProgress(state = state, actions = actions)

            Box(
                Modifier
                    .fillMaxWidth()
                    .height(progressToTransportGap + 72.dp + volumeControlsHeight),
                contentAlignment = Alignment.Center,
            ) {
                V8TransportControls(state = state, actions = actions)
            }

            Spacer(Modifier.height(bottomGap))
        }
    }
}

@Composable
private fun V8LandscapeContent(
    state: V8State,
    actions: V8Actions,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val horizontalPadding = 16.dp
        val contentGap = 24.dp
        val artworkSize =
            (maxHeight - 16.dp)
                .coerceAtMost((maxWidth - horizontalPadding * 2 - contentGap) * 0.44f)
                .coerceAtLeast(0.dp)

        Row(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = horizontalPadding, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(contentGap),
        ) {
            V8Media(state = state, size = artworkSize, onFullscreen = actions.onFullscreen, onSwipeNext = actions.onSwipeNext, onSwipePrevious = actions.onSwipePrevious)

            LandscapePlayerControls(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                playbackContent = {
                    // The slider sits directly above the buttons; its time labels are overlaid on
                    // the top of the buttons area instead of taking a row of their own, which the
                    // landscape height can't spare.
                    V8PlaybackProgress(state = state, actions = actions, showInfoRow = false)
                    Box(modifier = Modifier.fillMaxWidth()) {
                        V8TransportControls(state = state, actions = actions)
                        V8TimeLabels(
                            state = state,
                            modifier = Modifier.align(Alignment.TopCenter).padding(top = 4.dp),
                        )
                    }
                },
            ) {
                V8Header(title = "Now Playing", subtitle = state.subtitle, trailing = videoToggleFor(state, actions))

                Spacer(Modifier.height(4.dp))

                V8MetadataActions(state = state, actions = actions, inlineCodec = true)
            }
        }
    }
}

/** ArchiveTune's LandscapePlayerControls. */
@Composable
private fun LandscapePlayerControls(
    playbackContent: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxSize()) {
        // Only scrollable when the text actually overflows; otherwise the scroll would swallow
        // a swipe down here instead of letting it close the player like everywhere else.
        val scrollState = rememberScrollState()
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState, enabled = scrollState.maxValue > 0),
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            content = content,
        )
        Column(modifier = Modifier.fillMaxWidth(), content = playbackContent)
    }
}

@Composable
private fun V8Header(
    title: String,
    subtitle: String,
    trailing: (@Composable () -> Unit)? = null,
) {
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        V8HeaderText(
            title = title,
            subtitle = subtitle,
            // Inset both sides equally so the text stays centred and clear of the button.
            modifier = if (trailing != null) Modifier.padding(horizontal = 52.dp) else Modifier,
        )
        if (trailing != null) {
            Box(Modifier.align(Alignment.CenterEnd)) { trailing() }
        }
    }
}

/** The header's top-right video toggle, for music videos only. */
private fun videoToggleFor(state: V8State, actions: V8Actions): (@Composable () -> Unit)? =
    if (!state.isVideo) {
        null
    } else {
        {
            V8VideoToggle(on = state.videoOn, loading = state.videoLoading, onClick = actions.onVideoToggle)
        }
    }

/** Filled when the video is on; a spinner while it loads. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun V8VideoToggle(on: Boolean, loading: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (on) Foreground else Foreground.copy(alpha = 0.16f),
        contentColor = if (on) Color.Black else Foreground,
        modifier = Modifier.size(44.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (loading) {
                CircularWavyProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    color = if (on) Color.Black else Foreground,
                )
            } else {
                Icon(
                    painter = painterResource(com.composables.icons.lucide.R.drawable.lucide_ic_tv_minimal_play),
                    contentDescription = if (on) "Show artwork" else "Show video",
                    tint = if (on) Color.Black else Foreground,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

@Composable
private fun V8HeaderText(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Text(
            text = title,
            style = TitleLarge,
            color = Foreground,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = subtitle,
            style = TitleMedium,
            color = SecondaryForeground,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .basicMarquee(),
        )
    }
}

/** The artwork, or the video in its place while the video is on. Tap the video for full screen. */
@Composable
private fun V8Media(
    state: V8State,
    size: Dp,
    onFullscreen: () -> Unit,
    onSwipeNext: () -> Unit,
    onSwipePrevious: () -> Unit,
) {
    val player = state.videoPlayer
    if (player == null) {
        ArtworkStack(
            current = state.stackCurrent,
            previous = state.stackPrevious,
            next = state.stackNext.firstOrNull(),
            controller = state.stackController,
            size = size,
            onNext = onSwipeNext,
            onPrevious = onSwipePrevious,
        )
        return
    }
    Box(
        modifier =
            Modifier
                .size(size)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black)
                .clickable(onClick = onFullscreen),
        contentAlignment = Alignment.Center,
    ) {
        InlineVideo(player = player, aspect = state.videoAspect)
        Surface(
            onClick = onFullscreen,
            shape = CircleShape,
            color = Color.Black.copy(alpha = 0.45f),
            contentColor = Color.White,
            modifier =
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
                    .size(40.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(R.drawable.immersive_fullscreen),
                    contentDescription = "Full screen",
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

@Composable
private fun V8Artwork(
    artworkUrl: String?,
    size: Dp,
) {
    val artworkRequest = rememberArtworkRequest(artworkUrl)
    Box(
        modifier =
            Modifier
                .size(size)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White.copy(alpha = 0.08f)),
    ) {
        CrossfadeImage(
            key = artworkUrl,
            model = artworkRequest,
            modifier = Modifier.fillMaxSize(),
            imageModifier = Modifier.fillMaxSize(),
        )
    }
}

/**
 * [current] with the song an artwork swipe is heading for ([target]) faded in over it, in step
 * with the card and the backdrop. [content] draws one line of text with the given fade modifier.
 */
@Composable
private fun SwipeCrossfade(
    current: String,
    target: String?,
    modifier: Modifier = Modifier,
    content: @Composable (text: String, fade: Modifier) -> Unit,
) {
    val swipe = LocalArtSwipe.current
    val fading = swipe != null && target != null && target != current
    // Keyed by text so each line keeps its own state (the marquee's scroll position) as it moves
    // between slots: when the swipe lands, the incoming line carries on rather than the old
    // line's marquee jumping onto the new text. A plain song change starts a fresh marquee.
    val lines = if (fading) listOf(current, target!!) else listOf(current)
    Box(modifier) {
        lines.forEach { text ->
            androidx.compose.runtime.key(text) {
                val isCurrent = text == current
                content(
                    text,
                    Modifier.graphicsLayer {
                        alpha = when {
                            !fading -> 1f
                            isCurrent -> 1f - swipe!!.progress
                            else -> swipe!!.progress
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun V8MetadataActions(
    state: V8State,
    actions: V8Actions,
    inlineCodec: Boolean = false,
) {
    val artistClick =
        Modifier.clickable(
            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
            indication = null,
            onClick = actions.onArtistClick,
        )
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val swipe = LocalArtSwipe.current
            SwipeCrossfade(current = state.title, target = swipe?.targetTitle) { text, fade ->
                Text(
                    text = text,
                    color = Foreground,
                    style = TitleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = fade.basicMarquee(),
                )
            }
            if (inlineCodec) {
                // Codec chip follows the artist name at exactly the artist line's height; the
                // name ellipsizes (no marquee) so the chip always stays visible.
                val lineHeight = with(LocalDensity.current) { TitleMedium.lineHeight.toDp() }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SwipeCrossfade(
                        current = state.artists,
                        target = swipe?.targetArtist,
                        modifier = Modifier.weight(1f, fill = false).then(artistClick),
                    ) { text, fade ->
                        Text(
                            text = text,
                            style = TitleMedium,
                            color = Foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = fade,
                        )
                    }
                    if (state.codecLabel != null) {
                        V8QualityChip(label = state.codecLabel, height = lineHeight)
                    }
                }
            } else {
                SwipeCrossfade(current = state.artists, target = swipe?.targetArtist, modifier = artistClick) { text, fade ->
                    Text(
                        text = text,
                        style = TitleMedium,
                        color = Foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = fade.basicMarquee(),
                    )
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            V8ActionButton(
                iconRes = R.drawable.immersive_more_vert,
                contentDescription = "More options",
                containerColor = Foreground.copy(alpha = 0.16f),
                iconSize = 24.dp,
                onClick = actions.onMenuClick,
            )
        }
    }
}

@Composable
private fun V8ActionButton(
    iconRes: Int,
    contentDescription: String,
    containerColor: Color,
    iconSize: Dp,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = containerColor,
        contentColor = Foreground,
        modifier = Modifier.size(48.dp),
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = contentDescription,
                tint = Foreground,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

@Composable
private fun V8PlaybackProgress(
    state: V8State,
    actions: V8Actions,
    showInfoRow: Boolean = true,
) {
    val safeDuration = if (state.duration <= 0L) 0f else state.duration.toFloat()
    val shownPosition = state.sliderPosition ?: state.position
    val safeValue = shownPosition.toFloat().coerceIn(0f, safeDuration.coerceAtLeast(0f))

    Column(modifier = Modifier.fillMaxWidth()) {
        V8FlatSlider(
            value = safeValue,
            valueRange = 0f..safeDuration.coerceAtLeast(0f),
            activeColor = Foreground.copy(alpha = 0.88f),
            inactiveColor = Foreground.copy(alpha = 0.32f),
            trackHeight = 9.dp,
            onValueChange = { actions.onSliderValueChange(it.toLong()) },
            onValueChangeFinished = actions.onSliderValueChangeFinished,
            enabled = safeDuration > 0f,
            modifier = Modifier.fillMaxWidth(),
        )

        if (showInfoRow) {
            // Fixed at the codec chip's height (4 + 16 + 4dp), so the row doesn't grow when the
            // chip appears once the stream resolves.
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .height(24.dp),
            ) {
                V8TimeLabels(state = state, modifier = Modifier.align(Alignment.Center))

                if (state.codecLabel != null) {
                    V8QualityChip(
                        label = state.codecLabel,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
            }
        }
    }
}

/** Elapsed time at the start, total duration at the end, spanning the full width. */
@Composable
private fun V8TimeLabels(
    state: V8State,
    modifier: Modifier = Modifier,
) {
    val shownPosition = state.sliderPosition ?: state.position
    Box(modifier = modifier.fillMaxWidth()) {
        Text(
            text = makeTimeString(shownPosition),
            style = LabelMedium,
            color = Foreground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.CenterStart),
        )
        Text(
            text = if (state.duration > 0L) makeTimeString(state.duration) else "",
            style = LabelMedium,
            color = Foreground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
    }
}

@Composable
private fun V8QualityChip(
    label: String,
    modifier: Modifier = Modifier,
    height: Dp? = null,
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = Foreground.copy(alpha = 0.1f),
        contentColor = Foreground,
        border = BorderStroke(width = 1.dp, color = Foreground.copy(alpha = 0.13f)),
        modifier = if (height != null) modifier.height(height) else modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier =
                if (height != null) {
                    Modifier.fillMaxHeight().padding(horizontal = 8.dp)
                } else {
                    Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                },
        ) {
            Icon(
                painter = painterResource(R.drawable.immersive_graphic_eq),
                contentDescription = null,
                tint = Foreground.copy(alpha = 0.72f),
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = label,
                style = LabelSmall,
                color = Foreground.copy(alpha = 0.72f),
                maxLines = 1,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun V8TransportControls(
    state: V8State,
    actions: V8Actions,
) {
    val haptic = LocalHapticFeedback.current

    Row(
        // Nudged down a little so the buttons sit centred in the space they're given.
        modifier = Modifier.fillMaxWidth().offset(y = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        V8TransportButton(
            forward = false,
            contentDescription = "Previous",
            enabled = state.canSkipPrevious,
            touchSize = 64.dp,
            iconSize = 44.dp,
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                actions.onPreviousClick()
            },
        )

        V8PlayButton(
            isLoading = state.isLoading,
            isEnded = state.isEnded,
            isPlaying = state.isPlaying,
            onClick = actions.onPlayPauseClick,
        )

        V8TransportButton(
            forward = true,
            contentDescription = "Next",
            enabled = state.canSkipNext,
            touchSize = 64.dp,
            iconSize = 44.dp,
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                actions.onNextClick()
            },
        )
    }
}

/** The play/pause button from V8TransportControls: 72dp touch target, 52dp icon, wavy spinner. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun V8PlayButton(
    isLoading: Boolean,
    isEnded: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    Surface(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onClick()
        },
        shape = CircleShape,
        color = Color.Transparent,
        contentColor = Foreground,
        modifier = Modifier.size(72.dp),
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            if (isLoading) {
                CircularWavyProgressIndicator(
                    modifier = Modifier.size(44.dp),
                    color = Foreground,
                )
            } else {
                PlayPauseIcon(isPlaying = isPlaying, isEnded = isEnded, tint = Foreground, size = 52.dp)
            }
        }
    }
}

@Composable
private fun V8TransportButton(
    forward: Boolean,
    contentDescription: String,
    enabled: Boolean,
    touchSize: Dp,
    iconSize: Dp,
    onClick: () -> Unit,
) {
    val nudge = rememberSkipNudge()
    Surface(
        onClick = { nudge.play(onClick) },
        enabled = enabled,
        shape = CircleShape,
        color = Color.Transparent,
        contentColor = Foreground,
        modifier = Modifier.size(touchSize).semantics { this.contentDescription = contentDescription },
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            SkipIcon(
                forward = forward,
                phase = nudge.phase,
                size = iconSize,
                tint = Foreground.copy(alpha = if (enabled) 1f else 0.4f),
            )
        }
    }
}

/** ArchiveTune's V8FlatSlider: a Material 3 slider with no thumb and its PlayerSliderTrack. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun V8FlatSlider(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    activeColor: Color,
    inactiveColor: Color,
    trackHeight: Dp,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val safeEnd = valueRange.endInclusive.coerceAtLeast(valueRange.start + 1f)
    val safeRange = valueRange.start..safeEnd
    val colors =
        SliderDefaults.colors(
            activeTrackColor = activeColor,
            activeTickColor = activeColor,
            thumbColor = Color.Transparent,
            inactiveTrackColor = inactiveColor,
        )
    val sliderState =
        rememberControlledSliderState(
            value = value.coerceIn(safeRange),
            valueRange = safeRange,
        )

    Slider(
        state = sliderState,
        onValueChange = { updated ->
            sliderState.value = updated
            onValueChange(updated)
        },
        onValueChangeFinished = onValueChangeFinished,
        enabled = enabled,
        colors = colors,
        thumb = { Spacer(modifier = Modifier.size(0.dp)) },
        track = { sliderState ->
            PlayerSliderTrack(
                sliderState = sliderState,
                colors = colors,
                trackHeight = trackHeight,
            )
        },
        modifier = modifier.height(30.dp),
    )
}

// ArchiveTune's ui/component/PlayerSlider.kt.

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun rememberControlledSliderState(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
): SliderState {
    val sliderState =
        remember(valueRange, steps) {
            SliderState(
                value = value.coerceIn(valueRange),
                steps = steps,
                trackRange = valueRange,
            )
        }
    LaunchedEffect(sliderState, value) {
        sliderState.value = value.coerceIn(valueRange)
    }
    return sliderState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerSliderTrack(
    sliderState: SliderState,
    modifier: Modifier = Modifier,
    colors: SliderColors = SliderDefaults.colors(),
    trackHeight: Dp = 10.dp,
) {
    val inactiveTrackColor = colors.inactiveTrackColor
    val activeTrackColor = colors.activeTrackColor
    val inactiveTickColor = colors.inactiveTickColor
    val activeTickColor = colors.activeTickColor
    val valueRange = sliderState.trackRange
    Canvas(
        modifier
            .fillMaxWidth()
            .height(trackHeight),
    ) {
        drawTrack(
            stepsToTickFractions(sliderState.steps),
            0f,
            calcFraction(
                valueRange.start,
                valueRange.endInclusive,
                sliderState.value.coerceIn(valueRange.start, valueRange.endInclusive),
            ),
            inactiveTrackColor,
            activeTrackColor,
            inactiveTickColor,
            activeTickColor,
            trackHeight,
        )
    }
}

private fun DrawScope.drawTrack(
    tickFractions: FloatArray,
    activeRangeStart: Float,
    activeRangeEnd: Float,
    inactiveTrackColor: Color,
    activeTrackColor: Color,
    inactiveTickColor: Color,
    activeTickColor: Color,
    trackHeight: Dp = 2.dp,
) {
    val isRtl = layoutDirection == LayoutDirection.Rtl
    val sliderLeft = Offset(0f, center.y)
    val sliderRight = Offset(size.width, center.y)
    val sliderStart = if (isRtl) sliderRight else sliderLeft
    val sliderEnd = if (isRtl) sliderLeft else sliderRight
    val tickSize = 2.0.dp.toPx()
    val trackStrokeWidth = trackHeight.toPx()
    drawLine(
        inactiveTrackColor,
        sliderStart,
        sliderEnd,
        trackStrokeWidth,
        StrokeCap.Round,
    )
    val sliderValueEnd =
        Offset(
            sliderStart.x +
                (sliderEnd.x - sliderStart.x) * activeRangeEnd,
            center.y,
        )
    val sliderValueStart =
        Offset(
            sliderStart.x +
                (sliderEnd.x - sliderStart.x) * activeRangeStart,
            center.y,
        )
    drawLine(
        activeTrackColor,
        sliderValueStart,
        sliderValueEnd,
        trackStrokeWidth,
        StrokeCap.Round,
    )
    for (tick in tickFractions) {
        val outsideFraction = tick > activeRangeEnd || tick < activeRangeStart
        drawCircle(
            color = if (outsideFraction) inactiveTickColor else activeTickColor,
            center = Offset(lerp(sliderStart, sliderEnd, tick).x, center.y),
            radius = tickSize / 2f,
        )
    }
}

private fun stepsToTickFractions(steps: Int): FloatArray =
    if (steps == 0) {
        floatArrayOf()
    } else {
        FloatArray(steps + 2) {
            it.toFloat() / (steps + 1)
        }
    }

private fun calcFraction(
    a: Float,
    b: Float,
    pos: Float,
) = (if (b - a == 0f) 0f else (pos - a) / (b - a)).coerceIn(0f, 1f)

// ---- Footer -----------------------------------------------------------------------------------

/**
 * Footer, after ArchiveTune's QueueCollapsedContentV8: the device pill on the left, a lyrics pill
 * of the same size on the right, and an up chevron centred between them. Swiping up anywhere in
 * the space between the pills (or tapping it) opens the queue.
 */
@Composable
private fun QueueCollapsedContentV8(
    onExpandQueue: () -> Unit,
    onShowLyrics: () -> Unit,
    onDeviceClick: () -> Unit,
    device: OutputDevice,
    modifier: Modifier = Modifier,
) {
    val queue = LocalQueue.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
    ) {
        LoopPill()

        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .queueSwipe(queue, onTap = onExpandQueue)
        ) {
            // Hidden while the queue is showing: the sheet draws it, morphing into its handle.
            ChevronGlyph(
                Modifier
                    .onGloballyPositioned { queue?.chevronCenter = it.boundsInRoot().center }
                    .graphicsLayer { alpha = if ((queue?.progress?.value ?: 0f) > 0f) 0f else 1f },
            )
        }

        FooterPill(icon = R.drawable.immersive_lyrics, label = "Lyrics", onClick = onShowLyrics)
    }
}

private val FooterPillWidth = 112.dp

/** Cycles No Loop (dim) → List → Single (the repeat-one icon). Same width as the lyrics pill. */
@Composable
private fun LoopPill() {
    val app = LocalApp.current
    val mode by app.player.loopMode.collectAsStateWithLifecycle()
    when (mode) {
        com.ruskcoder.wavemusic.ui.LoopMode.Off -> FooterPill(com.composables.icons.lucide.R.drawable.lucide_ic_repeat, "No Loop", onClick = app.player::cycleLoop, tint = Color.White.copy(alpha = 0.5f))
        com.ruskcoder.wavemusic.ui.LoopMode.All -> FooterPill(com.composables.icons.lucide.R.drawable.lucide_ic_repeat, "List", onClick = app.player::cycleLoop)
        com.ruskcoder.wavemusic.ui.LoopMode.One -> FooterPill(com.composables.icons.lucide.R.drawable.lucide_ic_repeat_1, "Single", onClick = app.player::cycleLoop)
    }
}

/** The device and lyrics pills: same width, icon size and text size. */
@Composable
internal fun FooterPill(icon: Int, label: String, onClick: () -> Unit, tint: Color = Color.White) {
    val textBackgroundColor = Color.White
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = textBackgroundColor.copy(alpha = 0.08f),
        contentColor = textBackgroundColor,
        modifier = Modifier.height(36.dp).width(FooterPillWidth),
    ) {
        // A change of icon or label (the loop pill cycling) crossfades; the pill itself stays.
        androidx.compose.animation.Crossfade(
            targetState = Triple(icon, label, tint),
            animationSpec = androidx.compose.animation.core.tween(220),
            label = "footerPill",
        ) { (i, l, t) ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
            ) {
                Icon(
                    painter = painterResource(i),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = t,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = l,
                    style = LabelMedium,
                    color = t,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }
    }
}

// ---- Output device (ArchiveTune's PlayerOutputDevice) -----------------------------------------

private enum class OutputDeviceType(val icon: Int, val isProduct: Boolean, val defaultName: String) {
    Bluetooth(R.drawable.immersive_device_bluetooth, isProduct = true, defaultName = "Bluetooth"),
    Usb(R.drawable.immersive_device_usb, isProduct = true, defaultName = "USB"),
    Headset(R.drawable.immersive_device_headphones, isProduct = false, defaultName = "Headset"),
    Hdmi(R.drawable.immersive_device_cable, isProduct = false, defaultName = "HDMI"),
    BuiltinSpeaker(R.drawable.immersive_device_speaker, isProduct = false, defaultName = "Speaker"),
    ;

    companion object {
        fun from(type: Int): OutputDeviceType? =
            when (type) {
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                AudioDeviceInfo.TYPE_BLE_HEADSET,
                AudioDeviceInfo.TYPE_BLE_SPEAKER,
                AudioDeviceInfo.TYPE_HEARING_AID,
                -> Bluetooth

                AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_USB_DEVICE,
                AudioDeviceInfo.TYPE_USB_ACCESSORY,
                -> Usb

                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                -> Headset

                AudioDeviceInfo.TYPE_HDMI,
                AudioDeviceInfo.TYPE_HDMI_ARC,
                AudioDeviceInfo.TYPE_HDMI_EARC,
                -> Hdmi

                else -> null
            }
    }
}

private data class OutputDevice(val type: OutputDeviceType, val name: String)

@Composable
private fun rememberOutputDevice(): OutputDevice {
    val context = LocalContext.current
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var device by remember { mutableStateOf(currentOutput(audio)) }
    LaunchedEffect(Unit) {
        while (true) {
            device = currentOutput(audio)
            delay(1500)
        }
    }
    return device
}

/** The routed output, in ArchiveTune's priority: external devices first, then the speaker. */
private fun currentOutput(audio: AudioManager): OutputDevice {
    val outputs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
    val order = listOf(
        OutputDeviceType.Bluetooth,
        OutputDeviceType.Usb,
        OutputDeviceType.Headset,
        OutputDeviceType.Hdmi,
    )
    for (type in order) {
        val info = outputs.firstOrNull { OutputDeviceType.from(it.type) == type } ?: continue
        val name = if (type.isProduct) info.productName?.toString()?.ifBlank { null } else null
        return OutputDevice(type, name ?: type.defaultName)
    }
    return OutputDevice(OutputDeviceType.BuiltinSpeaker, OutputDeviceType.BuiltinSpeaker.defaultName)
}

/** ArchiveTune's system output switcher, minus the MIUI/OneUI special cases. */
private fun openMediaOutputSwitcher(context: Context) {
    if (Build.VERSION.SDK_INT >= 34) {
        runCatching { MediaRouter2.getInstance(context).showSystemOutputSwitcher() }
        return
    }
    val intent = if (Build.VERSION.SDK_INT >= 31) {
        Intent().apply {
            action = "com.android.systemui.action.LAUNCH_MEDIA_OUTPUT_DIALOG"
            setPackage("com.android.systemui")
            putExtra("package_name", context.packageName)
        }
    } else {
        Intent().apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
            action = "com.android.settings.panel.action.MEDIA_OUTPUT"
            putExtra("com.android.settings.panel.extra.PACKAGE_NAME", context.packageName)
        }
    }
    runCatching {
        if (Build.VERSION.SDK_INT >= 31) context.sendBroadcast(intent) else context.startActivity(intent)
    }
}

// ---- Formatting -------------------------------------------------------------------------------

/** ArchiveTune's FormatEntity.codecLabel, applied to Wave's codec name. */
private fun codecLabel(codec: String): String {
    val raw = codec.uppercase()
    return when {
        raw.contains("FLAC") || raw.contains("ALAC") -> "Lossless"
        raw.contains("OPUS") -> "OPUS"
        raw.contains("AAC") || raw.contains("MP4A") || raw.contains("M4A") -> "AAC"
        raw.contains("VORBIS") -> "VORBIS"
        else -> raw
    }
}

/** ArchiveTune's makeTimeString (utils/StringUtils.kt), duration branch. */
internal fun makeTimeString(duration: Long): String {
    if (duration < 0) return ""
    var sec = duration / 1000
    val day = sec / 86400
    sec %= 86400
    val hour = sec / 3600
    sec %= 3600
    val minute = sec / 60
    sec %= 60
    return when {
        day > 0 -> "%dd %dh %dm %ds".format(day, hour, minute, sec)
        hour > 0 -> "%dh %dm %ds".format(hour, minute, sec)
        minute > 0 -> "%d:%02d".format(minute, sec)
        else -> "%d:%02d".format(0, sec)
    }
}

/**
 * Swiping up opens the queue sheet, which follows the finger and settles open or shut; downward
 * swipes are left alone so they still collapse the player. With [onTap], a plain tap opens it too.
 */
@Composable
private fun Modifier.queueSwipe(queue: QueueController?, onTap: (() -> Unit)? = null): Modifier {
    val app = LocalApp.current
    val openQueue by androidx.compose.runtime.rememberUpdatedState(app::openQueue)
    val tap by androidx.compose.runtime.rememberUpdatedState(onTap)
    return this.pointerInput(queue) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var opened = false
                            var start = 0f
                            val slop = awaitVerticalTouchSlopOrCancellation(down.id) { change, over ->
                                // Only upward swipes are ours; downward ones still collapse the player.
                                if (over < 0) {
                                    change.consume()
                                    opened = true
                                    start = over
                                }
                            }
                            if (slop != null && opened && queue != null) {
                                // The sheet follows the finger, then settles open or shut.
                                // Seed with the touch-down too: a quick flick may only send one
                                // move past the slop before lifting, which alone reads as 0 px/s.
                                val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
                                tracker.addPosition(down.uptimeMillis, down.position)
                                tracker.addPosition(slop.uptimeMillis, slop.position)
                                queue.dragBy(-start)
                                var lastPos = slop.position
                                var lastTime = slop.uptimeMillis
                                verticalDrag(slop.id) { change ->
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    val dy = change.position.y - change.previousPosition.y
                                    queue.dragBy(-dy)
                                    lastPos = change.position
                                    lastTime = change.uptimeMillis
                                    change.consume()
                                }
                                // A short, quick swipe up is a flick even when the tracker has too
                                // few samples to see its speed: open on that too.
                                val rise = down.position.y - lastPos.y
                                val quick = lastTime - down.uptimeMillis < 300 && rise > 24.dp.toPx()
                                queue.settle(if (quick) maxOf(-tracker.calculateVelocity().y, 2000f) else -tracker.calculateVelocity().y)
                            } else if (slop != null && opened) {
                                openQueue()
                                verticalDrag(slop.id) { it.consume() }
                            } else if (slop == null) {
                                // A tap (no drag at all) opens the queue too.
                                val up = currentEvent.changes.firstOrNull { it.id == down.id }
                                if (up != null && !up.pressed && !up.isConsumed) tap?.invoke()
                            }
                        }
    }
}
