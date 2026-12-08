package com.ruskcoder.wavemusic.ui

import android.app.Application
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import com.ruskcoder.wavemusic.WaveApp
import com.ruskcoder.wavemusic.data.ResolvedStream
import com.ruskcoder.wavemusic.data.Song
import com.ruskcoder.wavemusic.data.SpeedSettings
import com.ruskcoder.wavemusic.data.Thumbnails
import com.ruskcoder.wavemusic.data.VideoIds
import com.ruskcoder.wavemusic.data.innertube.Thumbs
import com.ruskcoder.wavemusic.player.PlaybackStats
import com.ruskcoder.wavemusic.player.PlayerFactory
import com.ruskcoder.wavemusic.player.PlaybackService
import com.ruskcoder.wavemusic.player.SessionPlayer
import android.app.PendingIntent
import android.content.Intent
import androidx.media3.session.MediaSession
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.core.graphics.drawable.toBitmap
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult

enum class Status(val label: String) {
    Idle("Idle"),
    Resolving("Finding stream…"),
    Buffering("Buffering…"),
    Playing("Playing"),
    Paused("Paused"),
    Ended("Ended"),
    Error("Error"),
}

/**
 * Where on the artwork (fractions across and down its centre square) the gradient background
 * takes its colours from, in the order stages are added: spread out first, then filling in.
 */
/** A colour must cover this much of a cover to be its accent. */
private const val ACCENT_MIN_SHARE = 0.08f

/** Below this much colour (the rest black, white or grey) a cover gets no accent colour. */
private const val ACCENT_MIN_COLORFUL = 0.15f

/** HSL saturation from which a colour counts as colourful rather than grey. */
private const val ACCENT_MIN_SATURATION = 0.2f

val ArtSamplePoints: List<Pair<Float, Float>> = listOf(
    0.2f to 0.18f,
    0.8f to 0.82f,
    0.82f to 0.2f,
    0.18f to 0.8f,
    0.5f to 0.5f,
    0.5f to 0.1f,
    0.5f to 0.9f,
    0.1f to 0.5f,
    0.9f to 0.5f,
)

/** The colours sampled from a cover, as [UiState] keeps them. */
data class ArtColors(
    val tintDark: Int?,
    val tintLight: Int?,
    val seed: Int?,
    val dominant: Int?,
    val accent: Int?,
    val points: List<Int>,
) {
    fun applyTo(ui: UiState) = ui.copy(
        artTintDark = tintDark,
        artTintLight = tintLight,
        artSeed = seed,
        artDominant = dominant,
        artAccent = accent,
        artPoints = points,
    )
}

data class UiState(
    val input: String = "",
    val status: Status = Status.Idle,
    val error: String? = null,
    val notice: String? = null,
    val title: String? = null,
    val artist: String? = null,
    /** Small art for the mini player and lists. */
    val thumbnailUrl: String? = null,
    /** Large art for the full player. Falls back to [thumbnailUrl] if it 404s. */
    val artworkUrl: String? = null,
    val codec: String? = null,
    /** The stream's average bitrate, for the quality chip; 0 when unknown (a downloaded file). */
    val kbps: Int = 0,
    /** Colors pulled from the artwork, for tinting the mini player in each theme. */
    val artTintDark: Int? = null,
    val artTintLight: Int? = null,
    /** Most colourful swatch of the artwork, however small; seeds the gradient backgrounds. */
    val artSeed: Int? = null,
    /**
     * The album-art accent: a colour that covers a fair share of the cover. Null for mostly
     * black, white or grey covers, which keep the plain accent instead of taking a small detail's.
     */
    val artAccent: Int? = null,
    /** The artwork's most common colour (its largest swatch); the list swipe-action background. */
    val artDominant: Int? = null,
    /** The artwork's colour at each of [ArtSamplePoints], for the many-stage gradient background. */
    val artPoints: List<Int> = emptyList(),
    /** Video ID of the song loaded now, to highlight it in lists. */
    val currentId: String? = null,
    /** Where the queue came from, e.g. a playlist name. Shown in the full player. */
    val queueName: String? = null,
    val hasNext: Boolean = false,
    val streamLabel: String? = null,
    val resolveSource: String? = null,
    val resolveWaitMs: Long? = null,
    val extractionMs: Long? = null,
    val timeToAudioMs: Long? = null,
    val networkBytes: Long = 0,
    val cacheBytes: Long = 0,
    val positionMs: Long = 0,
    /** How far the playing song is loaded, for the seek bar's buffered track. */
    val bufferedMs: Long = 0,
    val durationMs: Long = 0,
    val isPlaying: Boolean = false,
    val hasPlayer: Boolean = false,
    /** The current item is a music video, so it can be shown as video instead of artwork. */
    val isVideo: Boolean = false,
    /** Video is switched on and being fetched. */
    val videoLoading: Boolean = false,
    /** Width / height of the video now showing, once the decoder knows it. */
    val videoAspect: Float = 16f / 9f,
)

/** Off, the whole queue over again, or the current song on repeat. */
enum class LoopMode { Off, All, One }

/**
 * A sleep timer: pause at [endsAtElapsed] (SystemClock.elapsedRealtime), or when the song playing
 * now ends ([endOfSong]).
 */
data class SleepTimer(val endsAtElapsed: Long?, val endOfSong: Boolean)

/** The play queue as the queue sheet shows it. */
data class QueueState(val songs: List<Song> = emptyList(), val index: Int = -1, val name: String? = null)

@OptIn(UnstableApi::class)
class PlayerViewModel(application: Application) : AndroidViewModel(application) {

    private val wave = application as WaveApp

    val settings: StateFlow<SpeedSettings> = wave.settings.state

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    /**
     * The ExoPlayer, kept from one song to the next so songs follow each other without a new
     * player (and its audio track) being built each time. Rebuilt only when a setting it's built
     * with changes, or handed off during a crossfade.
     */
    private var exo: ExoPlayer? = null
    private var exoKey: String? = null
    /** Source factory of [exo], to merge a video stream in. */
    private var sources: androidx.media3.exoplayer.source.MediaSource.Factory? = null
    private var stats = PlaybackStats()
    /** Lifts quiet songs when volume normalization is on (on [exo]'s audio session). */
    private var enhancer: android.media.audiofx.LoudnessEnhancer? = null

    /** [exo] while a song is loaded in it; null between songs (while the next one resolves). */
    private var player: ExoPlayer? = null
    private var audioItem: MediaItem? = null

    /**
     * The song after this one, resolved ahead of time. For gapless playback it's also queued in
     * the player ([inPlayer]), which moves on to it without a gap; with crossfade on it's held
     * here until the overlap starts.
     */
    private class QueuedNext(val index: Int, val id: String, val stream: ResolvedStream, var inPlayer: Boolean = false)
    private var queuedNext: QueuedNext? = null
    private var nextJob: Job? = null
    private var nextTarget: String? = null

    /** The previous song's player while it fades out under the next one. */
    private class Outgoing(val player: ExoPlayer, val enhancer: android.media.audiofx.LoudnessEnhancer?, val job: Job)
    private var outgoing: Outgoing? = null

    // Volume is the product of these: the mini player's swipe-away fade, crossfade or sleep
    // fades, and the song's loudness normalization.
    private var userVolume = 1f
    private var fadeFactor = 1f
    private var normGain = 1f
    private var fadeJob: Job? = null
    private var loudnessJob: Job? = null

    /** The sleep timer, or null when none is set. */
    val sleepTimer = MutableStateFlow<SleepTimer?>(null)
    private var sleepJob: Job? = null
    /** Song whose video stream is merged into [player] (it may be disabled for now). */
    private var videoAttachedFor: String? = null
    private var videoJob: Job? = null

    /**
     * Whether music videos show as video rather than artwork. Sticky: it stays on for the next
     * video in the queue. Songs without a video ignore it.
     */
    val videoMode = MutableStateFlow(false)

    /** The player while it's showing video, for the UI to draw it; null otherwise. */
    val videoPlayer = MutableStateFlow<Player?>(null)

    /** The video is shown full screen, over the whole app. */
    val videoFullscreen = MutableStateFlow(false)

    fun setVideoFullscreen(on: Boolean) {
        videoFullscreen.value = on && videoPlayer.value != null
    }
    private var ticker: Job? = null
    private var playJob: Job? = null
    private var tapAtMs = 0L

    private var queue: List<String> = emptyList()
    private var queueSongs: List<Song> = emptyList()
    private var queueIndex = -1
    private var queueName: String? = null
    /** Titles we already know (from the playlist), so the player can show them while loading. */
    private var known: Map<String, Song> = emptyMap()
    /** Where to fetch more songs when a radio queue runs low. */
    private var radioContinuation: String? = null
    private var radioJob: Job? = null

    // ---- Listening stats ----

    /** Writes down every play, and reports it to YouTube. */
    private val plays = com.ruskcoder.wavemusic.data.plays.PlayTracker(wave) { id ->
        val live = _ui.value.takeIf { it.currentId == id }?.durationMs ?: 0L
        val song = songFor(id)
        com.ruskcoder.wavemusic.data.plays.PlayContext(
            song = song,
            durationMs = live.takeIf { it > 0 } ?: (song.durationSec * 1000L),
            queueName = queueName,
            shuffled = shuffled.value,
            loopMode = loopMode.value.name,
        )
    }

