package com.ruskcoder.wavemusic.data.align

import com.ruskcoder.wavemusic.WaveApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** Where turning a song's plain lyrics into synced ones is. */
sealed interface PlainSyncState {
    /** [fraction] is null when how far along isn't known. */
    data class Working(val step: String, val fraction: Float?) : PlainSyncState
    /** Every line with a time; [heard] of them were placed from the singing, the rest estimated. */
    data class Done(val lines: List<TimedLine>, val heard: Int) : PlainSyncState
    data class Failed(val message: String) : PlainSyncState
}

/**
 * Makes line-synced lyrics from plain ones by listening to the whole song: whisper writes down
 * the words sung in each 30-second stretch, and [LineTimer] gives every line a start time from
 * them. Takes a minute or more; it carries on in the background if its dialog is closed. One
 * song at a time.
 */
class PlainSync(private val app: WaveApp) {

    private val _state = MutableStateFlow<Pair<String, PlainSyncState>?>(null)
    val state: StateFlow<Pair<String, PlainSyncState>?> = _state

    private var job: Job? = null

    /** Called when a run the dialog isn't showing finishes, to say so. */
    var onFinishedUnseen: ((videoId: String, PlainSyncState) -> Unit)? = null
    var watching: String? = null

    fun clear(videoId: String) {
        if (_state.value?.first == videoId && _state.value?.second !is PlainSyncState.Working) _state.value = null
    }

    fun cancel() {
        job?.cancel()
        job = null
        if (_state.value?.second is PlainSyncState.Working) _state.value = null
    }

    fun start(videoId: String, lines: List<String>, durationMs: Long) {
        job?.cancel()
        fun set(s: PlainSyncState) {
            _state.value = videoId to s
        }
        set(PlainSyncState.Working("Getting ready…", null))
        job = app.appScope.launch {
            val result = runCatching { run(videoId, lines, durationMs, ::set) }
            if (result.exceptionOrNull() is kotlinx.coroutines.CancellationException) return@launch
            val final = result.fold(
                onSuccess = { it },
                onFailure = { PlainSyncState.Failed(it.message ?: "Something went wrong") },
            )
            set(final)
            if (watching != videoId) onFinishedUnseen?.invoke(videoId, final)
        }
    }

    private suspend fun run(videoId: String, raw: List<String>, durationMs: Long, set: (PlainSyncState) -> Unit): PlainSyncState {
        val lines = LineTimer.usableLines(raw)
        if (lines.size < 2) return PlainSyncState.Failed("There aren't enough lyric lines to sync.")

        set(PlainSyncState.Working("Getting the song's audio…", null))
        val file = SongAudio.fileFor(app, videoId) { f -> set(PlainSyncState.Working("Getting the song's audio…", f)) }

        set(PlainSyncState.Working("Reading the song…", null))
        val end = if (durationMs > 0) durationMs else Long.MAX_VALUE / 1000
        val (samples, firstMs) = withContext(Dispatchers.Default) { SongAudio.decode(file, 0, end) }
        val songMs = if (durationMs > 0) durationMs else samples.size * 1000L / WHISPER_RATE
        if (samples.size < WHISPER_RATE * 10) return PlainSyncState.Failed("The song is too short to sync.")

        set(PlainSyncState.Working("Loading the speech model…", null))
        val model = withContext(Dispatchers.IO) { WhisperModel.load(app.whisperModel.file) }
            ?: return PlainSyncState.Failed("The speech model couldn't be loaded. Try downloading it again in Lyrics settings.")
        val heard = ArrayList<HeardWord>()
        try {
            val stop = coroutineContext[Job]?.invokeOnCompletion { model.abort() }
            try {
                val chunk = CHUNK_MS * WHISPER_RATE / 1000
                val chunks = (samples.size + chunk.toInt() - 1) / chunk.toInt()
                for (c in 0 until chunks) {
                    val from = (c * chunk).toInt()
                    val to = minOf(samples.size, from + chunk.toInt())
                    if (to - from < WHISPER_RATE * 2) break
                    val chunkStartMs = firstMs + from * 1000L / WHISPER_RATE
                    set(PlainSyncState.Working("Listening… ${clock(chunkStartMs)} of ${clock(songMs)}", c.toFloat() / chunks))
                    val prompt = promptFor(lines, chunkStartMs, songMs)
                    val words = withContext(Dispatchers.Default) {
                        model.transcribe(samples.copyOfRange(from, to), prompt)
                    } ?: break
                    words.mapTo(heard) { it.copy(startMs = it.startMs + chunkStartMs, endMs = it.endMs + chunkStartMs) }
                }
            } finally {
                stop?.dispose()
            }
        } finally {
            withContext(Dispatchers.IO) { model.close() }
        }
        coroutineContext[Job]?.let { if (it.isCancelled) throw kotlinx.coroutines.CancellationException() }

        set(PlainSyncState.Working("Lining up the lines…", 1f))
        val timed = withContext(Dispatchers.Default) { LineTimer.time(lines, heard, songMs) }
            ?: return PlainSyncState.Failed("Couldn't make out enough of the singing to place the lines. It works best on songs with clear vocals.")
        return PlainSyncState.Done(timed, timed.count { it.heard })
    }

    /**
     * Primes whisper with the lines likely sung around [atMs], guessed from how far through the
     * song it is (the lyrics are spread over the song).
     */
    private fun promptFor(lines: List<String>, atMs: Long, songMs: Long): String? {
        if (songMs <= 0) return null
        val centre = (lines.size * (atMs + CHUNK_MS / 2) / songMs).toInt()
        val from = (centre - 6).coerceIn(0, lines.size)
        val to = (centre + 6).coerceIn(from, lines.size)
        return lines.subList(from, to).joinToString(" ").take(600).ifBlank { null }
    }

    private fun clock(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return "%d:%02d".format(s / 60, s % 60)
    }

    private companion object {
        const val CHUNK_MS = 30_000L
    }
}
