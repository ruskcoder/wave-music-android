package com.ruskcoder.wavemusic.data

import android.content.Context
import android.util.Log
import com.ruskcoder.wavemusic.data.innertube.YouTubeMusic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A liked song. [pending] means it was liked here and hasn't reached the account yet. */
data class LikedSong(val song: Song, val likedAtMs: Long, val pending: Boolean = false)

data class LikesState(
    /** Newest first. */
    val songs: List<LikedSong> = emptyList(),
    val syncing: Boolean = false,
    val syncError: String? = null,
) {
    val ids: Set<String> by lazy { songs.mapTo(HashSet()) { it.song.videoId } }
}

/**
 * Liked songs. Always kept on the phone (likes.json), so they work signed out and offline. Signed
 * in to YouTube Music, a like or unlike is sent to the account straight away, and [refresh] pulls
 * the account's "Liked songs" in, pushing anything liked or unliked here that didn't get through.
 */
class LikesStore(
    context: Context,
    private val ytm: YouTubeMusic,
    private val account: AccountStore,
    private val scope: CoroutineScope,
) {
    private val file = File(context.filesDir, "likes.json")
    private val _state = MutableStateFlow(LikesState())
    val state: StateFlow<LikesState> = _state.asStateFlow()

    /** Unlikes made here that the account hasn't taken yet. */
    private val pendingUnlikes = LinkedHashSet<String>()
    private val syncLock = Mutex()

    init {
        scope.launch(Dispatchers.IO) {
            read()
            if (account.signedIn) refresh()
        }
    }

    fun isLiked(videoId: String) = videoId in _state.value.ids

    /** Flips the like on [song]; returns whether it's liked now. */
    fun toggle(song: Song): Boolean {
        val liked = !isLiked(song.videoId)
        setLiked(song, liked)
        return liked
    }

    fun setLiked(song: Song, liked: Boolean) {
        val signedIn = account.signedIn
        _state.update { s ->
            val rest = s.songs.filterNot { it.song.videoId == song.videoId }
            s.copy(songs = if (liked) listOf(LikedSong(song, System.currentTimeMillis(), pending = signedIn)) + rest else rest)
        }
        synchronized(pendingUnlikes) {
            if (liked) pendingUnlikes.remove(song.videoId) else if (signedIn) pendingUnlikes.add(song.videoId)
        }
        save()
        if (!signedIn) return
        scope.launch(Dispatchers.IO) {
            runCatching { ytm.setLiked(song.videoId, liked) }
                .onSuccess {
                    if (liked) {
                        _state.update { s -> s.copy(songs = s.songs.map { if (it.song.videoId == song.videoId) it.copy(pending = false) else it }) }
                    } else {
                        synchronized(pendingUnlikes) { pendingUnlikes.remove(song.videoId) }
                    }
                    save()
                }
                .onFailure { Log.w(TAG, "Couldn't ${if (liked) "like" else "unlike"} ${song.videoId}; will retry", it) }
        }
    }

    /**
     * Sends likes and unlikes that didn't get through, then replaces the list with the account's
     * (keeping anything still waiting to be sent). Does nothing signed out.
     */
    suspend fun refresh() = syncLock.withLock {
        if (!account.signedIn) return@withLock
        _state.update { it.copy(syncing = true, syncError = null) }
        val unlikes = synchronized(pendingUnlikes) { pendingUnlikes.toList() }
        unlikes.forEach { id ->
            if (runCatching { ytm.setLiked(id, false) }.isSuccess) synchronized(pendingUnlikes) { pendingUnlikes.remove(id) }
        }
        val waiting = _state.value.songs.filter { it.pending }
        val sent = waiting.filter { runCatching { ytm.setLiked(it.song.videoId, true) }.isSuccess }.map { it.song.videoId }.toSet()
        val result = runCatching { ytm.likedSongs() }
        result.onSuccess { remote ->
            val known = _state.value.songs.associateBy { it.song.videoId }
            val now = System.currentTimeMillis()
            // The account lists newest first; songs it hasn't dated keep their local time, the
            // rest get a time that keeps that order.
            val fromAccount = remote.mapIndexed { i, song ->
                LikedSong(song, known[song.videoId]?.likedAtMs ?: (now - i * 1000L), pending = false)
            }
            val remoteIds = remote.mapTo(HashSet()) { it.videoId }
            val stillWaiting = _state.value.songs.filter { it.pending && it.song.videoId !in remoteIds && it.song.videoId !in sent }
            val ignored = synchronized(pendingUnlikes) { pendingUnlikes.toSet() }
            _state.update {
                it.copy(
                    songs = (stillWaiting + fromAccount.filter { l -> l.song.videoId !in ignored }).sortedByDescending { l -> l.likedAtMs },
                    syncing = false,
                )
            }
        }.onFailure { e ->
            _state.update { it.copy(syncing = false, syncError = "Couldn't load your YouTube Music likes (${e.message})") }
        }
        save()
    }

    /** Reloads likes.json (after a restore). */
    fun reload() = scope.launch(Dispatchers.IO) { read() }

    // ---- Storage -----------------------------------------------------------------------------

    private fun save() {
        val snapshot = _state.value.songs
        val unlikes = synchronized(pendingUnlikes) { pendingUnlikes.toList() }
        scope.launch(Dispatchers.IO) { write(snapshot, unlikes) }
    }

    @Synchronized
    private fun write(songs: List<LikedSong>, unlikes: List<String>) {
        val root = JSONObject()
            .put("songs", JSONArray(songs.map { LibraryStore.songJson(it.song).put("likedAt", it.likedAtMs).put("pending", it.pending) }))
            .put("unlikes", JSONArray(unlikes))
        val tmp = File(file.parentFile, "likes.json.tmp")
        tmp.writeText(root.toString())
        tmp.renameTo(file)
    }

    private fun read() {
        if (!file.exists()) return
        runCatching {
            val root = JSONObject(file.readText())
            val a = root.optJSONArray("songs") ?: JSONArray()
            val songs = (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                runCatching { LikedSong(LibraryStore.songFrom(o), o.optLong("likedAt"), o.optBoolean("pending")) }.getOrNull()
            }
            val u = root.optJSONArray("unlikes") ?: JSONArray()
            synchronized(pendingUnlikes) {
                pendingUnlikes.clear()
                (0 until u.length()).forEach { pendingUnlikes.add(u.getString(it)) }
            }
            _state.update { it.copy(songs = songs) }
        }.onFailure { Log.w(TAG, "Couldn't read likes", it) }
    }

    private companion object {
        const val TAG = "WaveLikes"
    }
}