    private fun songFor(id: String): Song = known[id] ?: _ui.value.takeIf { it.currentId == id }.let { st ->
        Song(id, st?.title.orEmpty(), st?.artist.orEmpty(), ((st?.durationMs ?: 0) / 1000).toInt(), thumbnailUrl = st?.thumbnailUrl)
    }

    private fun endPlay(reason: String) = plays.end(reason, player?.currentPosition ?: 0)

    // ---- Persistent queue: saved as it changes, restored paused on the next launch ----

    /** A song brought back from the last launch, shown paused, loaded only when played. */
    private class Restored(val videoId: String, var positionMs: Long)
    private var restored: Restored? = null
    private var saveJob: Job? = null

    /** Saves the queue half a second after the last change, so bursts of edits write once. */
    private fun scheduleQueueSave() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(500)
            saveQueueNow()
        }
    }

    private fun saveQueueNow() {
        wave.queueStore.saveQueue(
            queueSongs, queueIndex, queueName, unshuffled, shuffled.value, loopMode.value.name, radioContinuation,
        )
    }

    private fun savePosition() {
        val id = _ui.value.currentId ?: return
        val p = player
        if (p == null) {
            restored?.let { wave.queueStore.savePosition(it.videoId, it.positionMs, _ui.value.durationMs, _ui.value.codec, _ui.value.kbps) }
            return
        }
        val ended = p.playbackState == Player.STATE_ENDED
        wave.queueStore.savePosition(id, if (ended) 0 else p.currentPosition, p.duration.coerceAtLeast(0), _ui.value.codec, _ui.value.kbps)
    }

    private fun restoreQueue() {
        val saved = wave.queueStore.load() ?: return
        val song = saved.songs[saved.index]
        queueSongs = saved.songs
        queueIndex = saved.index
        queueName = saved.name
        unshuffled = saved.unshuffled?.takeIf { saved.shuffled }
        shuffled.value = saved.shuffled
        loopMode.value = saved.loop?.let { runCatching { LoopMode.valueOf(it) }.getOrNull() } ?: LoopMode.Off
        radioContinuation = saved.radioContinuation
        restored = Restored(song.videoId, saved.positionMs)
        publishQueue()
        val art = song.thumbnailUrl
        _ui.update {
            it.copy(
                status = Status.Paused,
                thumbnailUrl = art?.let { a -> Thumbs.square(a, 226) } ?: Thumbnails.url(song.videoId, small = true),
                artworkUrl = artworkUrlFor(song.videoId, art),
                currentId = song.videoId,
                isVideo = song.isVideo,
                title = song.title,
                artist = song.artist.ifBlank { null },
                queueName = queueName,
                positionMs = saved.positionMs,
                durationMs = saved.durationMs.takeIf { d -> d > 0 } ?: (song.durationSec * 1000L),
                // The badge shows what the song played as last time, until it's loaded again.
                codec = saved.codec,
                kbps = saved.kbps,
            )
        }
        extractArtColors(art?.let { Thumbs.square(it, 226) } ?: Thumbnails.url(song.videoId, small = true))
    }

    /** Loads and plays the restored song from where it was left. */
    private fun resumeRestored(): Boolean {
        val r = restored ?: return false
        startPlayback(r.videoId, resumeAtMs = r.positionMs, startReason = "resumed")
        return true
    }

    /** Moves the restored (not yet loaded) song's position. */
    private fun seekRestored(ms: Long) {
        val r = restored ?: return
        r.positionMs = ms.coerceAtLeast(0)
        _ui.update { it.copy(positionMs = r.positionMs) }
        savePosition()
    }

    /** Caches the next three songs (wrapping round when the list loops) in the background. */
    private fun preloadAhead() {
        if (queueIndex < 0 || queueSongs.isEmpty()) return
        val ids = (1..3).mapNotNull { step ->
            val i = queueIndex + step
            when {
                i < queueSongs.size -> queueSongs[i].videoId
                loopMode.value == LoopMode.All -> queueSongs[i % queueSongs.size].videoId
                else -> null
            }
        }.distinct().filter { it != queueSongs[queueIndex].videoId }
        if (ids.isNotEmpty()) {
            // Fetching whole upcoming songs competes with the one playing for bandwidth, which on
            // a slow connection made it stop to buffer. Wait until it has a good lead first.
            preloadWaitJob?.cancel()
            preloadWaitJob = viewModelScope.launch {
                while (isActive) {
                    val p = player
                    if (p != null && hasBufferLead(p)) break
                    delay(1_000)
                }
                wave.preloader.preloadQueue(ids)
            }
        }
        // Their pictures too (and the song before, for a swipe back): the full player's
        // artwork, the mini player's and the backdrop's, so a song change shows them at once.
        val around = ids.take(2) + listOfNotNull(queueSongs.getOrNull(queueIndex - 1)?.videoId)
        around.forEach { id -> preloadArt(id) }
    }

    private var preloadWaitJob: Job? = null

    /** The playing song is buffered to its end, or far enough ahead to ride out a slow fetch. */
    private fun hasBufferLead(p: ExoPlayer): Boolean {
        val duration = p.duration
        val buffered = p.bufferedPosition
        if (duration > 0 && buffered >= duration - 1_000) return true
        return p.playbackState == Player.STATE_READY && buffered - p.currentPosition >= PRELOAD_LEAD_MS
    }

    private val artPreloaded = java.util.Collections.synchronizedSet(HashSet<String>())

    private fun preloadArt(id: String) {
        if (!artPreloaded.add(id)) return
        val art = known[id]?.thumbnailUrl
        val app = getApplication<Application>()
        listOf(
            artworkUrlFor(id, art),
            art?.let { Thumbs.square(it, 226) } ?: Thumbnails.url(id, small = true),
        ).distinct().forEach { url ->
            app.imageLoader.enqueue(
                ImageRequest.Builder(app)
                    .data(url)
                    .transformations(com.ruskcoder.wavemusic.ui.components.TrimLetterbox)
                    .build(),
            )
        }
    }

    /** Fetches [videoId] into the cache ahead of a tap (the top search result). */
    fun preloadSong(videoId: String) = wave.preloader.preloadSearch(videoId)

    /** Player volume, 0..1: swiping the mini player away fades the song out. */
    fun setVolume(volume: Float) {
        userVolume = volume.coerceIn(0f, 1f)
        applyVolume()
    }

    private fun applyVolume() {
        player?.volume = (userVolume * fadeFactor * normGain).coerceIn(0f, 1f)
    }

    /** Turns loud songs down and lifts quiet ones, from YouTube's loudness for [id]. */
    private fun applyLoudness(id: String) {
        loudnessJob?.cancel()
        if (!settings.value.normalizeVolume) {
            setGainFor(null)
            return
        }
        val cached = wave.loudness.cached(id)
        setGainFor(cached)
        if (cached == null) {
            loudnessJob = viewModelScope.launch {
                val db = wave.loudness.get(id)
                if (_ui.value.currentId == id) setGainFor(db)
            }
        }
    }

    private fun setGainFor(db: Double?) {
        normGain = com.ruskcoder.wavemusic.data.LoudnessStore.attenuation(db)
        val boost = com.ruskcoder.wavemusic.data.LoudnessStore.boostMb(db)
        enhancer?.let { e ->
            runCatching {
                e.setTargetGain(boost)
                e.enabled = boost > 0
            }
        }
        applyVolume()
    }

    /** Ramps [fadeFactor] to [to] over [ms], then runs [then]. */
    private fun fadeTo(to: Float, ms: Long, then: () -> Unit = {}) {
        fadeJob?.cancel()
        val from = fadeFactor
        fadeJob = viewModelScope.launch {
            val steps = (ms / 50).coerceAtLeast(1)
            for (i in 1..steps) {
                delay(50)
                fadeFactor = from + (to - from) * i / steps
                applyVolume()
            }
            fadeFactor = to
            applyVolume()
            then()
        }
    }

    // ---- Sleep timer ----

    /** Pauses after [minutes], fading out over the last few seconds. */
    fun setSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        val total = minutes * 60_000L
        sleepTimer.value = SleepTimer(SystemClock.elapsedRealtime() + total, endOfSong = false)
        sleepJob = viewModelScope.launch {
            delay((total - SLEEP_FADE_MS).coerceAtLeast(0))
            val p = player
            if (p != null && p.wantsToPlay()) {
                fadeTo(0f, SLEEP_FADE_MS) {
                    player?.pause()
                    fadeFactor = 1f
                    applyVolume()
                }
            }
            sleepTimer.value = null
        }
        prepareNext()
    }

    /** Pauses when the song playing now ends (the next one loads, paused). */
    fun sleepAtEndOfSong() {
        sleepJob?.cancel()
        sleepTimer.value = SleepTimer(null, endOfSong = true)
        // No gapless or crossfade into the next song while this is set.
        prepareNext()
    }

    fun cancelSleepTimer() {
        sleepJob?.cancel()
        sleepTimer.value = null
        if (fadeFactor < 1f && outgoing == null) {
            fadeJob?.cancel()
            fadeFactor = 1f
            applyVolume()
        }
        prepareNext()
    }

    /**
     * True only once a song has been loading for a while. A preloaded song starts within a few
     * hundred ms; showing spinners for that reads as a stall, so short loads show nothing.
     */
    val slowLoading = MutableStateFlow(false)

    /** Songs whose first stream failed: the next attempt uses the other extractor. */
    private val preferFallback = java.util.Collections.synchronizedSet(HashSet<String>())

    /** How the queue loops; cycled by the player's loop button. */
    val loopMode = MutableStateFlow(LoopMode.Off)
    /** Whether the songs after the current one are shuffled. */
    val shuffled = MutableStateFlow(false)
    /** The queue in its original order while shuffled, to restore when shuffle goes off. */
    private var unshuffled: List<Song>? = null

    fun cycleLoop() {
        loopMode.value = when (loopMode.value) {
            LoopMode.Off -> LoopMode.All
            LoopMode.All -> LoopMode.One
            LoopMode.One -> LoopMode.Off
        }
        player?.repeatMode = if (loopMode.value == LoopMode.One) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        publishQueue()
    }

    /** Shuffles what comes after the current song, or puts the queue back in order. */
    fun toggleShuffle() {
        if (!shuffled.value) {
            shuffled.value = true
            if (queueIndex < 0) return
            unshuffled = queueSongs
            queueSongs = queueSongs.take(queueIndex + 1) + queueSongs.drop(queueIndex + 1).shuffled()
            publishQueue()
            preloadAhead()
            return
        } else {
            shuffled.value = false
            val original = unshuffled
            unshuffled = null
            if (original == null || queueIndex < 0) return
            val current = queueSongs[queueIndex]
            val present = queueSongs.map { it.videoId }.toSet()
            val known = original.map { it.videoId }.toSet()
            // Songs added while shuffled go on the end; removed ones stay removed.
            val restored = original.filter { it.videoId in present } + queueSongs.filter { it.videoId !in known }
            queueSongs = restored
            queueIndex = restored.indexOfFirst { it.videoId == current.videoId }.coerceAtLeast(0)
        }
        publishQueue()
    }

    private val _queue = MutableStateFlow(QueueState())
    /** Changes whenever another queue replaces this one (not when it's added to or reordered). */
    var queueToken = 0
        private set
    val queueState: StateFlow<QueueState> = _queue.asStateFlow()

    /** A resolve started before Play was tapped ("resolve on paste"). Consumed by the next Play. */
    private var pending: Pending? = null
    private var current: Current? = null

    private class Pending(val key: String, val result: Deferred<Result<ResolvedStream>>)
    /** [attempt]: 0 first try, 1 after a fresh extraction, 2 with the fallback extractor. */
    private class Current(val videoId: String, val lowData: Boolean, val fromCache: Boolean, val attempt: Int)

    // ---- Media session: the system notification, lock screen and headset buttons ----

    private val sessionPlayer = SessionPlayer(this)
    private val session: androidx.media3.session.MediaLibraryService.MediaLibrarySession =
        androidx.media3.session.MediaLibraryService.MediaLibrarySession.Builder(
            application,
            sessionPlayer,
            com.ruskcoder.wavemusic.player.AutoLibrary(wave) { this },
        )
        .setSessionActivity(
            PendingIntent.getActivity(
                application,
                0,
                Intent(application, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        .build()
    private var serviceStarted = false

    init {
        wave.mediaSession = session
        // Finds each song's lyrics in the background once it actually plays (not when it's only
        // restored, paused), so the lyrics page has them at once. Waits briefly for the length,
        // which the lookup matches on, the same way the lyrics page does.
        viewModelScope.launch {
            _ui.map { it.currentId }.distinctUntilChanged().collectLatest { id ->
                if (id == null) return@collectLatest
                _ui.first { it.currentId == id && it.isPlaying }
                kotlinx.coroutines.withTimeoutOrNull(4_000) { _ui.first { it.currentId == id && it.durationMs > 0 } }
                val st = _ui.value
                if (st.currentId == id) wave.lyrics.prefetch(id, st.title.orEmpty(), st.artist.orEmpty(), st.durationMs)
            }
        }
        viewModelScope.launch {
            var since = 0L
            while (isActive) {
                val st = _ui.value
                val loading = st.status == Status.Resolving || st.status == Status.Buffering
                val now = SystemClock.elapsedRealtime()
                if (!loading) since = 0L else if (since == 0L) since = now
                slowLoading.value = loading && now - since > 700
                delay(100)
            }
        }
        // Discord shows the song while it plays and clears when paused or stopped. Keyed on
        // what changes the status, not the ticking position.
        viewModelScope.launch {
            var lastKey: List<Any?>? = null
            var lastPos = 0L
            _ui.collect { st ->
                val playing = st.isPlaying && st.title != null
                val art = st.artworkUrl ?: st.thumbnailUrl
                val key = listOf(playing, st.currentId, st.title, st.artist, st.durationMs > 0, art)
                // A seek moves the position against the clock: refresh the timestamps then too.
                val drift = kotlin.math.abs(st.positionMs - lastPos) > 3_000
                lastPos = st.positionMs
                if (key == lastKey && !drift) return@collect
                lastKey = key
                wave.discord.update(
                    if (!playing) {
                        null
                    } else {
                        val start = System.currentTimeMillis() - st.positionMs
                        com.ruskcoder.wavemusic.data.DiscordActivity(st.title!!, st.artist, start, st.durationMs.takeIf { it > 0 }?.let { start + it }, art)
                    },
                )
            }
        }
        // Each song that actually starts playing goes on the phone's History page. (Play counts,
        // listening time and YouTube's history are [plays]' job.)
        viewModelScope.launch {
            var recorded: String? = null
            _ui.collect { st ->
                val id = st.currentId
                if (id == null || st.status == Status.Resolving) recorded = null
                if (id == null || id == recorded || st.status != Status.Playing) return@collect
                recorded = id
                wave.history.record(songFor(id))
            }
        }
        viewModelScope.launch {
            var lastPos = 0L
            var lastAt = 0L
            var lastKey: UiState? = null
            _ui.collect { state ->
                // Everything but the ticking numbers; position is read live by the session.
                val key = state.copy(positionMs = 0, bufferedMs = 0, networkBytes = 0, cacheBytes = 0, timeToAudioMs = null)
                val now = SystemClock.elapsedRealtime()
                val expected = lastPos + if (state.isPlaying) now - lastAt else 0
                // A seek from inside the app moves the position without any other change.
                val jumped = kotlin.math.abs(state.positionMs - expected) > 1500
                lastPos = state.positionMs
                lastAt = now
                if (key != lastKey || jumped) {
                    lastKey = key
                    sessionPlayer.update(state)
                }
                // A restored queue waits, paused, without a notification until it's played.
                if (state.currentId != null && !serviceStarted && restored == null) {
                    serviceStarted = true
                    runCatching { application.startService(Intent(application, PlaybackService::class.java)) }
                }
            }
        }
        restoreQueue()
        // The home-screen widget shows the song and whether it's playing.
        viewModelScope.launch {
            _ui.collect { st -> com.ruskcoder.wavemusic.widget.WaveWidget.update(getApplication(), st) }
        }
        // Saves the position now and then while playing, and as soon as playback pauses.
        viewModelScope.launch {
            var wasPlaying = false
            var lastSaveAt = 0L
            _ui.collect { st ->
                val now = SystemClock.elapsedRealtime()
                if (wasPlaying && !st.isPlaying || st.isPlaying && now - lastSaveAt > 5_000) {
                    lastSaveAt = now
                    savePosition()
                }
                wasPlaying = st.isPlaying
            }
        }
    }

    fun onInputChange(text: String) {
        _ui.update { it.copy(input = text, error = null, notice = null) }
        val id = VideoIds.parse(text) ?: return
        val s = settings.value
        if (s.resolveOnPaste) resolveAsync(id, s)
    }

    /** Plays the ID typed into the Settings test field, on its own. */
    fun play() {
        val id = VideoIds.parse(_ui.value.input)
        if (id == null) {
            _ui.update { it.copy(error = "That doesn't look like a YouTube video ID or link.") }
            return
        }
        queueSongs = listOf(Song(id, "Test playback", "", 0))
        radioContinuation = null
        setQueue(listOf(id), 0, "Test playback")
    }

    /** Plays [songs] in order starting at [index]. */
    /** [autoplay] false loads the first song paused (the mini player shows, nothing plays). */
    fun playQueue(songs: List<Song>, index: Int, name: String, autoplay: Boolean = true) {
        android.util.Log.i("WavePlayback", "playQueue ${songs.size} songs, index $index, \"$name\", autoplay $autoplay")
        if (songs.isEmpty()) return
        radioJob?.cancel()
        radioContinuation = null
        val start = index.coerceIn(songs.indices)
        if (shuffled.value) {
            // Shuffle on: the tapped song plays first, the rest follow in random order.
            unshuffled = songs
            queueSongs = listOf(songs[start]) + songs.filterIndexed { i, _ -> i != start }.shuffled()
            setQueue(queueSongs.map { it.videoId }, 0, name, autoplay)
        } else {
            unshuffled = null
            queueSongs = songs
            setQueue(songs.map { it.videoId }, start, name, autoplay)
        }
    }

    private fun setQueue(ids: List<String>, index: Int, name: String, autoplay: Boolean = true) {
        queueToken++
        queueIndex = index
        queueName = name
        publishQueue()
        startPlayback(ids[index], autoplay = autoplay)
    }

    private fun publishQueue() {
        known = queueSongs.associateBy { it.videoId }
        queue = queueSongs.map { it.videoId }
        _queue.value = QueueState(queueSongs, queueIndex, queueName)
        _ui.update { it.copy(hasNext = queueIndex + 1 < queue.size || (loopMode.value == LoopMode.All && queue.isNotEmpty())) }
        scheduleQueueSave()
        syncQueuedNext()
        matchAhead()
    }

    // ---- The next song, ready ahead of time (gapless and crossfade) ----

    private fun nextIndex(): Int? {
        if (queueIndex !in queueSongs.indices || loopMode.value == LoopMode.One) return null
        return when {
            queueIndex + 1 < queueSongs.size -> queueIndex + 1
            loopMode.value == LoopMode.All && queueSongs.size > 1 -> 0
            else -> null
        }
    }

    /** After a queue edit, re-prepares the next song if it's no longer the one ready. */
    private fun syncQueuedNext() {
        if (player == null) return
        val idx = nextIndex()
        val expected = idx?.let { queueSongs[it].videoId }
        val q = queuedNext
        if (q != null && q.id == expected && q.index == idx) return
        if (q == null && nextJob?.isActive == true && nextTarget == "$idx:$expected") return
        prepareNext()
    }

    /** Resolves the next song while this one plays; for gapless playback it's queued in the player too. */
    private fun prepareNext() {
        nextJob?.cancel()
        nextTarget = null
        dropQueuedNext()
        val p = player ?: return
        if (sleepTimer.value?.endOfSong == true) return
        val idx = nextIndex() ?: return
        val song = queueSongs[idx]
        val forId = _ui.value.currentId
        nextTarget = "$idx:${song.videoId}"
        nextJob = viewModelScope.launch {
            // The song that's starting gets the network first.
            delay(1_500)
            if (song.videoId.startsWith(com.ruskcoder.wavemusic.data.spotify.SPOTIFY_STUB)) {
                // Found on YouTube first; putting the match in the queue prepares it in turn.
                val real = runCatching { wave.spotify.youtubeForStub(song) }.getOrNull() ?: return@launch
                if (player === p && nextIndex() == idx) swapStub(idx, song.videoId, real)
                return@launch
            }
            val stream = streamFor(song.videoId).getOrNull() ?: return@launch
            if (settings.value.normalizeVolume) launch { wave.loudness.get(song.videoId) }
            if (player !== p || _ui.value.currentId != forId || nextIndex() != idx || queueSongs.getOrNull(idx)?.videoId != song.videoId) return@launch
            val q = QueuedNext(idx, song.videoId, stream)
            queuedNext = q
            if (gaplessAllowed(song)) {
                p.addMediaItem(audioItemFor(song.videoId, stream))
                q.inPlayer = true
            }
        }
    }

    /** Crossfade needs the next song kept out of the player; so does video, which is merged in. */
    private fun gaplessAllowed(next: Song): Boolean =
        settings.value.crossfadeSec <= 0 && !(videoMode.value && (next.isVideo || _ui.value.isVideo))

    private fun dropQueuedNext() {
        val q = queuedNext ?: return
        queuedNext = null
        val p = player ?: return
        if (q.inPlayer) {
            val from = p.currentMediaItemIndex + 1
            if (from < p.mediaItemCount) p.removeMediaItems(from, p.mediaItemCount)
        }
    }

    /** The player moved on to the queued song by itself: the gapless hand-over. */
    private fun advanceGapless(q: QueuedNext) {
        val p = player ?: return
        queuedNext = null
        val finished = p.currentMediaItemIndex
        if (finished > 0) p.removeMediaItems(0, finished)
        queueIndex = q.index
        enterSong(q.id, q.stream)
        publishQueue()
        applyLoudness(q.id)
        extendRadioIfNeeded()
        preloadAhead()
    }

    /** Starts the overlap into the next song once this one is within the crossfade of its end. */
    private fun maybeCrossfade(p: ExoPlayer) {
        val fadeMs = settings.value.crossfadeSec * 1000L
        if (fadeMs <= 0 || outgoing != null) return
        val q = queuedNext ?: return
        if (q.inPlayer || sleepTimer.value?.endOfSong == true || loopMode.value == LoopMode.One) return
        if (!p.isPlaying || videoPlayer.value != null) return
        val duration = p.duration
        if (duration == androidx.media3.common.C.TIME_UNSET || duration < fadeMs * 2) return
        if (duration - p.currentPosition > fadeMs) return
        val next = queueSongs.getOrNull(q.index) ?: return
        if (videoMode.value && next.isVideo) return
        crossfadeInto(q, fadeMs)
    }

    private fun crossfadeInto(q: QueuedNext, fadeMs: Long) {
        val old = player ?: return
        plays.end("finished", old.currentPosition)
        plays.begin(q.id, "auto")
        stallJob?.cancel()
        ticker?.cancel()
        nextJob?.cancel()
        old.removeListener(listener)
        // The old player lets go of audio focus, or the new one taking it would pause it.
        old.setAudioAttributes(old.audioAttributes, false)
        val oldEnhancer = enhancer
        exo = null
        exoKey = null
        sources = null
        enhancer = null
        player = null
        queuedNext = null
        val startVolume = old.volume
        val job = viewModelScope.launch {
            val steps = (fadeMs / 50).coerceAtLeast(1)
            for (i in 1..steps) {
                delay(50)
                old.volume = startVolume * (1f - i.toFloat() / steps)
            }
            finishOutgoing()
        }
        outgoing = Outgoing(old, oldEnhancer, job)
        queueIndex = q.index
        enterSong(q.id, q.stream)
        publishQueue()
        startPlayer(q.id, q.stream, settings.value, fadeInMs = fadeMs)
        extendRadioIfNeeded()
    }

    /** Ends a crossfade now: the old song's player stops and is released. */
    private fun finishOutgoing() {
        val o = outgoing ?: return
        outgoing = null
        o.job.cancel()
        runCatching { o.enhancer?.release() }
        o.player.release()
    }

    /**
     * Shows [id] as the song now playing, for a song the player moved on to by itself (gapless
     * or crossfade), so nothing needs resolving or resetting.
     */
    private fun enterSong(id: String, resolved: ResolvedStream) {
        val song = known[id]
        val art = song?.thumbnailUrl
        restored = null
        current = Current(id, settings.value.lowData, resolved.fromCache, 0)
        tapAtMs = SystemClock.elapsedRealtime()
        if (!(videoMode.value && song?.isVideo == true)) videoFullscreen.value = false
        _ui.update {
            it.copy(
                status = if (player?.isPlaying == true || outgoing != null) Status.Playing else Status.Buffering,
                error = null,
                notice = null,
                thumbnailUrl = art?.let { a -> Thumbs.square(a, 226) } ?: Thumbnails.url(id, small = true),
                artworkUrl = artworkUrlFor(id, art),
                currentId = id,
                isPlaying = true,
                isVideo = song?.isVideo == true,
                title = song?.title ?: resolved.title,
                artist = (song?.artist ?: resolved.artist).ifBlank { null },
                queueName = queueName,
                positionMs = 0,
                bufferedMs = 0,
                durationMs = (song?.durationSec ?: 0) * 1000L,
                codec = resolved.codec,
                kbps = resolved.kbps,
                streamLabel = "itag ${resolved.itag} · ${resolved.codec} · ~${resolved.kbps} kbps",
                resolveSource = "ready ahead",
                resolveWaitMs = 0,
                extractionMs = null,
                timeToAudioMs = 0,
                videoLoading = false,
            )
        }
        extractArtColors(art?.let { Thumbs.square(it, 226) } ?: Thumbnails.url(id, small = true))
    }

    /** A playable stream for [id]: its downloaded file, or one resolved from YouTube. */
    private suspend fun streamFor(id: String): Result<ResolvedStream> {
        wave.downloads.fileFor(id)?.let { local ->
            return Result.success(
                ResolvedStream(
                    videoId = id,
                    url = android.net.Uri.fromFile(local).toString(),
                    itag = 0,
                    codec = "file",
                    kbps = 0,
                    title = known[id]?.title.orEmpty(),
                    artist = known[id]?.artist.orEmpty(),
                    expiresAtMs = Long.MAX_VALUE,
                    fromCache = true,
                ),
            )
        }
        val s = settings.value
        return runCatching { wave.resolver.resolve(id, s.lowData, s.cacheUrls, preferFallback = id in preferFallback) }
    }

    private fun audioItemFor(id: String, resolved: ResolvedStream): MediaItem =
        MediaItem.Builder()
            .setUri(resolved.url)
            .setMediaId(id)
            // URLs change every resolve, so key the disk cache by video + format instead.
            .setCustomCacheKey("$id:${resolved.itag}")
            .build()

    /** Puts [songs] right after the current song. Starts playing if nothing is loaded. */
    fun playNext(songs: List<Song>) {
        if (songs.isEmpty()) return
        if (queueIndex < 0) return playQueue(songs, 0, "Queue", autoplay = false)
        val ids = songs.map { it.videoId }.toSet()
        val current = queueSongs[queueIndex]
        val before = queueSongs.take(queueIndex + 1).filterIndexed { i, s -> i == queueIndex || s.videoId !in ids }
        val after = queueSongs.drop(queueIndex + 1).filter { it.videoId !in ids }
        queueSongs = before + songs.filter { it.videoId != current.videoId } + after
        queueIndex = before.size - 1
        publishQueue()
    }

    /** Adds [songs] at the end of the queue. With nothing loaded, loads the first one paused. */
    fun addToQueue(songs: List<Song>) {
        if (songs.isEmpty()) return
        if (queueIndex < 0) return playQueue(songs, 0, "Queue", autoplay = false)
        queueSongs = queueSongs + songs
        publishQueue()
    }

    /** Jumps to a song already in the queue. */
    fun playAt(index: Int) {
        if (index !in queueSongs.indices) return
        queueIndex = index
        publishQueue()
        startPlayback(queueSongs[index].videoId)
    }

    fun removeFromQueue(index: Int) {
        if (index !in queueSongs.indices || index == queueIndex) return
        queueSongs = queueSongs.filterIndexed { i, _ -> i != index }
        if (index < queueIndex) queueIndex--
        publishQueue()
    }

    /** Removes the songs at [indices], all but the one playing. */
    fun removeManyFromQueue(indices: Set<Int>) {
        val drop = indices.filter { it in queueSongs.indices && it != queueIndex }.toSet()
        if (drop.isEmpty()) return
        queueSongs = queueSongs.filterIndexed { i, _ -> i !in drop }
        queueIndex -= drop.count { it < queueIndex }
        publishQueue()
    }

    fun moveInQueue(from: Int, to: Int) {
        if (from !in queueSongs.indices || to !in queueSongs.indices || from == to) return
        val list = queueSongs.toMutableList()
        val song = list.removeAt(from)
        list.add(to, song)
        queueIndex = when {
            from == queueIndex -> to
            from < queueIndex && to >= queueIndex -> queueIndex - 1
            from > queueIndex && to <= queueIndex -> queueIndex + 1
            else -> queueIndex
        }
        queueSongs = list
        publishQueue()
    }

    /** Plays [song] now and fills the queue with YouTube Music's radio for it. */
    /** Name of the radio being fetched right now (its queue name), for the radio button's spinner. */
    val radioStarting = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    fun startRadio(song: Song) {
        val name = "${song.title} radio"
        playQueue(listOf(song), 0, name)
        radioJob = viewModelScope.launch {
            radioStarting.value = name
            val (songs, next) = try {
                runCatching { wave.ytm.radio(song.videoId) }.getOrNull()
            } finally {
                if (radioStarting.value == name) radioStarting.value = null
            } ?: return@launch
            radioContinuation = next
            queueSongs = queueSongs + songs.filter { it.videoId != song.videoId }
            publishQueue()
        }
    }

    /** Plays a watch playlist (an artist's shuffle or mix button, an album). */
    fun playWatch(videoId: String?, playlistId: String?, params: String?, name: String) {
        radioJob?.cancel()
        radioJob = viewModelScope.launch {
            radioStarting.value = name
            val result = try { runCatching {
                if (videoId != null) {
                    wave.ytm.radio(videoId, playlistId, params)
                } else {
                    wave.ytm.watchPlaylist(requireNotNull(playlistId), params) to null
                }
            } } finally {
                if (radioStarting.value == name) radioStarting.value = null
            }
            result.getOrNull() ?: run {
                val e = result.exceptionOrNull()
                _ui.update { it.copy(notice = "Couldn't start playback: ${e?.message}") }
                return@launch
            }
            val songs = result.getOrThrow().first
            if (songs.isEmpty()) return@launch
            playQueue(songs, 0, name)
            radioContinuation = result.getOrThrow().second
        }
    }

    /** Tops up a radio queue when fewer than five songs are left. */
    private fun extendRadioIfNeeded() {
        val token = radioContinuation ?: return
        if (queueSongs.size - queueIndex > 5 || radioJob?.isActive == true) return
        radioJob = viewModelScope.launch {
            val (songs, next) = runCatching { wave.ytm.radioMore(token) }.getOrNull() ?: return@launch
            radioContinuation = next
            val have = queueSongs.map { it.videoId }.toSet()
            queueSongs = queueSongs + songs.filter { it.videoId !in have }
            publishQueue()
        }
    }

    /**
     * Whether playback is meant to be going: true while a new song buffers, so the play button
     * and status don't flick to "paused" for the moment between one song and the next.
     */
    private fun Player.wantsToPlay() = playWhenReady && playbackState != Player.STATE_ENDED && playerError == null

    fun togglePause() {
        val p = player ?: run { resumeRestored(); return }
        if (p.wantsToPlay()) {
            finishOutgoing()
            p.pause()
        } else {
            if (p.playbackState == Player.STATE_ENDED) p.seekTo(0)
            p.play()
        }
    }

    /** Sets play/pause explicitly (the media notification and lock screen). */
    fun setPlaying(playing: Boolean) {
        val p = player ?: run { if (playing) resumeRestored(); return }
        if (p.wantsToPlay() != playing) togglePause()
    }

    /** The player's live position, read on demand by the media session. */
    fun livePositionMs(): Long = player?.currentPosition ?: _ui.value.positionMs

    fun seekToMs(ms: Long) {
        val p = player ?: return seekRestored(ms)
        p.seekTo(ms.coerceAtLeast(0))
    }

    /** Stops playback and clears the queue, which hides the mini player. */
    fun stop() {
        endPlay("stopped")
        playJob?.cancel()
        radioJob?.cancel()
        radioContinuation = null
        restored = null
        sleepJob?.cancel()
        sleepTimer.value = null
        finishOutgoing()
        releasePlayer()
        destroyPlayer()
        queueToken++
        queueSongs = emptyList()
        queueIndex = -1
        queueName = null
        publishQueue()
        serviceStarted = false
        // The art colours stay for the mini player's fade-out, but the album-art accent goes back
        // to plain white/black with no song open.
        _ui.update { UiState(input = it.input, artTintDark = it.artTintDark, artTintLight = it.artTintLight, artSeed = it.artSeed, artDominant = it.artDominant, artPoints = it.artPoints) }
    }

    fun seekTo(fraction: Float) {
        val p = player ?: return seekRestored((_ui.value.durationMs * fraction.coerceIn(0f, 1f)).toLong())
        val duration = p.duration
        if (duration > 0) p.seekTo((duration * fraction.coerceIn(0f, 1f)).toLong())
    }

    /** Restarts the song, or goes to the previous one if it's within the first 3 seconds. */
    fun skipPrevious() {
        val p = player
        if (p == null && restored != null && (restored!!.positionMs > 3_000 || queueIndex <= 0)) {
            seekRestored(0)
            return
        }
        if (p != null && (p.currentPosition > 3_000 || queueIndex <= 0)) {
            p.seekTo(0)
            return
        }
        if (queueIndex > 0) {
            endPlay("previous")
            queueIndex--
            publishQueue()
            startPlayback(queue[queueIndex], startReason = "previous")
        }
    }

    /**
     * The full player's artwork URL for a song. The player's card stack builds the next songs'
     * cards with this too, so a card already has its picture loaded when it becomes the song.
     */
    fun artworkUrlFor(song: Song): String = artworkUrlFor(song.videoId, song.thumbnailUrl)

    private fun artworkUrlFor(id: String, art: String?): String {
        val small = settings.value.smallThumbnails
        return art?.let { Thumbs.square(it, if (small) 544 else 1080) }
            ?: Thumbnails.url(id, small = small, large = true)
    }

    /** The song before this one, never a restart of this one (the artwork swipe). */
    /** Whether [skipPrevious] would go back a song right now, rather than restart this one. */
    fun previousChangesSong(): Boolean {
        if (queueIndex <= 0) return false
        val position = player?.currentPosition ?: restored?.positionMs ?: 0L
        return position <= 3_000
    }

    fun playPrevious() {
        if (queueIndex <= 0) return
        endPlay("previous")
        queueIndex--
        publishQueue()
        startPlayback(queue[queueIndex], startReason = "previous")
    }

    fun skipNext() = advanceNext(autoplay = true)

    /** The next song; [autoplay] false loads it paused (after an end-of-song sleep timer). */
    private fun advanceNext(autoplay: Boolean) {
        if (queue.isEmpty()) return
        // Still going means it was skipped; a song that finished has already been ended.
        val startReason = if (plays.active) "next" else "auto"
        if (queueIndex + 1 >= queue.size) {
            // Looping the list: back to the first song.
            if (loopMode.value != LoopMode.All) return
            endPlay("next")
            queueIndex = 0
            publishQueue()
            startPlayback(queue[0], autoplay = autoplay, startReason = startReason)
            return
        }
        endPlay("next")
        queueIndex++
        publishQueue()
        startPlayback(queue[queueIndex], autoplay = autoplay, startReason = startReason)
    }

    fun updateSettings(transform: (SpeedSettings) -> SpeedSettings) {
        val before = settings.value
        wave.settings.update(transform)
        val after = settings.value
        if (!before.prewarm && after.prewarm) wave.prewarm()
        if (before.skipSilence != after.skipSilence) exo?.skipSilenceEnabled = after.skipSilence
        if (before.normalizeVolume != after.normalizeVolume) _ui.value.currentId?.let(::applyLoudness)
        if ((before.crossfadeSec > 0) != (after.crossfadeSec > 0)) prepareNext()
        if (before.lyricsProviders != after.lyricsProviders || before.preferSyncedLyrics != after.preferSyncedLyrics) wave.lyrics.clearCache()
    }

    fun clearCaches() {
        endPlay("stopped")
        playJob?.cancel()
        finishOutgoing()
        releasePlayer()
        destroyPlayer()
        pending = null
        wave.resolver.clear()
        viewModelScope.launch(Dispatchers.IO) { wave.clearAudioCache() }
        _ui.update { UiState(input = it.input, notice = "Stream URL cache and audio cache cleared.") }
    }

    /** Songs skipped in a row because they couldn't play offline. */
    private var offlineSkips = 0

    /**
     * A queued Spotify song not yet found on YouTube: the player shows it at once from Spotify's
     * title and art while it's looked up, then plays its match in its place.
     */
    private fun startSpotifyStub(id: String, resumeAtMs: Long, autoplay: Boolean) {
        endPlay("replaced")
        playJob?.cancel()
        finishOutgoing()
        releasePlayer()
        val song = known[id]
        val art = song?.thumbnailUrl
        _ui.update {
            UiState(
                input = it.input,
                status = Status.Resolving,
                thumbnailUrl = art,
                artworkUrl = art,
                currentId = id,
                isPlaying = autoplay,
                title = song?.title,
                artist = song?.artist?.ifBlank { null },
                queueName = queueName,
                hasNext = queueIndex + 1 < queue.size,
                artTintDark = it.artTintDark,
                artTintLight = it.artTintLight,
                artSeed = it.artSeed,
                artAccent = it.artAccent,
                artDominant = it.artDominant,
            )
        }
        art?.let(::extractArtColors)
        val token = queueToken
        playJob = viewModelScope.launch {
            val real = runCatching { wave.spotify.youtubeForStub(song ?: Song(id, "", "", 0)) }.getOrNull()
            if (queueToken != token || _ui.value.currentId != id) return@launch
            if (real == null) {
                _ui.update { it.copy(status = Status.Error, isPlaying = false, error = "No YouTube match for \"${song?.title.orEmpty()}\"") }
                if (queueIndex + 1 < queue.size) skipNext()
                return@launch
            }
            swapStub(queueIndex, id, real)
            startPlayback(real.videoId, resumeAtMs = resumeAtMs, autoplay = autoplay)
        }
    }

    /** Puts a Spotify stand-in's YouTube match in its place in the queue. */
    private fun swapStub(index: Int, id: String, real: Song) {
        if (queueSongs.getOrNull(index)?.videoId != id) return
        queueSongs = queueSongs.toMutableList().also { it[index] = real }
        unshuffled = unshuffled?.map { if (it.videoId == id) real else it }
        publishQueue()
    }

    private var matchAheadJob: Job? = null
    /** Spotify stand-ins YouTube had nothing for, so they aren't asked about again. */
    private val unmatched = HashSet<String>()

    /**
     * Finds the next few Spotify stand-ins on YouTube while this song plays, so a slow answer
     * never leaves a gap between songs.
     */
    private fun matchAhead() {
        if (matchAheadJob?.isActive == true) return
        matchAheadJob = viewModelScope.launch {
            while (true) {
                val ahead = (queueIndex + 1..queueIndex + MATCH_AHEAD).mapNotNull { queueSongs.getOrNull(it) }
                val stub = ahead.firstOrNull { it.videoId.startsWith(com.ruskcoder.wavemusic.data.spotify.SPOTIFY_STUB) && it.videoId !in unmatched } ?: break
                val real = runCatching { wave.spotify.youtubeForStub(stub) }.getOrNull()
                if (real == null) {
                    unmatched += stub.videoId
                    continue
                }
                val at = queueSongs.indexOfFirst { it.videoId == stub.videoId }
                if (at <= queueIndex) break
                swapStub(at, stub.videoId, real)
            }
        }
    }

    private fun startPlayback(id: String, attempt: Int = 0, resumeAtMs: Long = 0, autoplay: Boolean = true, startReason: String = "selected") {
        if (id.startsWith(com.ruskcoder.wavemusic.data.spotify.SPOTIFY_STUB)) return startSpotifyStub(id, resumeAtMs, autoplay)
        // A retry carries on with the same play; anything else replaces what was playing.
        if (attempt == 0) {
            endPlay("replaced")
            plays.begin(id, startReason, resumeAtMs)
        }
        val s = settings.value
        val wasPrefetched = pending?.key == keyOf(id, s)
        // Preloaded from search (or ahead in the queue): carry on from what's already fetched.
        wave.preloader.handOff(id)

        tapAtMs = SystemClock.elapsedRealtime()
        restored = null
        extendRadioIfNeeded()
        val art = known[id]?.thumbnailUrl
        playJob?.cancel()
        finishOutgoing()
        releasePlayer()
        userVolume = 1f
        _ui.update {
            UiState(
                input = it.input,
                status = Status.Resolving,
                // YouTube Music songs come with square album art; plain videos use the video frame.
                thumbnailUrl = art?.let { Thumbs.square(it, 226) } ?: Thumbnails.url(id, small = true),
                artworkUrl = artworkUrlFor(id, art),
                currentId = id,
                // The new song starts playing by itself: show it as playing from the start.
                isPlaying = autoplay,
                isVideo = known[id]?.isVideo == true,
                title = known[id]?.title,
                artist = known[id]?.artist?.ifBlank { null },
                queueName = queueName,
                hasNext = queueIndex + 1 < queue.size,
                // Resuming (a retry, or a restored queue) shows where it carries on from.
                positionMs = resumeAtMs,
                bufferedMs = 0,
                durationMs = if (resumeAtMs > 0) it.durationMs else 0,
                // Keep the last colours until the new ones are ready, so the tint fades instead of flashing.
                artTintDark = it.artTintDark,
                artTintLight = it.artTintLight,
                artSeed = it.artSeed,
                artAccent = it.artAccent,
                artDominant = it.artDominant,
                artPoints = it.artPoints,
            )
        }
        extractArtColors(art?.let { Thumbs.square(it, 226) } ?: Thumbnails.url(id, small = true))

        val wantsVideo = videoMode.value && known[id]?.isVideo == true
        // Full screen carries on into the next video, but not into a song with no video.
        if (!wantsVideo) videoFullscreen.value = false
        playJob = viewModelScope.launch {
            // Fetched alongside the audio so the video is usually ready when playback starts.
            val video = if (wantsVideo) async { runCatching { wave.resolver.resolveVideo(id) } } else null
            if (video != null) _ui.update { it.copy(videoLoading = true) }
            // A downloaded song plays from its file: no extraction, no network.
            var result = if (wave.downloads.fileFor(id) != null) streamFor(id) else resolveAsync(id, s).await()
            pending = null
            // YouTube has pulled this upload (e.g. a "Topic" track taken down): play another
            // upload of the same song instead, still shown as this one.
            if (result.isFailure && isUnavailable(result.exceptionOrNull())) {
                alternativeStream(id, s)?.let { result = Result.success(it) }
            }
            val resolved = result.getOrElse { e ->
                android.util.Log.w("WavePlayback", "$id: no stream (online=${com.ruskcoder.wavemusic.data.isOnline(getApplication())})", e)
                // Offline, a song that isn't saved is skipped, so a playlist plays what it can.
                // Capped at one pass through the queue, in case nothing in it is saved.
                if (!com.ruskcoder.wavemusic.data.isOnline(getApplication()) && offlineSkips < queue.size && queueIndex + 1 < queue.size) {
                    offlineSkips++
                    skipNext()
                    return@launch
                }
                offlineSkips = 0
                _ui.update { it.copy(status = Status.Error, isPlaying = false, error = "Couldn't get a stream: ${e.message ?: e.javaClass.simpleName}") }
                return@launch
            }
            offlineSkips = 0

            current = Current(id, s.lowData, resolved.fromCache, attempt)
            android.util.Log.i("WavePlayback", "$id attempt $attempt: ${resolved.codec} itag ${resolved.itag} (${if (resolved.fromCache) "cached URL" else "extracted"})")
            _ui.update {
                it.copy(
                    status = Status.Buffering,
                    title = known[id]?.title ?: resolved.title,
                    artist = known[id]?.artist ?: resolved.artist.ifBlank { null },
                    codec = resolved.codec,
                    kbps = resolved.kbps,
                    streamLabel = "itag ${resolved.itag} · ${resolved.codec} · ~${resolved.kbps} kbps",
                    resolveWaitMs = SystemClock.elapsedRealtime() - tapAtMs,
                    resolveSource = when {
                        resolved.fromCache -> "URL cache"
                        wasPrefetched -> "resolved on paste"
                        else -> "extracted after tap"
                    },
                    extractionMs = resolved.extractionMs.takeIf { !resolved.fromCache },
                )
            }
            // Wait briefly for the video so playback doesn't restart when it arrives a moment later.
            val early = video?.let { kotlinx.coroutines.withTimeoutOrNull(3_000) { it.await() } }
            startPlayer(id, resolved, s, resumeAtMs, early?.getOrNull(), playWhenReady = autoplay)
            if (video != null && early == null) {
                video.await().getOrNull()?.let { attachVideo(id, it) } ?: videoFailed()
            } else if (early != null && early.isFailure) {
                videoFailed()
            }
        }
    }

    /** Shows the video instead of the artwork (music videos only), or switches back. */
    fun toggleVideo() {
        val on = !videoMode.value
        videoMode.value = on
        val id = _ui.value.currentId ?: return
        if (!_ui.value.isVideo) return
        if (!on) {
            videoJob?.cancel()
            setVideoEnabled(false)
            return
        }
        if (videoAttachedFor == id) {
            setVideoEnabled(true)
            return
        }
        videoJob?.cancel()
        _ui.update { it.copy(videoLoading = true) }
        videoJob = viewModelScope.launch {
            val stream = runCatching { wave.resolver.resolveVideo(id) }.getOrNull()
            if (_ui.value.currentId != id || !videoMode.value) return@launch
            if (stream != null) attachVideo(id, stream) else videoFailed()
        }
    }

    private fun videoFailed() {
        videoMode.value = false
        _ui.update { it.copy(videoLoading = false) }
        android.widget.Toast.makeText(getApplication(), "Couldn't load the video for this song", android.widget.Toast.LENGTH_SHORT).show()
    }

    /** Merges [stream] into the playing audio, carrying on from the current position. */
    private fun attachVideo(id: String, stream: com.ruskcoder.wavemusic.data.VideoStream) {
        val p = player ?: return
        val src = sources ?: return
        val audio = audioItem ?: return
        if (_ui.value.currentId != id) return
        queuedNext = null
        p.setMediaSource(mergedSource(src, audio, id, stream), p.currentPosition.coerceAtLeast(0))
        p.prepare()
        videoAttachedFor = id
        setVideoEnabled(videoMode.value)
        prepareNext()
    }

    private fun mergedSource(
        src: androidx.media3.exoplayer.source.MediaSource.Factory,
        audio: MediaItem,
        id: String,
        stream: com.ruskcoder.wavemusic.data.VideoStream,
    ): androidx.media3.exoplayer.source.MediaSource {
        val videoItem = MediaItem.Builder()
            .setUri(stream.url)
            .setMediaId(id)
            .setCustomCacheKey("$id:v${stream.itag}")
            .build()
        // Clipped to the shorter of the two, so a slightly longer video can't hold the song open.
        return androidx.media3.exoplayer.source.MergingMediaSource(
            /* adjustPeriodTimeOffsets = */ false,
            /* clipDurations = */ true,
            src.createMediaSource(audio),
            src.createMediaSource(videoItem),
        )
    }

    /** Disabling the video track also stops its stream loading, so audio-only costs no extra data. */
    private fun setVideoEnabled(on: Boolean) {
        val p = player ?: return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_VIDEO, !on)
            .build()
        val showing = on && videoAttachedFor == _ui.value.currentId
        videoPlayer.value = if (showing) p else null
        if (!on) videoFullscreen.value = false
        _ui.update { it.copy(videoLoading = false) }
    }

    private fun extractArtColors(url: String) {
        viewModelScope.launch {
            val c = sampleArt(url) ?: return@launch
            _ui.update(c::applyTo)
        }
    }

    /**
     * The colours of the art the appearance previews show while nothing plays, so they (and the
     * album-art accent) look as they would with that song playing. Null when there's none.
     */
    val previewArt = MutableStateFlow<ArtColors?>(null)
    private var previewArtUrl: String? = null

    /** Samples [url] for [previewArt]; null clears it (the preview page closed). */
    fun showPreviewArt(url: String?) {
        if (url == previewArtUrl) return
        previewArtUrl = url
        previewArt.value = null
        if (url == null) return
        viewModelScope.launch {
            val c = sampleArt(url)
            if (previewArtUrl == url) previewArt.value = c
        }
    }

    /** Samples the center square of the thumbnail (YouTube pillarboxes square album art). */
    private suspend fun sampleArt(url: String): ArtColors? {
        return run {
            val colors = withContext(Dispatchers.Default) {
                runCatching {
                    val app = getApplication<Application>()
                    val request = ImageRequest.Builder(app).data(url).allowHardware(false).size(160).build()
                    val bitmap = (app.imageLoader.execute(request) as? SuccessResult)?.drawable?.toBitmap()
                        ?: return@runCatching null
                    val side = minOf(bitmap.width, bitmap.height)
                    val left = (bitmap.width - side) / 2
                    val top = (bitmap.height - side) / 2
                    val palette = Palette.from(bitmap).setRegion(left, top, left + side, top + side).generate()
                    val dark = palette.darkVibrantSwatch ?: palette.darkMutedSwatch ?: palette.dominantSwatch
                    val light = palette.lightVibrantSwatch ?: palette.lightMutedSwatch ?: palette.dominantSwatch
                    val seed = palette.vibrantSwatch ?: palette.lightVibrantSwatch ?: palette.dominantSwatch
                    val accent = pickAccent(bitmap, left, top, side, palette)
                    // Each sample point's colour: the average of a small patch around it.
                    val patch = (side / 10).coerceAtLeast(1)
                    val points = ArtSamplePoints.map { (fx, fy) ->
                        val cx = left + (fx * side).toInt()
                        val cy = top + (fy * side).toInt()
                        var r = 0L; var g = 0L; var b = 0L; var n = 0
                        for (y in (cy - patch).coerceAtLeast(top) until (cy + patch).coerceAtMost(top + side)) {
                            for (x in (cx - patch).coerceAtLeast(left) until (cx + patch).coerceAtMost(left + side)) {
                                val c = bitmap.getPixel(x, y)
                                r += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; b += c and 0xFF; n++
                            }
                        }
                        if (n == 0) 0xFF000000.toInt() else (0xFF shl 24) or ((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (b / n).toInt()
                    }
                    ArtColors(dark?.rgb, light?.rgb, seed?.rgb, palette.dominantSwatch?.rgb, accent, points)
                }.getOrNull()
            }
            colors
        }
    }

    /**
     * The accent for a cover, judged by how much of it each colour covers. [palette] skips black
     * and white, so on a mostly black cover a small yellow dot can be nearly all it sees; here a
     * second palette counts every pixel, and a colour has to cover enough of the whole cover to
     * be picked. Mostly neutral covers give null.
     */
    private fun pickAccent(bitmap: android.graphics.Bitmap, left: Int, top: Int, side: Int, palette: Palette): Int? {
        val all = Palette.from(bitmap).setRegion(left, top, left + side, top + side).clearFilters().generate()
        val total = all.swatches.sumOf { it.population }.takeIf { it > 0 } ?: return null
        fun share(s: Palette.Swatch) = s.population.toFloat() / total
        // Colourful: clearly tinted, and neither near black nor near white.
        fun colorful(s: Palette.Swatch) = s.hsl[1] >= ACCENT_MIN_SATURATION && s.hsl[2] in 0.12f..0.92f
        val colorful = all.swatches.filter(::colorful)
        if (colorful.sumOf { it.population }.toFloat() / total < ACCENT_MIN_COLORFUL) return null
        return listOfNotNull(palette.vibrantSwatch, palette.lightVibrantSwatch)
            .firstOrNull { share(it) >= ACCENT_MIN_SHARE }?.rgb
            ?: colorful.maxByOrNull { it.population }?.takeIf { share(it) >= ACCENT_MIN_SHARE }?.rgb
    }

    private fun isUnavailable(e: Throwable?): Boolean {
        val m = e?.toString()?.lowercase() ?: return false
        return "not available" in m || "unavailable" in m || "unplayable" in m
    }

    /** Another upload of [id]'s song (same title and artist), resolved; null when none plays. */
    private suspend fun alternativeStream(id: String, s: SpeedSettings): ResolvedStream? {
        val song = known[id] ?: return null
        if (!com.ruskcoder.wavemusic.data.isOnline(getApplication())) return null
        fun norm(t: String) = t.lowercase()
            .replace(Regex("""\(.*?\)|\[.*?]|feat\..*"""), "")
            .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
            .trim()
        val title = norm(song.title)
        if (title.isEmpty()) return null
        val artists = song.artist.lowercase()
        val page = runCatching { wave.ytm.search("${song.title} ${song.artist}") }.getOrNull() ?: return null
        val candidates = buildList {
            (page.top?.item as? com.ruskcoder.wavemusic.data.innertube.SongItem)?.let { add(it.song) }
            page.top?.songs?.forEach { add(it.song) }
            page.items.filterIsInstance<com.ruskcoder.wavemusic.data.innertube.SongItem>().forEach { add(it.song) }
        }.distinctBy { it.videoId }.filter { c ->
            val t = norm(c.title)
            val sameTitle = t.isNotEmpty() && (t.contains(title) || title.contains(t))
            val sameArtist = artists.isBlank() || c.artist.lowercase().split(",", "&", " and ")
                .map { it.trim() }.any { it.isNotEmpty() && artists.contains(it) }
            c.videoId != id && sameTitle && sameArtist
        }
        for (c in candidates.take(3)) {
            val r = runCatching { wave.resolver.resolve(c.videoId, s.lowData, s.cacheUrls) }.getOrNull() ?: continue
            android.util.Log.i("WavePlayback", "$id is unavailable; playing ${c.videoId} (${c.title}) instead")
            return r
        }
        return null
    }

    private fun resolveAsync(id: String, s: SpeedSettings): Deferred<Result<ResolvedStream>> {
        val key = keyOf(id, s)
        pending?.takeIf { it.key == key }?.let { return it.result }
        val result = viewModelScope.async {
            runCatching { wave.resolver.resolve(id, s.lowData, s.cacheUrls, preferFallback = id in preferFallback) }
        }
        pending = Pending(key, result)
        return result
    }

    /** The reusable player, built (or rebuilt, when a setting it's built with changed) as needed. */
    private fun obtainPlayer(s: SpeedSettings): ExoPlayer {
        val key = "${s.fastStart}|${s.chunkedRanges}|${s.diskCache}"
        exo?.let { if (exoKey == key) return it }
        destroyPlayer()
        val newStats = PlaybackStats()
        val built = PlayerFactory.create(getApplication(), wave, s, newStats)
        val p = built.player
        p.addListener(listener)
        exo = p
        exoKey = key
        sources = built.sources
        stats = newStats
        enhancer = runCatching { android.media.audiofx.LoudnessEnhancer(p.audioSessionId).apply { enabled = false } }.getOrNull()
        return p
    }

    /** Releases the reusable player itself (stop, clearing caches, or a rebuild). */
    private fun destroyPlayer() {
        runCatching { enhancer?.release() }
        enhancer = null
        exo?.let {
            it.removeListener(listener)
            it.release()
        }
        exo = null
        exoKey = null
        sources = null
    }

    private fun startPlayer(
        id: String,
        resolved: ResolvedStream,
        s: SpeedSettings,
        resumeAtMs: Long = 0,
        video: com.ruskcoder.wavemusic.data.VideoStream? = null,
        playWhenReady: Boolean = true,
        fadeInMs: Long = 0,
    ) {
        val p = obtainPlayer(s)
        stats.networkBytes.set(0)
        stats.cacheBytes.set(0)
        val audio = audioItemFor(id, resolved)
        audioItem = audio
        if (video != null) {
            p.setMediaSource(mergedSource(sources!!, audio, id, video))
            videoAttachedFor = id
        } else {
            p.setMediaItem(audio)
        }
        p.repeatMode = if (loopMode.value == LoopMode.One) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        p.skipSilenceEnabled = s.skipSilence
        p.playWhenReady = playWhenReady
        if (resumeAtMs > 0) p.seekTo(resumeAtMs)
        p.prepare()
        player = p
        if (fadeInMs > 0) {
            fadeFactor = 0f
            fadeTo(1f, fadeInMs)
        } else if (fadeJob?.isActive != true) {
            fadeFactor = 1f
        }
        applyLoudness(id)
        preloadAhead()
        prepareNext()
        // A start that never gets going (stuck loading at the very beginning, with no error) is
        // treated like a failed one, so it retries instead of spinning forever.
        stallJob?.cancel()
        // Only when nothing is arriving: on a slow connection that is still delivering, restarting
        // would throw away the connection and make the wait longer.
        val playerStats = stats
        stallJob = viewModelScope.launch {
            var lastBytes = playerStats.networkBytes.get() + playerStats.cacheBytes.get()
            var idleMs = 0L
            while (isActive && player === p) {
                delay(1_000)
                val bytes = playerStats.networkBytes.get() + playerStats.cacheBytes.get()
                idleMs = if (bytes != lastBytes) 0 else idleMs + 1_000
                lastBytes = bytes
                val starting = p.playWhenReady && p.playbackState == Player.STATE_BUFFERING && p.currentPosition < 500
                if (!starting) {
                    if (p.playbackState == Player.STATE_READY || p.currentPosition >= 500) break
                    continue
                }
                if (idleMs >= STALL_IDLE_MS) {
                    listener.onPlayerError(
                        PlaybackException("Stuck loading", null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT),
                    )
                    break
                }
            }
        }
        _ui.update { it.copy(hasPlayer = true) }
        if (video != null) setVideoEnabled(videoMode.value)

        ticker?.cancel()
        ticker = viewModelScope.launch {
            while (isActive) {
                val pl = player ?: break
                _ui.update {
                    it.copy(
                        positionMs = pl.currentPosition,
                        bufferedMs = pl.bufferedPosition,
                        durationMs = pl.duration.coerceAtLeast(0),
                        networkBytes = stats.networkBytes.get(),
                        cacheBytes = stats.cacheBytes.get(),
                    )
                }
                plays.tick(pl.currentPosition)
                maybeCrossfade(pl)
                delay(250)
            }
        }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            val ended = events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) && player.playbackState == Player.STATE_ENDED
            if (ended) plays.end("finished", player.currentPosition)
            val more = queueIndex + 1 < queue.size || loopMode.value == LoopMode.All
            if (ended && sleepTimer.value?.endOfSong == true) {
                // The end-of-song sleep timer: stop here, with the next song loaded and paused.
                sleepTimer.value = null
                if (more) {
                    viewModelScope.launch { advanceNext(autoplay = false) }
                    return
                }
            } else if (ended && more) {
                // The next song wasn't ready in time to follow on by itself: start it now,
                // outside the player's own callback.
                viewModelScope.launch { skipNext() }
                return
            }
            val playing = player.isPlaying
            _ui.update { st ->
                st.copy(
                    isPlaying = player.wantsToPlay(),
                    status = when {
                        player.playerError != null -> Status.Error
                        playing -> Status.Playing
                        player.playbackState == Player.STATE_BUFFERING -> Status.Buffering
                        player.playbackState == Player.STATE_ENDED -> Status.Ended
                        player.playbackState == Player.STATE_READY -> Status.Paused
                        else -> st.status
                    },
                    timeToAudioMs = st.timeToAudioMs
                        ?: if (playing) SystemClock.elapsedRealtime() - tapAtMs else null,
                )
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val id = _ui.value.currentId ?: return
            val p = exo ?: return
            plays.setPlaying(id, isPlaying, p.currentPosition)
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady) plays.paused()
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            when (reason) {
                // Straight on to the next song (gapless), or round again (repeat one).
                Player.DISCONTINUITY_REASON_AUTO_TRANSITION -> {
                    val id = newPosition.mediaItem?.mediaId ?: return
                    val again = newPosition.mediaItemIndex == oldPosition.mediaItemIndex
                    plays.end("finished", oldPosition.positionMs)
                    plays.begin(id, if (again) "repeat" else "auto", newPosition.positionMs)
                    if (exo?.isPlaying == true) plays.setPlaying(id, true, newPosition.positionMs)
                }
                Player.DISCONTINUITY_REASON_SEEK -> plays.seeked(oldPosition.positionMs, newPosition.positionMs)
                else -> plays.moved(oldPosition.positionMs, newPosition.positionMs)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) return
            val q = queuedNext ?: return
            if (!q.inPlayer || mediaItem?.mediaId != q.id) return
            viewModelScope.launch { advanceGapless(q) }
        }

        override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                val aspect = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                _ui.update { it.copy(videoAspect = aspect) }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val cur = current
            // The song queued for gapless playback failed to load, right at the end of this one:
            // start it the usual way (resolving it again) rather than retrying this song.
            val p = this@PlayerViewModel.player
            val q = queuedNext
            if (q != null && q.inPlayer && p != null && p.duration > 0 && p.currentPosition >= p.duration - 3_000) {
                android.util.Log.w("WavePlayback", "Queued ${q.id} failed: ${error.errorCodeName}", error)
                plays.end("finished", p.currentPosition)
                queuedNext = null
                wave.resolver.invalidate(q.id, settings.value.lowData)
                preferFallback += q.id
                viewModelScope.launch { skipNext() }
                return
            }
            val httpFailure = generateSequence(error as Throwable) { it.cause }
                .any { it is HttpDataSource.HttpDataSourceException }

            // A cached URL can be revoked before its expiry, and some streams just won't play:
            // re-extract once and carry on from where it stopped. A failure mid-song (a 403 after
            // the first chunks played) means this client's URLs don't hold up, so switch extractor.
            // Up to two retries: a fresh extraction first (unless the URL wasn't a cached one, or
            // it broke mid-song), then the other extractor.
            android.util.Log.w("WavePlayback", "${cur?.videoId} attempt ${cur?.attempt} failed: ${error.errorCodeName}", error)
            if (cur != null && cur.attempt < 2) {
                val resumeAt = this@PlayerViewModel.player?.currentPosition?.coerceAtLeast(0) ?: 0
                wave.resolver.invalidate(cur.videoId, cur.lowData)
                if (cur.attempt >= 1 || !httpFailure || !cur.fromCache || resumeAt > 0) preferFallback += cur.videoId
                startPlayback(cur.videoId, attempt = cur.attempt + 1, resumeAtMs = resumeAt)
                return
            }
            _ui.update { it.copy(status = Status.Error, error = "Playback failed: ${error.errorCodeName}") }
        }
    }

    private var stallJob: Job? = null

    /**
     * Unloads the song: stops the player (kept for the next song) and everything tied to the song.
     * [destroyPlayer] releases the player itself.
     */
    private fun releasePlayer() {
        stallJob?.cancel()
        stallJob = null
        preloadWaitJob?.cancel()
        preloadWaitJob = null
        ticker?.cancel()
        ticker = null
        videoJob?.cancel()
        videoJob = null
        nextJob?.cancel()
        nextJob = null
        nextTarget = null
        queuedNext = null
        loudnessJob?.cancel()
        videoPlayer.value = null
        videoAttachedFor = null
        audioItem = null
        player?.let {
            it.stop()
            it.clearMediaItems()
        }
        player = null
        _ui.update { it.copy(hasPlayer = false, isPlaying = false) }
    }

    private fun keyOf(id: String, s: SpeedSettings) = "$id|${s.lowData}|${s.cacheUrls}"

    private companion object {
        /** How many queued Spotify songs ahead are found on YouTube early. */
        const val MATCH_AHEAD = 3
        const val SLEEP_FADE_MS = 6_000L
        /** How far ahead the playing song must be buffered before upcoming songs are fetched. */
        const val PRELOAD_LEAD_MS = 30_000L
        /** A start with no bytes arriving for this long is retried. */
        const val STALL_IDLE_MS = 10_000L
    }

    override fun onCleared() {
        endPlay("closed")
        savePosition()
        saveJob?.let { if (it.isActive) saveQueueNow() }
        finishOutgoing()
        releasePlayer()
        destroyPlayer()
        wave.mediaSession = null
        session.release()
        sessionPlayer.release()
        getApplication<Application>().stopService(Intent(getApplication(), PlaybackService::class.java))
    }
}
