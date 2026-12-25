package com.ruskcoder.wavemusic.ui.wrapped

import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.ruskcoder.wavemusic.R
import com.ruskcoder.wavemusic.WaveApp
import com.ruskcoder.wavemusic.data.Song
import com.ruskcoder.wavemusic.player.PlayerFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Wrapped's sound: a loop of its own under the words, and the listener's songs on the pages about
 * them, each fading into the next. Its players are apart from the app's, so none of this counts as
 * listening.
 */
@OptIn(UnstableApi::class)
class WrappedAudio(private val wave: WaveApp, private val scope: CoroutineScope) {
    /** The song heard now, for the chip at the top; null for the loop. */
    var song by mutableStateOf<Song?>(null)
        private set
    var muted by mutableStateOf(false)
        private set

    private class Voice(val player: ExoPlayer, val loudness: Float) {
        var level = 0f
        var fade: Job? = null
    }

    private val voices = ArrayList<Voice>()
    private var current: Voice? = null
    private var theme: Voice? = null
    private var wanted: String? = null
    private var loading: Job? = null
    /** Songs loaded or loading, waiting to be chosen. */
    private val ready = LinkedHashMap<String, Deferred<Voice?>>()
    /** Addresses that have played. */
    private val good = HashMap<String, MediaItem>()
    private var saving: Job? = null
    private var held = false

