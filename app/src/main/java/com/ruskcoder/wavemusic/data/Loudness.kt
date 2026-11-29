package com.ruskcoder.wavemusic.data

import android.content.Context
import com.ruskcoder.wavemusic.data.innertube.YouTubeMusic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Each song's loudness from YouTube's player response (dB above or below its reference level),
 * kept between launches so downloaded and replayed songs are normalized offline too.
 */
class LoudnessStore(context: Context, private val ytm: YouTubeMusic) {
    private val prefs = context.getSharedPreferences("loudness", Context.MODE_PRIVATE)
    private val memory = ConcurrentHashMap<String, Float>()

    /** The saved value, without the network. */
    fun cached(videoId: String): Double? =
        (memory[videoId] ?: prefs.getFloat(videoId, Float.NaN).takeIf { !it.isNaN() }?.also { memory[videoId] = it })?.toDouble()

    suspend fun get(videoId: String): Double? {
        cached(videoId)?.let { return it }
        val db = withContext(Dispatchers.IO) { runCatching { ytm.loudnessDb(videoId) }.getOrNull() } ?: return null
        memory[videoId] = db.toFloat()
        prefs.edit().putFloat(videoId, db.toFloat()).apply()
        return db
    }

    companion object {
        /** Linear volume for a song [db] louder than the reference: loud songs are turned down. */
        fun attenuation(db: Double?): Float =
            if (db == null || db <= 0) 1f else Math.pow(10.0, -db / 20.0).toFloat().coerceIn(0.2f, 1f)

        /** Gain in millibels to lift a song [db] quieter than the reference, capped at +6 dB. */
        fun boostMb(db: Double?): Int = if (db == null || db >= 0) 0 else (-db * 100).toInt().coerceAtMost(600)
    }
}
