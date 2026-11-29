package com.ruskcoder.wavemusic.data.align

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

/** Where the opt-in whisper model stands on this phone. */
sealed interface ModelState {
    /** The phone can't run it (the native library isn't built for its processor). */
    data object Unsupported : ModelState
    data object Missing : ModelState
    /** [fraction] is null until the server says how big the file is. */
    data class Downloading(val fraction: Float?, val bytes: Long) : ModelState
    data class Ready(val bytes: Long) : ModelState
    data class Failed(val message: String) : ModelState
}

/**
 * The speech model the lyrics auto-offset listens with: whisper base, English only, 5-bit
 * quantised (about 60 MB). Nothing is downloaded until the user turns the feature on.
 */
class WhisperModelStore(context: Context, private val client: OkHttpClient, private val scope: CoroutineScope) {

    private val dir = File(context.filesDir, "whisper")
    val file = File(dir, FILE_NAME)
    private val partial = File(dir, "$FILE_NAME.part")

    private val _state = MutableStateFlow(initial())
    val state: StateFlow<ModelState> = _state

    private var job: Job? = null

    private fun initial(): ModelState = when {
        !Whisper.available -> ModelState.Unsupported
        file.isFile && file.length() > MIN_BYTES -> ModelState.Ready(file.length())
        else -> ModelState.Missing
    }

    val isReady: Boolean get() = _state.value is ModelState.Ready

    fun download() {
        if (!Whisper.available || job?.isActive == true || isReady) return
        _state.value = ModelState.Downloading(null, 0)
        job = scope.launch {
            val result = runCatching {
                dir.mkdirs()
                val request = Request.Builder().url(URL).build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) error("The download server answered ${response.code}")
                    val body = response.body ?: error("The download came back empty")
                    val total = body.contentLength().takeIf { it > 0 }
                    var read = 0L
                    var lastShown = 0L
                    body.byteStream().use { input ->
                        partial.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                ensureActive()
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                read += n
                                if (read - lastShown > 256 * 1024) {
                                    lastShown = read
                                    _state.value = ModelState.Downloading(total?.let { read.toFloat() / it }, read)
                                }
                            }
                        }
                    }
                    if (total != null && read != total) error("The download stopped early")
                    if (read < MIN_BYTES || !looksLikeModel(partial)) error("The downloaded file isn't a whisper model")
                }
                file.delete()
                if (!partial.renameTo(file)) error("Couldn't save the model")
            }
            partial.delete()
            _state.value = result.fold(
                onSuccess = { ModelState.Ready(file.length()) },
                onFailure = { e ->
                    if (e is kotlinx.coroutines.CancellationException) ModelState.Missing
                    else ModelState.Failed(e.message ?: "The download failed")
                },
            )
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        partial.delete()
        _state.value = initial()
    }

    fun delete() {
        cancel()
        file.delete()
        _state.value = initial()
    }

    /** whisper.cpp model files start with the ggml magic, 0x67676d6c, little-endian. */
    private fun looksLikeModel(f: File): Boolean = runCatching {
        f.inputStream().use { s ->
            val b = ByteArray(4)
            if (s.read(b) != 4) return false
            val magic = (b[0].toInt() and 0xff) or ((b[1].toInt() and 0xff) shl 8) or
                ((b[2].toInt() and 0xff) shl 16) or ((b[3].toInt() and 0xff) shl 24)
            magic == 0x67676d6c
        }
    }.getOrDefault(false)

    companion object {
        private const val FILE_NAME = "ggml-base.en-q5_1.bin"
        private const val URL = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/$FILE_NAME"
        /** Anything smaller is a broken download, not the model. */
        private const val MIN_BYTES = 40L * 1024 * 1024
        /** Shown before the download starts. */
        const val APPROX_SIZE_LABEL = "60 MB"
    }
}
