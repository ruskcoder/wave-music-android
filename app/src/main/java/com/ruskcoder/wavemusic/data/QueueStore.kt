package com.ruskcoder.wavemusic.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** The play queue as saved between launches. */
data class SavedQueue(
    val songs: List<Song>,
    val index: Int,
    val name: String?,
    /** The queue in its original order while shuffled. */
    val unshuffled: List<Song>?,
    val shuffled: Boolean,
    /** LoopMode name. */
    val loop: String?,
    val radioContinuation: String?,
    /** Where the current song was, if the saved position belongs to it. */
    val positionMs: Long,
    val durationMs: Long,
    /** The current song's stream codec and bitrate when last played, for the player's badge. */
    val codec: String? = null,
    val kbps: Int = 0,
)

/**
 * Keeps the play queue across app restarts, in SharedPreferences. The queue (with enough song
 * metadata to show it without the network) is one JSON blob written when the queue changes; the
 * playback position is kept apart so the frequent position saves stay small.
 */
class QueueStore(context: Context) {
    private val prefs = context.getSharedPreferences("queue", Context.MODE_PRIVATE)

    /**
     * The position lives in its own file: SharedPreferences rewrites a whole file on every save,
     * and saving every few seconds into the file holding a long queue's JSON meant rewriting
     * hundreds of KB each time (which Android also waits on, on the main thread, at times).
     */
    private val positionPrefs = context.getSharedPreferences("queue_position", Context.MODE_PRIVATE).also { pos ->
        // Carry over a position saved before the split.
        if (!pos.contains(KEY_POS_ID) && prefs.contains(KEY_POS_ID)) {
            pos.edit()
                .putString(KEY_POS_ID, prefs.getString(KEY_POS_ID, null))
                .putLong(KEY_POS, prefs.getLong(KEY_POS, 0))
                .putLong(KEY_DUR, prefs.getLong(KEY_DUR, 0))
                .apply()
            prefs.edit().remove(KEY_POS_ID).remove(KEY_POS).remove(KEY_DUR).apply()
        }
    }

    fun saveQueue(
        songs: List<Song>,
        index: Int,
        name: String?,
        unshuffled: List<Song>?,
        shuffled: Boolean,
        loop: String,
        radioContinuation: String?,
    ) {
        if (songs.isEmpty() || index !in songs.indices) return clear()
        val root = JSONObject()
            .put("songs", songsJson(songs))
            .put("index", index)
            .put("name", name)
            .put("unshuffled", unshuffled?.let(::songsJson))
            .put("shuffled", shuffled)
            .put("loop", loop)
            .put("radio", radioContinuation)
        prefs.edit().putString(KEY_QUEUE, root.toString()).apply()
    }

    fun savePosition(videoId: String, positionMs: Long, durationMs: Long, codec: String? = null, kbps: Int = 0) {
        positionPrefs.edit()
            .putString(KEY_POS_ID, videoId)
            .putLong(KEY_POS, positionMs.coerceAtLeast(0))
            .putLong(KEY_DUR, durationMs.coerceAtLeast(0))
            .putString(KEY_CODEC, codec)
            .putInt(KEY_KBPS, kbps)
            .apply()
    }

    fun load(): SavedQueue? = runCatching {
        val root = JSONObject(prefs.getString(KEY_QUEUE, null) ?: return null)
        val songs = songsFrom(root.getJSONArray("songs"))
        val index = root.optInt("index", -1)
        if (index !in songs.indices) return null
        val samePos = positionPrefs.getString(KEY_POS_ID, null) == songs[index].videoId
        SavedQueue(
            songs = songs,
            index = index,
            name = root.optString("name").takeIf { root.has("name") && !root.isNull("name") },
            unshuffled = root.optJSONArray("unshuffled")?.let(::songsFrom),
            shuffled = root.optBoolean("shuffled"),
            loop = root.optString("loop").ifBlank { null },
            radioContinuation = root.optString("radio").takeIf { root.has("radio") && !root.isNull("radio") && it.isNotBlank() },
            positionMs = if (samePos) positionPrefs.getLong(KEY_POS, 0) else 0,
            durationMs = if (samePos) positionPrefs.getLong(KEY_DUR, 0) else 0,
            codec = if (samePos) positionPrefs.getString(KEY_CODEC, null) else null,
            kbps = if (samePos) positionPrefs.getInt(KEY_KBPS, 0) else 0,
        )
    }.getOrNull()

    fun clear() {
        prefs.edit().clear().apply()
        positionPrefs.edit().clear().apply()
    }

    private fun songsJson(songs: List<Song>) = JSONArray(songs.map(LibraryStore::songJson))

    private fun songsFrom(a: JSONArray): List<Song> =
        (0 until a.length()).mapNotNull { runCatching { LibraryStore.songFrom(a.getJSONObject(it)) }.getOrNull() }

    private companion object {
        const val KEY_QUEUE = "queue"
        const val KEY_POS_ID = "pos_id"
        const val KEY_POS = "pos"
        const val KEY_DUR = "dur"
        const val KEY_CODEC = "codec"
        const val KEY_KBPS = "kbps"
    }
}