    private fun player(network: Boolean): ExoPlayer {
        val data = if (network) DefaultDataSource.Factory(wave, PlayerFactory.saving(wave)) else DefaultDataSource.Factory(wave)
        return ExoPlayer.Builder(wave)
            // Starts on half a second of sound, and doesn't hoard: several wait at once.
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(15_000, 15_000, 500, 1_000).build())
            .setMediaSourceFactory(DefaultMediaSourceFactory(data))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), false)
            .build()
    }

    private fun raw(id: Int) = MediaItem.fromUri(Uri.parse("android.resource://${wave.packageName}/$id"))

    fun playTheme() {
        if (wanted == THEME) return
        wanted = THEME
        loading?.cancel()
        song = null
        val v = theme ?: Voice(player(false), 0.75f).also {
            it.player.setMediaItem(raw(R.raw.wrapped_theme))
            it.player.repeatMode = Player.REPEAT_MODE_ONE
            it.player.prepare()
            theme = it
            voices += it
        }
        bringIn(v)
    }

    /**
     * Fades [next] in from around its first chorus. Its name shows at once; what was playing drops
     * back if there's a wait for the sound.
     */
    fun play(next: Song) {
        if (wanted == next.videoId) return
        wanted = next.videoId
        loading?.cancel()
        song = next
        loading = scope.launch {
            val coming = ready(next)
            if (withTimeoutOrNull(150) { coming.join() } == null) current?.let { fade(it, 0.2f) }
            val v = coming.await()
            ready.remove(next.videoId)
            if (v != null) {
                voices += v
                bringIn(v)
            } else {
                // Offline or unavailable.
                playTheme()
            }
        }
    }

    /** Gets [songs] to the point of playing, so choosing one is instant, and lets go of any others. */
    fun prepare(songs: List<Song>) {
        val keep = songs.distinctBy { it.videoId }.filter { it.videoId != wanted }.take(MOST)
        val ids = keep.map { it.videoId } + wanted
        ready.keys.filter { it !in ids }.forEach { id -> ready.remove(id)?.let(::drop) }
        keep.forEach { ready(it) }
    }

    @kotlin.OptIn(ExperimentalCoroutinesApi::class)
    private fun ready(s: Song): Deferred<Voice?> {
        ready[s.videoId]?.let { if (!it.isCompleted || (!it.isCancelled && it.getCompleted() != null)) return it }
        return scope.async { load(s) }.also { ready[s.videoId] = it }
    }

    @kotlin.OptIn(ExperimentalCoroutinesApi::class)
    private fun drop(d: Deferred<Voice?>) {
        if (!d.isCompleted) d.cancel() else if (!d.isCancelled) d.getCompleted()?.player?.release()
    }

    /**
     * Saves the part of each of [songs] that Wrapped plays, a few at a time in order, so none of
     * them has to be fetched when its page comes up.
     */
    fun prefetch(songs: List<Song>) {
        saving?.cancel()
        saving = scope.launch {
            val gate = Semaphore(3)
            songs.distinctBy { it.videoId }.forEach { s ->
                gate.acquire()
                launch {
                    try {
                        val v = load(s) ?: return@launch
                        try {
                            // Being read is what saves it.
                            withTimeoutOrNull(8_000) { while (v.player.isLoading && v.player.totalBufferedDuration < SAVED_MS) delay(50) }
                        } finally {
                            v.player.release()
                        }
                    } finally {
                        gate.release()
                    }
                }
            }
        }
    }

    /** [s] ready to play from near its first chorus, or null if there's no getting it. */
    private suspend fun load(s: Song): Voice? {
        wave.downloads.fileFor(s.videoId)?.let { file -> open(s, MediaItem.fromUri(Uri.fromFile(file)))?.let { return it } }
        good[s.videoId]?.let { item -> open(s, item)?.let { return it } }
        // YouTube turns some addresses down (403) that it gave out itself. As in the player, the
        // way round is a new one from a different extractor; then the better quality's.
        repeat(3) { attempt ->
            val lowData = attempt < 2
            try {
                if (attempt > 0) wave.resolver.invalidate(s.videoId, lowData)
                val r = wave.resolver.resolve(s.videoId, lowData = lowData, useCache = attempt == 0, preferFallback = attempt == 1)
                val item = MediaItem.Builder().setUri(r.url).setCustomCacheKey("${s.videoId}:${r.itag}").build()
                open(s, item)?.let {
                    good[s.videoId] = item
                    return it
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("WaveWrapped", "No address for ${s.videoId} (try ${attempt + 1})", e)
            }
        }
        android.util.Log.w("WaveWrapped", "Couldn't play ${s.videoId}")
        return null
    }

    private suspend fun open(s: Song, item: MediaItem): Voice? {
        val v = Voice(player(true), 0.62f)
        var kept = false
        try {
            apply(v)
            v.player.setMediaItem(item, s.durationSec * 1000L * 3 / 10)
            v.player.prepare()
            var waited = 0
            while (v.player.playbackState != Player.STATE_READY && v.player.playerError == null && waited < 10_000) {
                delay(25)
                waited += 25
            }
            kept = v.player.playbackState == Player.STATE_READY
        } finally {
            if (!kept) v.player.release()
        }
        return v.takeIf { kept }
    }

    private fun bringIn(v: Voice) {
        current = v
        if (!held) v.player.play()
        voices.toList().forEach { other -> fade(other, if (other === v) 1f else 0f) }
    }

    private fun fade(v: Voice, to: Float) {
        v.fade?.cancel()
        v.fade = scope.launch {
            val from = v.level
            for (i in 1..STEPS) {
                v.level = from + (to - from) * i / STEPS
                apply(v)
                delay(FADE_MS / STEPS)
            }
            if (to == 0f) {
                v.player.pause()
                if (v !== theme) {
                    voices -= v
                    v.player.release()
                }
            }
        }
    }

    private fun apply(v: Voice) {
        v.player.volume = if (muted) 0f else v.level * v.loudness
    }

    fun toggleMute() {
        muted = !muted
        voices.forEach(::apply)
    }

    /** The pack being torn open. */
    fun crinkle() {
        if (muted) return
        val p = player(false)
        p.setMediaItem(raw(R.raw.wrapped_crinkle))
        p.volume = 0.8f
        p.prepare()
        p.play()
        scope.launch {
            try {
                delay(1_500)
            } finally {
                p.release()
            }
        }
    }

    /** Silent while the page is out of sight. */
    fun hold(on: Boolean) {
        held = on
        if (on) voices.forEach { it.player.pause() } else current?.player?.play()
    }

    fun release() {
        loading?.cancel()
        saving?.cancel()
        ready.values.forEach(::drop)
        ready.clear()
        voices.forEach { it.fade?.cancel(); it.player.release() }
        voices.clear()
        current = null
        theme = null
    }

    private companion object {
        const val THEME = "theme"
        const val STEPS = 24
        const val FADE_MS = 480L
        const val MOST = 6
        const val SAVED_MS = 14_000L
    }
}
