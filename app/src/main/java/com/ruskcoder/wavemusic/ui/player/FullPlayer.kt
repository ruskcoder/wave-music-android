package com.ruskcoder.wavemusic.ui.player

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRouter2
import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.requiredSize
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
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import com.ruskcoder.wavemusic.ui.menus.showSleepTimer
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.layout.layout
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
import com.ruskcoder.wavemusic.data.PlayerSliderStyle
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

/**
 * The accent for the player, and a dark ink to put on it: the accent's hue, kept light for the
 * dark player in either theme. Null to stay white (the accent is None, or there's no colour to
 * follow yet). The seek bar and play button follow it with [seekBarAccent] and [playButtonAccent].
 */
@Composable
internal fun playerAccent(): Pair<Color, Color>? {
    val settings by LocalApp.current.player.settings.collectAsStateWithLifecycle()
    if (settings.accentMode == com.ruskcoder.wavemusic.data.AccentMode.None) return null
    // Built from where the accent is going and faded here, so a change of song fades smoothly
    // (the theme's own mid-fade accent can go grey between two hues, which read as no colour).
    val target = com.ruskcoder.wavemusic.ui.theme.LocalAccentTarget.current
    val tones = target?.let { accent ->
        val hsl = FloatArray(3).also { androidx.core.graphics.ColorUtils.colorToHSL(accent.toArgb(), it) }
        if (hsl[1] < 0.05f) return@let null
        val s = hsl[1].coerceAtMost(0.85f)
        fun tone(l: Float) = Color(androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(hsl[0], s, l)))
        tone(0.74f) to tone(0.12f)
    } ?: (Foreground to Color.Black)
    val light by androidx.compose.animation.animateColorAsState(tones.first, androidx.compose.animation.core.tween(450), label = "playerAccent")
    val ink by androidx.compose.animation.animateColorAsState(tones.second, androidx.compose.animation.core.tween(450), label = "playerAccentInk")
    return light to ink
}

/** [playerAccent] for the play button: only while its "Match with accent color" is on. */
@Composable
internal fun playButtonAccent(): Pair<Color, Color>? {
    val settings by LocalApp.current.player.settings.collectAsStateWithLifecycle()
    return if (settings.playerMatchAccent) playerAccent() else null
}
/** [playerAccent] for the player's seek bar: only while its "Match with accent color" is on. */
@Composable
internal fun seekBarAccent(): Color? {
    val settings by LocalApp.current.player.settings.collectAsStateWithLifecycle()
    return if (settings.playerSliderAccent) playerAccent()?.first else null
}
private val SecondaryForeground = Foreground.copy(alpha = 0.72f)

// ArchiveTune's preference defaults.
private const val BackdropBlurAmount = 60

/** ArchiveTune's QueuePeekHeight, the V8 footer height above the nav bar. */
private val FooterPeekHeight = 64.dp

/** From the top of the bottom bar to the top of its 36dp pills. */
private val FooterPillInset = (FooterPeekHeight - 36.dp) / 2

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

/** The full player's background as set in Appearance settings. */
@Composable
fun BoxScope.FullPlayerBackground(ui: UiState, settings: com.ruskcoder.wavemusic.data.SpeedSettings) =
    FullPlayerBackground(
        ui = ui,
        style = settings.playerBackground,
        artTint = settings.playerArtTint / 100f,
        colorsTint = settings.playerColorsTint / 100f,
        zoom = settings.playerArtZoom / 100f,
        blur = settings.playerArtBlur / 100f,
        stages = settings.playerColorsStages,
    )

@Composable
fun BoxScope.FullPlayerBackground(
    ui: UiState,
    style: com.ruskcoder.wavemusic.data.BackgroundStyle = com.ruskcoder.wavemusic.data.BackgroundStyle.Artwork,
    /** Black over the blurred art and over the colours (0 to 1), and the art's zoom. */
    artTint: Float = 0.52f,
    colorsTint: Float = 0.42f,
    zoom: Float = 1.16f,
    /** The blur, 0 to 1 of the most, and the gradient's number of colour patches. */
    blur: Float = BackdropBlurAmount / 100f,
    stages: Int = 3,
) {
    // The art's colours drifting, or a plain dark fill, instead of the blurred art.
    if (style != com.ruskcoder.wavemusic.data.BackgroundStyle.Artwork) {
        Box(Modifier.matchParentSize().background(if (style == com.ruskcoder.wavemusic.data.BackgroundStyle.Solid) PlainPlayerColor else Color.Black)) {
            if (style == com.ruskcoder.wavemusic.data.BackgroundStyle.Colors) {
                com.ruskcoder.wavemusic.ui.shell.ColorsLayer(ui.artSeed, ui.artTintDark, ui.artTintLight, stages, ui.artPoints)
                Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = colorsTint)))
            }
        }
        return
    }
    var artFailed by remember(ui.artworkUrl) { mutableStateOf(false) }
    val url = if (artFailed) ui.thumbnailUrl else ui.artworkUrl
    // 60% (the default) is 26dp; the scale steepens toward 100% for a much heavier blur.
    val blurRadiusDp = 26.4.dp * (blur / 0.6f) * (blur / 0.6f)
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
                    // At the default tint (52%) the art is at 66%; less tint lets more of it
                    // through, up to all of it at 0%.
                    alpha = (1f - 0.654f * artTint).coerceIn(0.3f, 1f)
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
                            scaleX = zoom
                            scaleY = zoom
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
                    .background(Color.Black.copy(alpha = artTint)),
        )
    }
}

