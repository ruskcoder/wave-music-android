package com.ruskcoder.wavemusic.data.align

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import com.ruskcoder.wavemusic.WaveApp
import com.ruskcoder.wavemusic.player.PlayerFactory
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import java.io.File
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext

/** Whisper wants 16 kHz mono. */
internal const val WHISPER_RATE = 16_000

/**
 * A song's audio as a file on the phone: its download if it has one, otherwise the stream read
 * through the player's disk cache (so a song that has played comes from there, and one that
 * hasn't is cached for when it does).
 */
internal object SongAudio {

    @OptIn(UnstableApi::class)
    suspend fun fileFor(app: WaveApp, videoId: String, onProgress: (Float?) -> Unit): File {
        app.downloads.fileFor(videoId)?.let { return it }
        val dir = File(app.cacheDir, "align").apply { mkdirs() }
        val out = File(dir, videoId)
        if (out.isFile && out.length() > 0) return out
        // Only the latest song's audio is kept here.
        dir.listFiles()?.forEach { it.delete() }
        val s = app.settings.state.value
        val stream = app.resolver.resolve(videoId, s.lowData, s.cacheUrls)
        val part = File(dir, "$videoId.part")
        runInterruptible {
            val source = CacheDataSource.Factory()
                .setCache(app.audioCache)
                .setUpstreamDataSourceFactory(PlayerFactory.network(app))
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .createDataSource()
            // The same key the player uses, so the bytes it already has are reused.
            val spec = DataSpec.Builder().setUri(stream.url).setKey("$videoId:${stream.itag}").build()
            try {
                val total = source.open(spec)
                var read = 0L
                part.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (Thread.interrupted()) throw InterruptedException()
                        val n = source.read(buf, 0, buf.size)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        read += n
                        onProgress(if (total > 0) read.toFloat() / total else null)
                    }
                }
            } finally {
                source.close()
            }
        }
        if (!part.renameTo(out)) error("Couldn't read the song's audio")
        return out
    }

    /**
     * Decodes [file] from [startMs] to [endMs] into 16 kHz mono samples. The result may start a
     * little before [startMs] (decoding begins at a frame boundary): its first sample's time in
     * the song is returned with it.
     */
    suspend fun decode(file: File, startMs: Long, endMs: Long): Pair<FloatArray, Long> {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("The song has no audio track")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            extractor.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = c
            c.configure(format, null, null, 0)
            c.start()

            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var floatPcm = false
            val mono = FloatSampleBuffer()
            var firstUs = -1L
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            val endUs = endMs * 1000
            while (!outputDone) {
                coroutineContext.ensureActive()
                if (!inputDone) {
                    val i = c.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val buf = c.getInputBuffer(i)!!
                        val n = extractor.readSampleData(buf, 0)
                        if (n < 0 || extractor.sampleTime > endUs) {
                            c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            c.queueInputBuffer(i, 0, n, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val o = c.dequeueOutputBuffer(info, 10_000)
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = c.outputFormat
                        rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        floatPcm = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            f.getInteger(MediaFormat.KEY_PCM_ENCODING) == android.media.AudioFormat.ENCODING_PCM_FLOAT
                    }
                    o >= 0 -> {
                        if (info.size > 0) {
                            if (firstUs < 0) firstUs = info.presentationTimeUs
                            val buf = c.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            if (floatPcm) {
                                val fb = buf.asFloatBuffer()
                                while (fb.remaining() >= channels) {
                                    var sum = 0f
                                    repeat(channels) { sum += fb.get() }
                                    mono.add(sum / channels)
                                }
                            } else {
                                val sb = buf.asShortBuffer()
                                while (sb.remaining() >= channels) {
                                    var sum = 0f
                                    repeat(channels) { sum += sb.get() / 32768f }
                                    mono.add(sum / channels)
                                }
                            }
                        }
                        c.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
            val startOfSamplesMs = if (firstUs >= 0) firstUs / 1000 else startMs
            return resample(mono.toArray(), rate, WHISPER_RATE) to startOfSamplesMs
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
    }

    /**
     * Linear resampling after a simple box low-pass: rough, but whisper only needs the voice
     * band, well under the 8 kHz the new rate keeps.
     */
    private fun resample(input: FloatArray, from: Int, to: Int): FloatArray {
        if (from == to || input.isEmpty()) return input
        val ratio = from.toDouble() / to
        val window = ratio.toInt().coerceAtLeast(1)
        val smoothed = if (window > 1) {
            val out = FloatArray(input.size)
            var acc = 0f
            for (i in input.indices) {
                acc += input[i]
                if (i >= window) acc -= input[i - window]
                out[i] = acc / minOf(i + 1, window)
            }
            out
        } else input
        val n = (input.size / ratio).toInt()
        return FloatArray(n) { i ->
            val pos = i * ratio
            val a = pos.toInt().coerceAtMost(smoothed.lastIndex)
            val b = (a + 1).coerceAtMost(smoothed.lastIndex)
            val t = (pos - a).toFloat()
            smoothed[a] * (1 - t) + smoothed[b] * t
        }
    }

    private class FloatSampleBuffer {
        private var data = FloatArray(1 shl 20)
        private var size = 0
        fun add(v: Float) {
            if (size == data.size) data = data.copyOf(data.size * 2)
            data[size++] = v
        }
        fun toArray(): FloatArray = data.copyOf(size)
    }
}
