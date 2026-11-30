package com.ruskcoder.wavemusic.data.align

import com.ruskcoder.wavemusic.WaveApp
import com.ruskcoder.wavemusic.data.LyricLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** Where a song's offset detection is. */
sealed interface AutoOffsetState {
    /** [fraction] is null when how far along isn't known. */
    data class Working(val step: String, val fraction: Float?) : AutoOffsetState
    data class Found(val estimate: OffsetEstimate) : AutoOffsetState
    data class Failed(val message: String) : AutoOffsetState
}

/**
 * Works out a song's lyrics offset by listening to it: picks the stretches of the song with the
 * most synced lines, has whisper write down the words sung there, and matches them to the lyrics
 * (see [LyricsAligner]). One song at a time; it carries on if the offset dialog is closed.
 */
class AutoOffset(private val app: WaveApp) {

    private val _state = MutableStateFlow<Pair<String, AutoOffsetState>?>(null)
    /** The song being (or last) worked on, and how it's going. */
    val state: StateFlow<Pair<String, AutoOffsetState>?> = _state

    private var job: Job? = null

    /** Called when a detection the dialog isn't showing finishes, to say so. */
    var onFinishedUnseen: ((videoId: String, AutoOffsetState) -> Unit)? = null
    /** Whether the offset dialog for that song is open. */
    var watching: String? = null

    fun clear(videoId: String) {
        if (_state.value?.first == videoId && _state.value?.second !is AutoOffsetState.Working) _state.value = null
    }

    fun cancel() {
        job?.cancel()
        job = null
        if (_state.value?.second is AutoOffsetState.Working) _state.value = null
    }

    fun detect(videoId: String, lines: List<LyricLine>, durationMs: Long) {
        job?.cancel()
        fun set(s: AutoOffsetState) {
            _state.value = videoId to s
        }
        set(AutoOffsetState.Working("Getting ready…", null))
        job = app.appScope.launch {
            val result = runCatching { run(videoId, lines, durationMs, ::set) }
            if (result.exceptionOrNull() is kotlinx.coroutines.CancellationException) return@launch
            val final = result.fold(
                onSuccess = { it },
                onFailure = { AutoOffsetState.Failed(it.message ?: "Something went wrong") },
            )
            set(final)
            if (watching != videoId) onFinishedUnseen?.invoke(videoId, final)
        }
    }

    private suspend fun run(videoId: String, lines: List<LyricLine>, durationMs: Long, set: (AutoOffsetState) -> Unit): AutoOffsetState {
        val windows = LyricsAligner.windows(lines, durationMs, WINDOW_MS, MAX_WINDOWS)
        if (windows.isEmpty()) return AutoOffsetState.Failed("These lyrics don't have enough timed lines to match against.")

        set(AutoOffsetState.Working("Getting the song's audio…", null))
        val file = SongAudio.fileFor(app, videoId) { f -> set(AutoOffsetState.Working("Getting the song's audio…", f)) }

        set(AutoOffsetState.Working("Loading the speech model…", null))
        val model = withContext(Dispatchers.IO) { WhisperModel.load(app.whisperModel.file) }
            ?: return AutoOffsetState.Failed("The speech model couldn't be loaded. Try downloading it again in Lyrics settings.")
        val differences = ArrayList<Long>()
        try {
            val job = coroutineContext[Job]
            val stop = job?.invokeOnCompletion { model.abort() }
            try {
                for ((i, window) in windows.withIndex()) {
                    val label = if (windows.size > 1) "Listening (${i + 1} of ${windows.size})…" else "Listening…"
                    set(AutoOffsetState.Working(label, null))
                    val (samples, startMs) = withContext(Dispatchers.Default) { SongAudio.decode(file, window.first, window.last) }
                    if (samples.size < WHISPER_RATE * 5) continue
                    val heard = withContext(Dispatchers.Default) {
                        model.transcribe(samples, LyricsAligner.prompt(lines, window))
                    } ?: break
                    val inSong = heard.map { it.copy(startMs = it.startMs + startMs, endMs = it.endMs + startMs) }
                    differences += LyricsAligner.differences(lines, inSong)
                    // One stretch is enough when it agrees with itself.
                    if (LyricsAligner.estimate(differences)?.confidence == Confidence.High) break
                }
            } finally {
                stop?.dispose()
            }
        } finally {
            withContext(Dispatchers.IO) { model.close() }
        }
        coroutineContext[Job]?.let { if (it.isCancelled) throw kotlinx.coroutines.CancellationException() }

        val estimate = LyricsAligner.estimate(differences)
            ?: return AutoOffsetState.Failed("Couldn't make out enough of the words to match. It works best on songs with clear vocals.")
        if (kotlin.math.abs(estimate.offsetMs) > com.ruskcoder.wavemusic.data.LyricsEditStore.MAX_OFFSET_MS) {
            return AutoOffsetState.Failed("The lyrics seem to be more than 15 seconds off, which is more than the offset can shift. Try other lyrics from Search.")
        }
        return AutoOffsetState.Found(estimate)
    }

    private companion object {
        /** 30 seconds of lyrics plus 15 either side, so lyrics up to 15 s off still land in it. */
        const val WINDOW_MS = 60_000L
        const val MAX_WINDOWS = 3
    }
}
