package com.ruskcoder.wavemusic.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.io.File

/** One play of a song, at [playedAtMs]. */
data class HistoryEntry(val song: Song, val playedAtMs: Long)

/**
 * Songs played in Wave, newest first, kept on the phone (history.json). Playing the same song
 * again moves it to the top rather than listing it twice. Separate from the YouTube Music account
 * history, which the History page shows alongside when signed in.
 */
class HistoryStore(context: Context, private val scope: CoroutineScope) {
    private val file = File(context.filesDir, "history.json")
    private val _entries = MutableStateFlow<List<HistoryEntry>>(emptyList())
    val entries: StateFlow<List<HistoryEntry>> = _entries.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) { read() }
    }

    fun record(song: Song) {
        _entries.update { list ->
            (listOf(HistoryEntry(song, System.currentTimeMillis())) + list.filterNot { it.song.videoId == song.videoId }).take(MAX)
        }
        save()
    }

    fun remove(videoId: String) {
        _entries.update { list -> list.filterNot { it.song.videoId == videoId } }
        save()
    }

    fun clear() {
        _entries.value = emptyList()
        save()
    }

    fun reload() = scope.launch(Dispatchers.IO) { read() }

    private fun save() {
        val snapshot = _entries.value
        scope.launch(Dispatchers.IO) { write(snapshot) }
    }

    @Synchronized
    private fun write(list: List<HistoryEntry>) {
        val a = JSONArray(list.map { LibraryStore.songJson(it.song).put("playedAt", it.playedAtMs) })
        val tmp = File(file.parentFile, "history.json.tmp")
        tmp.writeText(a.toString())
        tmp.renameTo(file)
    }

    private fun read() {
        if (!file.exists()) return
        runCatching {
            val a = JSONArray(file.readText())
            _entries.value = (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                runCatching { HistoryEntry(LibraryStore.songFrom(o), o.optLong("playedAt")) }.getOrNull()
            }
        }
    }

    private companion object {
        const val MAX = 500
    }
}