/** The full player's plain background. */
private val PlainPlayerColor = Color(0xFF111114)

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
    /** How far the song is loaded, for the seek bar's buffered track. */
    val buffered: Long,
    val duration: Long,
    val codecLabel: String?,
    /** The seek bar's look and line thickness (dp), from Appearance settings. */
    val sliderStyle: PlayerSliderStyle = PlayerSliderStyle.Flat,
    val sliderThickness: Int = PlayerSliderStyle.Flat.defaultThickness,
    /** "Now Playing" and the playlist name above the art; swiping the art to change song. */
    val showHeader: Boolean = true,
    val artSwipe: Boolean = true,
    val playButton: com.ruskcoder.wavemusic.data.PlayButtonStyle = com.ruskcoder.wavemusic.data.PlayButtonStyle.Icon,
    val doubleTapLike: Boolean = false,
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
    val appSettings by viewModel.settings.collectAsStateWithLifecycle()
    val shownArt = if (artFailed) ui.thumbnailUrl else ui.artworkUrl
    // Cards are keyed by song (and which copy of it, for a song queued twice), not position, so
    // the next card is the same composition (with its picture already loaded) once it becomes the
    // song playing, and moving songs around in the queue doesn't redraw the artwork.
    val songs = queue.songs
    fun cardKey(pos: Int): String {
        val id = songs[pos].videoId
        var n = 0
        for (i in 0..pos) if (songs[i].videoId == id) n++
        return "$id#$n"
    }
    val index = queue.index.takeIf { it in songs.indices && songs[it].videoId == ui.currentId }
    val stackCurrent = StackCard(if (index != null) cardKey(index) else "solo:${ui.currentId}", shownArt)
    val stackPrevious = index?.let { i ->
        songs.getOrNull(i - 1)?.let { StackCard(cardKey(i - 1), viewModel.artworkUrlFor(it), it.title, it.artist) }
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
            StackCard(cardKey(pos), viewModel.artworkUrlFor(songs[pos]), songs[pos].title, songs[pos].artist)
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
        buffered = ui.bufferedMs,
        duration = ui.durationMs,
        // "OPUS · 160": the codec, then the bitrate in kbps when it's known.
        codecLabel = ui.codec?.let(::codecLabel)?.let { if (ui.kbps > 0) "$it · ${ui.kbps}" else it }
            ?.takeIf { appSettings.showQualityBadge },
        stackCurrent = stackCurrent,
        stackPrevious = stackPrevious,
        stackNext = stackNext,
        stackController = stackController,
        sliderStyle = appSettings.playerSlider,
        sliderThickness = appSettings.playerSliderThickness,
        showHeader = appSettings.playerHeader,
        artSwipe = appSettings.artSwipe,
        playButton = appSettings.playButton,
        doubleTapLike = appSettings.doubleTapLike,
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

    val heartFlight = remember { HeartFlight() }
    // A double tap on the art likes the song (never unlikes it).
    heartFlight.onLike = {
        val q = viewModel.queueState.value
        val song = q.songs.getOrNull(q.index)?.takeIf { it.videoId == ui.currentId }
        if (song != null && !app.wave.likes.isLiked(song.videoId)) app.toggleLike(song)
    }
    CompositionLocalProvider(
        LocalTextStyle provides BodyLarge,
        LocalContentColor provides Foreground,
        LocalHeartFlight provides heartFlight,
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
                        buttons = appSettings.footerButtons.takeIf { appSettings.footerThree },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .height(queueCollapsedHeight)
                            .padding(bottom = navBar),
                    )
                    HeartBursts(heartFlight)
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
                    style = appSettings.lyricsStyle(),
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
                (if (state.showHeader) 56.dp else 0.dp) +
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
        // As wide as the text and buttons under it when there's room. The space kept under
        // the transport row (where the volume bar was) is lent to the art to get there.
        val heightLimited = maxHeight - reservedControlsHeight
        val artworkSize =
            maxArtworkSize
                .coerceAtMost(heightLimited + volumeControlsHeight)
                .coerceAtLeast(0.dp)
        val borrowed = (artworkSize - heightLimited).coerceAtLeast(0.dp)

        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = contentPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // All the room above the art, from under the status bar down to the art's top edge,
            // with the header centred in it: the same gap above it as below.
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                if (state.showHeader) {
                    // Sits 4dp above the true middle.
                    Box(Modifier.padding(bottom = 8.dp)) {
                        V8Header(title = "Now Playing", subtitle = state.subtitle, trailing = videoToggleFor(state, actions))
                    }
                } else {
                    // The video toggle still has a place, on its own.
                    videoToggleFor(state, actions)?.let { toggle ->
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) { toggle() }
                    }
                }
            }

            V8Media(state = state, size = artworkSize, onFullscreen = actions.onFullscreen, onSwipeNext = actions.onSwipeNext, onSwipePrevious = actions.onSwipePrevious)

            Spacer(Modifier.height(artworkToMetadata))

            V8MetadataActions(state = state, actions = actions)

            Spacer(Modifier.height(controlsGap))

            V8PlaybackProgress(state = state, actions = actions)

            Box(
                Modifier
                    .fillMaxWidth()
                    .height(progressToTransportGap + 72.dp + volumeControlsHeight - borrowed),
                contentAlignment = Alignment.Center,
            ) {
                // Centred between the bottom of the quality badge and the top of the bottom
                // bar's buttons (the gap under this box plus the bar's inset above its pills).
                V8TransportControls(
                    state = state,
                    actions = actions,
                    modifier = Modifier.offset(y = (bottomGap + FooterPillInset) / 2),
                )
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
                if (state.showHeader) {
                    V8Header(title = "Now Playing", subtitle = state.subtitle, trailing = videoToggleFor(state, actions))

                    Spacer(Modifier.height(4.dp))
                }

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
        // The font's extra leading trimmed off the top line and the bottom one, so the block is
        // just the text and centres by what you see.
        Text(
            text = title,
            style = TitleMedium.copy(lineHeightStyle = HeaderTrim(top = true)),
            color = SecondaryForeground,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = subtitle,
            style = TitleLarge.copy(lineHeightStyle = HeaderTrim(top = false)),
            color = Foreground,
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

private fun HeaderTrim(top: Boolean) = androidx.compose.ui.text.style.LineHeightStyle(
    alignment = androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
    trim = if (top) androidx.compose.ui.text.style.LineHeightStyle.Trim.FirstLineTop else androidx.compose.ui.text.style.LineHeightStyle.Trim.LastLineBottom,
)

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
            swipeEnabled = state.artSwipe,
            onDoubleTap = LocalHeartFlight.current?.takeIf { state.doubleTapLike }?.let { flight -> flight::launch },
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
            verticalArrangement = Arrangement.spacedBy(1.dp),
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
            val flight = LocalHeartFlight.current
            // Where a double-tap heart flies to when there's no like button in the bottom bar.
            Box(
                if (flight != null) Modifier.onGloballyPositioned { flight.menuCenter = it.boundsInRoot().center } else Modifier,
            ) {
                V8ActionButton(
                    iconRes = R.drawable.immersive_more_vert,
                    contentDescription = "More options",
                    containerColor = Foreground.copy(alpha = 0.16f),
                    iconSize = 22.dp,
                    onClick = actions.onMenuClick,
                )
            }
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
    // No 48dp touch-target padding: it would inset the circle, and its right edge has to line
    // up with the content edge (the same inset as the title on the left).
    CompositionLocalProvider(androidx.compose.material3.LocalMinimumInteractiveComponentSize provides 0.dp) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = containerColor,
            contentColor = Foreground,
            modifier = Modifier.size(40.dp),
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
    val safeBuffered = state.buffered.toFloat().coerceIn(0f, safeDuration.coerceAtLeast(0f))

    Column(modifier = Modifier.fillMaxWidth()) {
        V8FlatSlider(
            value = safeValue,
            valueRange = 0f..safeDuration.coerceAtLeast(0f),
            activeColor = seekBarAccent() ?: Foreground,
            inactiveColor = Foreground.copy(alpha = 0.2f),
            bufferedValue = safeBuffered,
            // Drawn over the unplayed track: together they come to about 0.3 alpha.
            bufferedColor = Foreground.copy(alpha = 0.12f),
            trackHeight = state.sliderThickness.dp,
            style = state.sliderStyle,
            playing = state.isPlaying,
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
                        .padding(top = 6.dp)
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
internal fun V8QualityChip(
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
    modifier: Modifier = Modifier.offset(y = 4.dp),
) {
    val haptic = LocalHapticFeedback.current

    Row(
        // Nudged down a little so the buttons sit centred in the space they're given.
        modifier = Modifier.fillMaxWidth().then(modifier),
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
            style = state.playButton,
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

/**
 * The play/pause button from V8TransportControls, in the style picked in Appearance settings:
 *  - Icon: just the icon, 72dp touch target, 52dp icon.
 *  - Filled: an 80dp filled button, a circle when paused that eases into a rounded square
 *    while playing.
 *  - Icon + text: a wide filled button reading Play (fully rounded) or Pause (rounded corners),
 *    the same width either way.
 * A wavy spinner stands in for the icon while the song loads.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun V8PlayButton(
    isLoading: Boolean,
    isEnded: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    style: com.ruskcoder.wavemusic.data.PlayButtonStyle = com.ruskcoder.wavemusic.data.PlayButtonStyle.Icon,
    /** Take the accent colour; null follows the player's "Match with accent color". */
    matchAccent: Boolean? = null,
) {
    val haptic = LocalHapticFeedback.current
    val filled = style != com.ruskcoder.wavemusic.data.PlayButtonStyle.Icon
    val wide = style == com.ruskcoder.wavemusic.data.PlayButtonStyle.IconText
    val size = when (style) {
        com.ruskcoder.wavemusic.data.PlayButtonStyle.Icon -> androidx.compose.ui.unit.DpSize(72.dp, 72.dp)
        com.ruskcoder.wavemusic.data.PlayButtonStyle.Filled -> androidx.compose.ui.unit.DpSize(68.dp, 68.dp)
        com.ruskcoder.wavemusic.data.PlayButtonStyle.IconText -> androidx.compose.ui.unit.DpSize(168.dp, 64.dp)
    }
    // Paused it's fully round; playing, its corners ease in to a rounded square/rectangle.
    val roundedCorner = if (wide) 18.dp else 20.dp
    val corner by androidx.compose.animation.core.animateDpAsState(
        targetValue = if (filled && isPlaying) roundedCorner else size.height / 2,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 500f),
        label = "playCorner",
    )
    // Filled styles: the fill takes the accent and the icon a dark ink on it. Icon style: the
    // icon itself takes the accent.
    val accent = if (matchAccent == null) playButtonAccent() else playerAccent().takeIf { matchAccent }
    val fillColor by androidx.compose.animation.animateColorAsState(accent?.first ?: Foreground, label = "playFill")
    val inkColor by androidx.compose.animation.animateColorAsState(accent?.second ?: Color.Black, label = "playInk")
    val iconColor by androidx.compose.animation.animateColorAsState(accent?.first ?: Foreground, label = "playIcon")
    val content = if (filled) inkColor else iconColor
    Surface(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onClick()
        },
        shape = if (filled) RoundedCornerShape(corner) else CircleShape,
        color = if (filled) fillColor else Color.Transparent,
        contentColor = content,
        modifier = Modifier
            .size(size)
            .then(
                LocalPreviewPlayBounds.current?.let { report ->
                    Modifier.onGloballyPositioned { report(it.boundsInRoot()) }
                } ?: Modifier,
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val iconSize = when (style) {
                com.ruskcoder.wavemusic.data.PlayButtonStyle.Icon -> 52.dp
                com.ruskcoder.wavemusic.data.PlayButtonStyle.Filled -> 34.dp
                com.ruskcoder.wavemusic.data.PlayButtonStyle.IconText -> 28.dp
            }
            if (isLoading) {
                CircularWavyProgressIndicator(
                    modifier = Modifier.size(iconSize * 0.85f),
                    color = content,
                )
            } else {
                PlayPauseIcon(isPlaying = isPlaying, isEnded = isEnded, tint = content, size = iconSize)
            }
            if (wide) {
                Spacer(Modifier.width(10.dp))
                // The label's width eases between words, so the icon beside it glides over
                // instead of jumping.
                androidx.compose.animation.AnimatedContent(
                    targetState = when {
                        isEnded -> "Replay"
                        isPlaying -> "Pause"
                        else -> "Play"
                    },
                    transitionSpec = {
                        // A true crossfade: the old word fades out while the new one fades in.
                        (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)) togetherWith
                            androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(220)))
                            .using(androidx.compose.animation.SizeTransform(clip = false) { _, _ -> spring(dampingRatio = 1f, stiffness = 600f) })
                    },
                    contentAlignment = Alignment.CenterStart,
                    label = "playLabel",
                ) { label ->
                    Text(
                        text = label,
                        style = TitleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = content,
                        maxLines = 1,
                    )
                }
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

/**
 * ArchiveTune's V8FlatSlider: a Material 3 slider with no thumb and its PlayerSliderTrack. The
 * wavy style instead draws Material's wavy line with Material's line-shaped handle, its height
 * following [trackHeight].
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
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
    bufferedValue: Float? = null,
    bufferedColor: Color = Color.Transparent,
    style: PlayerSliderStyle = PlayerSliderStyle.Flat,
    /** The wavy style's wave moves while playing and holds still when paused. */
    playing: Boolean = true,
) {
    val safeEnd = valueRange.endInclusive.coerceAtLeast(valueRange.start + 1f)
    val safeRange = valueRange.start..safeEnd
    val wavy = style == PlayerSliderStyle.Wavy
    val colors =
        SliderDefaults.colors(
            activeTrackColor = activeColor,
            activeTickColor = activeColor,
            thumbColor = Color.Transparent,
            disabledThumbColor = Color.Transparent,
            inactiveTrackColor = inactiveColor,
        )
    val sliderState =
        rememberControlledSliderState(
            value = value.coerceIn(safeRange),
            valueRange = safeRange,
        )
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val bufferedFraction = bufferedValue?.let { calcFraction(safeRange.start, safeRange.endInclusive, it) } ?: 0f
    // The wave's height, crest to trough plus the line, from the thickness. The handle stands
    // a little taller than the wave.
    val waveBand = trackHeight * 2 + 4.dp

    Slider(
        state = sliderState,
        onValueChange = { updated ->
            sliderState.value = updated
            onValueChange(updated)
        },
        onValueChangeFinished = onValueChangeFinished,
        enabled = enabled,
        colors = colors,
        interactionSource = interaction,
        // The wavy style draws its handle as part of the track, in the track's own colour.
        thumb = { Spacer(modifier = Modifier.size(0.dp)) },
        track = { sliderState ->
            if (wavy) {
                WavyTrack(
                    sliderState = sliderState,
                    trackHeight = trackHeight,
                    band = waveBand,
                    activeColor = activeColor,
                    inactiveColor = inactiveColor,
                    bufferedFraction = bufferedFraction,
                    bufferedColor = bufferedColor,
                    playing = playing,
                )
            } else {
                PlayerSliderTrack(
                    sliderState = sliderState,
                    colors = colors,
                    trackHeight = trackHeight,
                    bufferedFraction = bufferedFraction,
                    bufferedColor = bufferedColor,
                    style = style,
                )
            }
        },
        modifier = modifier.height(30.dp),
    )
}

/**
 * The wavy style's track, all drawn in one canvas so every part shares one line thickness: a
 * sine wave in [activeColor] up to the handle, the handle as an upright line in the same colour
 * and thickness, then the straight rest of the track with the buffered stretch over it, the
 * lines meeting the handle with no gap. The wave drifts along while [playing]; paused, it stops
 * and settles into a straight line.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WavyTrack(
    sliderState: SliderState,
    trackHeight: Dp,
    band: Dp,
    activeColor: Color,
    inactiveColor: Color,
    bufferedFraction: Float,
    bufferedColor: Color,
    playing: Boolean,
) {
    val range = sliderState.trackRange
    val fraction = calcFraction(range.start, range.endInclusive, sliderState.value.coerceIn(range.start, range.endInclusive))
    val wavelength = 26.dp + trackHeight * 2
    // Distance travelled by the wave, in wavelengths; one wavelength a second while playing.
    val phase = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                phase.floatValue = (phase.floatValue + (now - last) / 1_000_000_000f) % 1f
                last = now
            }
        }
    }
    val settle by animateFloatAsState(
        targetValue = if (playing) 1f else 0f,
        animationSpec = spring(dampingRatio = 1f, stiffness = Spring.StiffnessLow),
        label = "waveAmplitude",
    )
    val path = remember { androidx.compose.ui.graphics.Path() }
    Canvas(Modifier.fillMaxWidth().height(band)) {
        val stroke = trackHeight.toPx()
        val cy = size.height / 2f
        val amp = (size.height - stroke) / 2f * settle
        val lambda = wavelength.toPx()
        val head = size.width * fraction
        val handleHalf = cy + 3.dp.toPx()

        // The rest of the track, then however much of it is loaded, from the same point.
        val restFrom = head
        if (restFrom < size.width) {
            drawLine(inactiveColor, Offset(restFrom, cy), Offset(size.width, cy), stroke, StrokeCap.Round)
            val loaded = size.width * bufferedFraction
            if (loaded > restFrom && bufferedColor.alpha > 0f) {
                drawLine(bufferedColor, Offset(restFrom, cy), Offset(loaded, cy), stroke, StrokeCap.Round)
            }
        }

        // The wave, from the start right up to the handle.
        val waveTo = head
        if (waveTo > 0f) {
            path.reset()
            val shift = phase.floatValue * lambda
            val step = 2.dp.toPx()
            var x = 0f
            path.moveTo(0f, cy + amp * kotlin.math.sin(2f * Math.PI.toFloat() * (x - shift) / lambda))
            while (x < waveTo) {
                x = (x + step).coerceAtMost(waveTo)
                path.lineTo(x, cy + amp * kotlin.math.sin(2f * Math.PI.toFloat() * (x - shift) / lambda))
            }
            drawPath(
                path,
                activeColor,
                style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round),
            )
        }

        // The handle: an upright line, a touch taller than the wave.
        drawLine(activeColor, Offset(head, cy - handleHalf + stroke / 2f), Offset(head, cy + handleHalf - stroke / 2f), stroke, StrokeCap.Round)
    }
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
    bufferedFraction: Float = 0f,
    bufferedColor: Color = Color.Transparent,
    style: PlayerSliderStyle = PlayerSliderStyle.Flat,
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
        val fraction =
            calcFraction(
                valueRange.start,
                valueRange.endInclusive,
                sliderState.value.coerceIn(valueRange.start, valueRange.endInclusive),
            )
        when (style) {
            PlayerSliderStyle.Flat ->
                drawTrack(
                    stepsToTickFractions(sliderState.steps),
                    0f,
                    fraction,
                    inactiveTrackColor,
                    activeTrackColor,
                    inactiveTickColor,
                    activeTickColor,
                    trackHeight,
                    bufferedFraction,
                    bufferedColor,
                )
            PlayerSliderStyle.Wavy, PlayerSliderStyle.Classic ->
                drawClassicTrack(fraction, bufferedFraction, inactiveTrackColor, bufferedColor, activeTrackColor, trackHeight)
        }
    }
}

/** A plain track with a round thumb at the position. */
private fun DrawScope.drawClassicTrack(
    fraction: Float,
    bufferedFraction: Float,
    inactiveColor: Color,
    bufferedColor: Color,
    activeColor: Color,
    trackHeight: Dp,
) {
    val stroke = trackHeight.toPx()
    val cy = center.y
    val x = size.width * fraction
    drawLine(inactiveColor, Offset(0f, cy), Offset(size.width, cy), stroke, StrokeCap.Round)
    if (bufferedFraction > 0f && bufferedColor.alpha > 0f) {
        drawLine(bufferedColor, Offset(0f, cy), Offset(size.width * bufferedFraction, cy), stroke, StrokeCap.Round)
    }
    drawLine(activeColor, Offset(0f, cy), Offset(x, cy), stroke, StrokeCap.Round)
    val radius = maxOf(8.dp.toPx(), stroke / 2f + 4.dp.toPx())
    drawCircle(activeColor, radius, Offset(x, cy))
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
    bufferedFraction: Float = 0f,
    bufferedColor: Color = Color.Transparent,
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
    if (bufferedFraction > 0f && bufferedColor.alpha > 0f) {
        drawLine(
            bufferedColor,
            sliderStart,
            Offset(sliderStart.x + (sliderEnd.x - sliderStart.x) * bufferedFraction, center.y),
            trackStrokeWidth,
            StrokeCap.Round,
        )
    }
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
    /** Three icon buttons on the left instead of the loop pill. */
    buttons: List<com.ruskcoder.wavemusic.data.FooterButton>? = null,
) {
    val queue = LocalQueue.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
    ) {
        if (buttons == null) {
            LoopPill()
        } else {
            Row(
                modifier = Modifier.width(FooterPillWidth),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // One group: round on the outside, tighter corners where the buttons meet.
                val outer = 18.dp
                val inner = 6.dp
                buttons.take(3).forEachIndexed { i, b ->
                    val shape = when (i) {
                        0 -> RoundedCornerShape(topStart = outer, bottomStart = outer, topEnd = inner, bottomEnd = inner)
                        2 -> RoundedCornerShape(topStart = inner, bottomStart = inner, topEnd = outer, bottomEnd = outer)
                        else -> RoundedCornerShape(inner)
                    }
                    FooterIconButton(
                        b,
                        shape = shape,
                        // The end buttons' icons sit 2dp in toward the middle.
                        iconShift = when (i) {
                            0 -> 2.dp
                            2 -> (-2).dp
                            else -> 0.dp
                        },
                        onShowLyrics = onShowLyrics,
                        onExpandQueue = onExpandQueue,
                    )
                }
            }
        }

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

/** A bottom bar button's icon (the off state, for the ones that switch). */
internal val com.ruskcoder.wavemusic.data.FooterButton.icon: Int
    get() = when (this) {
        com.ruskcoder.wavemusic.data.FooterButton.Shuffle -> com.ruskcoder.wavemusic.ui.components.Icons.Shuffle
        com.ruskcoder.wavemusic.data.FooterButton.Radio -> com.ruskcoder.wavemusic.ui.components.Icons.Radio
        com.ruskcoder.wavemusic.data.FooterButton.Like -> com.ruskcoder.wavemusic.ui.components.Icons.Heart
        com.ruskcoder.wavemusic.data.FooterButton.Loop -> com.composables.icons.lucide.R.drawable.lucide_ic_repeat
        com.ruskcoder.wavemusic.data.FooterButton.SleepTimer -> com.ruskcoder.wavemusic.ui.components.Icons.Timer
        com.ruskcoder.wavemusic.data.FooterButton.Lyrics -> R.drawable.immersive_lyrics
        com.ruskcoder.wavemusic.data.FooterButton.Queue -> com.ruskcoder.wavemusic.ui.components.Icons.Queue
    }

/** One of the bottom bar's three left buttons: a 36dp circle, the same tint as the pills. */
@Composable
private fun FooterIconButton(
    button: com.ruskcoder.wavemusic.data.FooterButton,
    shape: androidx.compose.ui.graphics.Shape,
    iconShift: Dp,
    onShowLyrics: () -> Unit,
    onExpandQueue: () -> Unit,
) {
    val app = LocalApp.current
    val player = app.player
    val dim = Color.White.copy(alpha = 0.5f)
    fun currentSong(): com.ruskcoder.wavemusic.data.Song? {
        val q = player.queueState.value
        return q.songs.getOrNull(q.index)?.takeIf { it.videoId == player.ui.value.currentId }
    }
    var icon = button.icon
    var tint = Color.White
    var modifier: Modifier = Modifier
    val onClick: () -> Unit
    when (button) {
        com.ruskcoder.wavemusic.data.FooterButton.Shuffle -> {
            val on by player.shuffled.collectAsStateWithLifecycle()
            if (!on) tint = dim
            onClick = player::toggleShuffle
        }
        com.ruskcoder.wavemusic.data.FooterButton.Radio -> onClick = { currentSong()?.let(player::startRadio) }
        com.ruskcoder.wavemusic.data.FooterButton.Like -> {
            val likes by app.wave.likes.state.collectAsStateWithLifecycle()
            val ui by player.ui.collectAsStateWithLifecycle()
            val liked = ui.currentId != null && ui.currentId in likes.ids
            if (liked) {
                icon = com.ruskcoder.wavemusic.ui.components.Icons.HeartFilled
                tint = LikeRed
            }
            onClick = { currentSong()?.let(app::toggleLike) }
            // A double-tap heart flies here instead of to the menu button.
            val flight = LocalHeartFlight.current
            if (flight != null) {
                androidx.compose.runtime.DisposableEffect(flight) { onDispose { flight.heartCenter = null } }
                modifier = Modifier.onGloballyPositioned { flight.heartCenter = it.boundsInRoot().center }
            }
        }
        com.ruskcoder.wavemusic.data.FooterButton.Loop -> {
            val mode by player.loopMode.collectAsStateWithLifecycle()
            if (mode == LoopMode.Off) tint = dim
            if (mode == LoopMode.One) icon = com.composables.icons.lucide.R.drawable.lucide_ic_repeat_1
            onClick = player::cycleLoop
        }
        com.ruskcoder.wavemusic.data.FooterButton.SleepTimer -> {
            val timer by player.sleepTimer.collectAsStateWithLifecycle()
            if (timer == null) tint = dim
            onClick = { app.showSleepTimer() }
        }
        com.ruskcoder.wavemusic.data.FooterButton.Lyrics -> onClick = onShowLyrics
        com.ruskcoder.wavemusic.data.FooterButton.Queue -> onClick = onExpandQueue
    }
    Surface(
        onClick = onClick,
        shape = shape,
        color = Color.White.copy(alpha = 0.08f),
        contentColor = Color.White,
        modifier = modifier.size(36.dp),
    ) {
        Box(Modifier.offset(x = iconShift), contentAlignment = Alignment.Center) {
            // Switching state (a like, or the song changing to one with another state) fades.
            val shownTint by androidx.compose.animation.animateColorAsState(tint, androidx.compose.animation.core.tween(320), label = "footerTint")
            androidx.compose.animation.Crossfade(icon, animationSpec = androidx.compose.animation.core.tween(320), label = "footerIcon") { i ->
                Icon(painter = painterResource(i), contentDescription = button.label, tint = shownTint, modifier = Modifier.size(18.dp))
            }
        }
    }
}

private val LikeRed = Color(0xFFFF3B5C)

/**
 * Double tap to like: [launch] likes the song and sends a red heart up from where the finger
 * was, which then flies to the like button (or the menu button) and fades out on the way.
 */
@androidx.compose.runtime.Stable
internal class HeartFlight {
    var menuCenter: Offset = Offset.Unspecified
    var heartCenter: Offset? = null
    var onLike: () -> Unit = {}
    val bursts = androidx.compose.runtime.mutableStateListOf<HeartBurst>()
    private var nextId = 0L

    fun launch(at: Offset) {
        onLike()
        bursts += HeartBurst(nextId++, at, heartCenter ?: menuCenter)
    }
}

internal class HeartBurst(val id: Long, val from: Offset, val to: Offset)

internal val LocalHeartFlight = androidx.compose.runtime.staticCompositionLocalOf<HeartFlight?> { null }

/** Draws [flight]'s hearts. Draws only: touches pass straight through. */
@Composable
private fun HeartBursts(flight: HeartFlight) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    val heart = painterResource(com.ruskcoder.wavemusic.ui.components.Icons.HeartFilled)
    val filter = remember { androidx.compose.ui.graphics.ColorFilter.tint(LikeRed) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.boundsInRoot().topLeft }) {
        flight.bursts.forEach { burst ->
            androidx.compose.runtime.key(burst.id) {
                val pop = remember { androidx.compose.animation.core.Animatable(0f) }
                val fly = remember { androidx.compose.animation.core.Animatable(0f) }
                LaunchedEffect(Unit) {
                    // Pops up with a little bounce, holds a moment, then flies off.
                    pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 520f))
                    delay(140)
                    fly.animateTo(1f, androidx.compose.animation.core.tween(560, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                    flight.bursts.remove(burst)
                }
                Canvas(Modifier.fillMaxSize()) {
                    val side = 96.dp.toPx()
                    val f = fly.value
                    val to = if (burst.to.isSpecified) burst.to else burst.from
                    val c = androidx.compose.ui.geometry.lerp(burst.from, to, f) - origin
                    val s = pop.value * (1f - 0.75f * f)
                    translate(c.x - side / 2f, c.y - side / 2f) {
                        scale(s, Offset(side / 2f, side / 2f)) {
                            with(heart) {
                                draw(androidx.compose.ui.geometry.Size(side, side), alpha = (1f - f).coerceIn(0f, 1f), colorFilter = filter)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The seek bar on its own for settings: [style] and [thickness] at 33% played and 60% loaded,
 * switching between playing and paused every 3 seconds.
 */
@Composable
internal fun SeekBarPreview(style: PlayerSliderStyle, thickness: Int, color: Color, modifier: Modifier = Modifier) {
    var playing by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(3_000)
            playing = !playing
        }
    }
    V8FlatSlider(
        value = 0.33f,
        valueRange = 0f..1f,
        activeColor = color,
        inactiveColor = color.copy(alpha = 0.2f),
        trackHeight = thickness.dp,
        onValueChange = {},
        onValueChangeFinished = {},
        modifier = modifier,
        bufferedValue = 0.6f,
        bufferedColor = color.copy(alpha = 0.12f),
        style = style,
        playing = playing,
    )
}

/** Cycles No Loop (dim) → List → Single (the repeat-one icon). Same width as the lyrics pill. */
@Composable
private fun LoopPill() {
    val app = LocalApp.current
    val mode by app.player.loopMode.collectAsStateWithLifecycle()
    when (mode) {
        com.ruskcoder.wavemusic.ui.LoopMode.Off -> FooterPill(com.composables.icons.lucide.R.drawable.lucide_ic_repeat, "No Loop", onClick = app.player::cycleLoop, tint = Color.White.copy(alpha = 0.5f), slideIcon = true)
        com.ruskcoder.wavemusic.ui.LoopMode.All -> FooterPill(com.composables.icons.lucide.R.drawable.lucide_ic_repeat, "List", onClick = app.player::cycleLoop, slideIcon = true)
        com.ruskcoder.wavemusic.ui.LoopMode.One -> FooterPill(com.composables.icons.lucide.R.drawable.lucide_ic_repeat_1, "Single", onClick = app.player::cycleLoop, slideIcon = true)
    }
}

/** The device and lyrics pills: same width, icon size and text size. */
@Composable
internal fun FooterPill(icon: Int, label: String, onClick: () -> Unit, tint: Color = Color.White, slideIcon: Boolean = false) {
    val textBackgroundColor = Color.White
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = textBackgroundColor.copy(alpha = 0.08f),
        contentColor = textBackgroundColor,
        modifier = Modifier.height(36.dp).width(FooterPillWidth),
    ) {
        // A change of label (the loop pill cycling) crossfades the text and eases the colour. With
        // [slideIcon] the icon slides across to the next mode's; otherwise it crossfades.
        val shade by androidx.compose.animation.animateColorAsState(tint, androidx.compose.animation.core.tween(220), label = "footerPillTint")
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
        ) {
            androidx.compose.animation.AnimatedContent(
                targetState = icon to label,
                transitionSpec = {
                    val move = androidx.compose.animation.core.tween<androidx.compose.ui.unit.IntOffset>(260, easing = androidx.compose.animation.core.FastOutSlowInEasing)
                    val fade = androidx.compose.animation.core.tween<Float>(220)
                    if (slideIcon) {
                        (androidx.compose.animation.slideInHorizontally(move) { it } + androidx.compose.animation.fadeIn(fade)) togetherWith
                            (androidx.compose.animation.slideOutHorizontally(move) { -it } + androidx.compose.animation.fadeOut(fade))
                    } else {
                        androidx.compose.animation.fadeIn(fade) togetherWith androidx.compose.animation.fadeOut(fade)
                    }
                },
                modifier = Modifier.clipToBounds(),
                label = "footerPillIcon",
            ) { (i, _) ->
                Icon(
                    painter = painterResource(i),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = shade,
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            androidx.compose.animation.Crossfade(
                targetState = label,
                animationSpec = androidx.compose.animation.core.tween(220),
                modifier = Modifier.weight(1f, fill = false),
                label = "footerPillText",
            ) { l ->
                Text(
                    text = l,
                    style = LabelMedium,
                    color = shade,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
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

// ---- Settings preview -------------------------------------------------------------------------

/**
 * Appearance settings' live preview of the player: the whole player screen as it would look with
 * [style], [thickness] and [background], laid out at the phone's own size and scaled down to fit,
 * so it keeps the screen's shape. It shows the playing song, and doesn't respond to touch.
 */
@Composable
internal fun PlayerAppearancePreview(
    ui: UiState,
    settings: com.ruskcoder.wavemusic.data.SpeedSettings,
    playing: Boolean,
    onTogglePlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val window = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    val screenW = with(density) { window.width.toDp() }.coerceAtLeast(1.dp)
    val screenH = with(density) { window.height.toDp() }.coerceAtLeast(1.dp)
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    var playBounds by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    var overlayOrigin by remember { mutableStateOf(Offset.Zero) }
    val reportPlay = remember { { r: androidx.compose.ui.geometry.Rect -> playBounds = r } }
    val duration = ui.durationMs.takeIf { it > 0 } ?: 213_000L
    val stackController = remember { ArtworkStackController() }
    val art = ui.artworkUrl
    val state = V8State(
        isVideo = false,
        videoOn = false,
        videoLoading = false,
        videoPlayer = null,
        videoAspect = 16f / 9f,
        title = ui.title ?: "Song title",
        artists = ui.artist ?: "Artist",
        subtitle = ui.queueName ?: "Playlist",
        artworkUrl = art,
        isEnded = false,
        // Pretend playback, toggled by the preview's own play button.
        isPlaying = playing,
        isLoading = false,
        canSkipPrevious = true,
        canSkipNext = true,
        sliderPosition = null,
        position = (duration * 0.33f).toLong(),
        buffered = (duration * 0.6f).toLong(),
        duration = duration,
        // An example badge when the song's codec isn't known yet.
        codecLabel = (ui.codec?.let(::codecLabel)?.let { if (ui.kbps > 0) "$it · ${ui.kbps}" else it } ?: "OPUS · 160")
            .takeIf { settings.showQualityBadge },
        stackCurrent = StackCard("preview", art),
        stackPrevious = null,
        stackNext = emptyList(),
        stackController = stackController,
        sliderStyle = settings.playerSlider,
        sliderThickness = settings.playerSliderThickness,
        showHeader = settings.playerHeader,
        artSwipe = false,
        playButton = settings.playButton,
    )
    val actions = V8Actions(
        onMenuClick = {},
        onArtistClick = {},
        onPreviousClick = {},
        onNextClick = {},
        onPlayPauseClick = {},
        onSliderValueChange = {},
        onSliderValueChangeFinished = {},
        onVideoToggle = {},
        onFullscreen = {},
        onSwipeNext = {},
        onSwipePrevious = {},
    )
    BoxWithConstraints(
        modifier
            .aspectRatio(screenW / screenH)
            .clip(RoundedCornerShape(24.dp)),
    ) {
        val scale = maxWidth / screenW
        Box(
            Modifier.layout { measurable, constraints ->
                val placeable = measurable.measure(
                    androidx.compose.ui.unit.Constraints.fixed(screenW.roundToPx(), screenH.roundToPx()),
                )
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.placeWithLayer(0, 0) {
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
                    }
                }
            },
        ) {
            FullPlayerBackground(ui, settings)
            CompositionLocalProvider(
                LocalTextStyle provides BodyLarge,
                LocalContentColor provides Foreground,
                LocalPreviewPlayBounds provides reportPlay,
            ) {
                V8PortraitContent(
                    state,
                    actions,
                    Modifier
                        .fillMaxSize()
                        .padding(bottom = FooterPeekHeight + navBar)
                        .padding(top = statusBar),
                )
                QueueCollapsedContentV8(
                    onExpandQueue = {},
                    onShowLyrics = {},
                    onDeviceClick = {},
                    device = rememberOutputDevice(),
                    buttons = settings.footerButtons.takeIf { settings.footerThree },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .height(FooterPeekHeight + navBar)
                        .padding(bottom = navBar),
                )
            }
        }
        // Over everything: takes every touch, so only the play button does anything (and it
        // only flips the preview between playing and paused). The page still scrolls under a drag.
        val tapToggle by androidx.compose.runtime.rememberUpdatedState(onTogglePlay)
        Box(
            Modifier
                .matchParentSize()
                .onGloballyPositioned { overlayOrigin = it.boundsInRoot().topLeft }
                .pointerInput(Unit) {
                    detectTapGestures { tap ->
                        if (playBounds.contains(tap + overlayOrigin)) tapToggle()
                    }
                },
        )
    }
}

/** In the settings preview, where its play button is on screen, so a tap there can reach it. */
internal val LocalPreviewPlayBounds =
    androidx.compose.runtime.staticCompositionLocalOf<((androidx.compose.ui.geometry.Rect) -> Unit)?> { null }
