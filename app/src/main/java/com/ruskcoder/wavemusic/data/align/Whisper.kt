package com.ruskcoder.wavemusic.data.align

import java.io.File

/** One word whisper heard, from [startMs] to [endMs] of the audio it was given. */
data class HeardWord(val startMs: Long, val endMs: Long, val text: String)

/** The whisper.cpp bridge (app/src/main/cpp/wave_whisper.cpp). */
internal object Whisper {
    /** False on phones the native library isn't built for (only 64-bit ARM is). */
    val available: Boolean by lazy {
        runCatching { System.loadLibrary("wave_whisper") }.isSuccess
    }

    external fun nativeInit(path: String): Long
    external fun nativeFree(handle: Long)
    external fun nativeAbort(handle: Long)
    external fun nativeTranscribe(handle: Long, samples: FloatArray, threads: Int, prompt: String?): ByteArray?
    external fun nativeThreads(): Int
}

/** A loaded whisper model. Not thread-safe: one transcription at a time. */
internal class WhisperModel private constructor(private var handle: Long) : AutoCloseable {

    /**
     * The words in [samples] (16 kHz mono), timed from the start of [samples]. [prompt] primes it
     * with the words it should expect. Null when [abort] stopped it or whisper failed.
     */
    fun transcribe(samples: FloatArray, prompt: String?): List<HeardWord>? {
        check(handle != 0L) { "Model closed" }
        // Phones mix fast and slow cores; past four threads the slow ones hold it back.
        val threads = Whisper.nativeThreads().coerceIn(2, 4)
        val bytes = Whisper.nativeTranscribe(handle, samples, threads, prompt) ?: return null
        return String(bytes, Charsets.UTF_8).lineSequence().mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size < 3) return@mapNotNull null
            val text = parts[2].trim()
            if (text.isEmpty()) null else HeardWord(parts[0].toLong(), parts[1].toLong(), text)
        }.toList()
    }

    /** Stops a [transcribe] running on another thread as soon as it can. */
    fun abort() {
        if (handle != 0L) Whisper.nativeAbort(handle)
    }

    override fun close() {
        if (handle != 0L) Whisper.nativeFree(handle)
        handle = 0L
    }

    companion object {
        fun load(file: File): WhisperModel? {
            if (!Whisper.available || !file.isFile) return null
            val h = Whisper.nativeInit(file.absolutePath)
            return if (h == 0L) null else WhisperModel(h)
        }
    }
}
