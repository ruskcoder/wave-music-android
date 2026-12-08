package com.ruskcoder.wavemusic.data

import android.content.Context
import com.ruskcoder.wavemusic.data.innertube.AlbumItem
import com.ruskcoder.wavemusic.data.innertube.ArtistItem
import com.ruskcoder.wavemusic.data.innertube.PlaylistItem
import com.ruskcoder.wavemusic.data.innertube.YouTubeMusic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class LibraryState(
    /** Playlists stored on this phone. */
    val playlists: List<Playlist> = emptyList(),
    /** The signed-in YouTube Music account's playlists; empty when signed out. */
    val accountPlaylists: List<PlaylistItem> = emptyList(),
    val albums: List<AlbumItem> = emptyList(),
    val artists: List<ArtistItem> = emptyList(),
    val recentSearches: List<String> = emptyList(),
    val syncing: Boolean = false,
    val syncError: String? = null,
    val folders: List<PlaylistFolder> = emptyList(),
    /** The user's own order of each place's list: playlist IDs and "folder:<id>", top level only. */
    val order: Map<String, List<String>> = emptyMap(),
)

/**
 * A folder of playlists in the Library, from one place: [provider] is "youtube", "spotify" or
 * "local", and [items] the IDs of its playlists there, in order.
 */
data class PlaylistFolder(val id: String, val name: String, val provider: String, val items: List<String>)

/** Where a song can be added: a local playlist, or one in the YouTube Music or Spotify account. */
sealed interface PlaylistTarget {
    val name: String
    data class Local(val id: String, override val name: String) : PlaylistTarget
    data class Account(val id: String, override val name: String) : PlaylistTarget
    /** Songs go there as Spotify tracks, which the add-to-playlist menu finds first. */
    data class Spotify(val uri: String, override val name: String) : PlaylistTarget
}

/**
 * The user's library. Signed out, everything lives in a JSON file on the phone. Signed in to
 * YouTube Music, new playlists are created in the account (so they sync wherever YouTube Music
 * does), the account's playlists are listed, and saving an album or following an artist is mirrored
 * to the account as well as kept locally.
 */
class LibraryStore(
    context: Context,
    private val ytm: YouTubeMusic,
    private val account: AccountStore,
    private val scope: CoroutineScope,
) {
    private val file = File(context.filesDir, "library.json")
    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            val loaded = read()
            // Earlier versions started everyone off with sample playlists; they're cleared out.
            val cleaned = loaded?.copy(playlists = loaded.playlists.filterNot { it.id in OLD_SAMPLE_IDS })
            _state.value = cleaned ?: LibraryState()
            if (loaded != null && cleaned!!.playlists.size != loaded.playlists.size) write(cleaned)
            if (account.signedIn) refreshAccount()
        }
    }

    // ---- Playlists ---------------------------------------------------------------------------

    fun localPlaylist(id: String): Playlist? = _state.value.playlists.firstOrNull { it.id == id }

    /** Creates the playlist in the account when signed in, otherwise on the phone. */
    suspend fun createPlaylist(name: String, songs: List<Song> = emptyList(), toAccount: Boolean = account.signedIn): PlaylistTarget {
        if (toAccount && account.signedIn) {
            val id = runCatching { ytm.createPlaylist(name, songs.map { it.videoId }) }.getOrNull()
            if (id != null) {
                // YouTube Music's library list lags behind a new playlist, so show it right away
                // and keep it through refreshes until the list catches up.
                val item = com.ruskcoder.wavemusic.data.innertube.PlaylistItem(
                    id,
                    name,
                    "${songs.size} ${if (songs.size == 1) "song" else "songs"}",
                    songs.firstOrNull()?.thumbnailUrl,
                )
                pendingCreated[id] = item
                _state.update { s -> s.copy(accountPlaylists = listOf(item) + s.accountPlaylists.filterNot { it.id == id }) }
                refreshAccount()
                return PlaylistTarget.Account(id, name)
            }
        }
        val playlist = Playlist("local-" + UUID.randomUUID().toString().take(8), name, songs)
        mutate { it.copy(playlists = listOf(playlist) + it.playlists) }
        return PlaylistTarget.Local(playlist.id, name)
    }

    suspend fun addTo(target: PlaylistTarget, songs: List<Song>) {
        when (target) {
            is PlaylistTarget.Local -> mutate { s ->
                s.copy(
                    playlists = s.playlists.map { p ->
                        if (p.id != target.id) {
                            p
                        } else {
                            val existing = p.songs.map { it.videoId }.toSet()
                            p.copy(songs = p.songs + songs.filter { it.videoId !in existing })
                        }
                    },
                )
            }
            // Only after YouTube accepts it: a failed add throws first and leaves the cache as it was.
            is PlaylistTarget.Account -> {
                val added = ytm.addToPlaylist(target.id, songs.map { it.videoId })
                PlaylistPageCache.added(target.id, songs, added)
            }
            is PlaylistTarget.Spotify -> error("Added through SpotifyStore")
        }
    }

    fun removeFromLocal(playlistId: String, index: Int) = mutate { s ->
        s.copy(playlists = s.playlists.map { p -> if (p.id == playlistId) p.copy(songs = p.songs.filterIndexed { i, _ -> i != index }) else p })
    }

    /** Removes the songs at [indices] (positions in the playlist's own order). */
    fun removeManyFromLocal(playlistId: String, indices: Set<Int>) = mutate { s ->
        s.copy(playlists = s.playlists.map { p -> if (p.id == playlistId) p.copy(songs = p.songs.filterIndexed { i, _ -> i !in indices }) else p })
    }

    fun renameLocal(playlistId: String, name: String) = mutate { s ->
        s.copy(playlists = s.playlists.map { if (it.id == playlistId) it.copy(name = name) else it })
    }

    fun deleteLocal(playlistId: String) = mutate { s -> s.copy(playlists = s.playlists.filterNot { it.id == playlistId }) }

    suspend fun renameAccountPlaylist(id: String, name: String) {
        ytm.renamePlaylist(id, name)
        refreshAccount()
    }

    suspend fun deleteAccountPlaylist(id: String) {
        ytm.deletePlaylist(id)
        _state.update { s -> s.copy(accountPlaylists = s.accountPlaylists.filterNot { it.id == id }) }
    }

    /** Copies a phone playlist into the YouTube Music account, then removes the local copy. */
    suspend fun moveToAccount(playlistId: String): Boolean {
        val p = localPlaylist(playlistId) ?: return false
        val id = ytm.createPlaylist(p.name, p.songs.map { it.videoId }) ?: return false
        deleteLocal(playlistId)
        refreshAccount()
        return id.isNotEmpty()
    }

    // ---- Folders -------------------------------------------------------------------------------

    fun createFolder(name: String, provider: String) = mutate { s ->
        s.copy(folders = s.folders + PlaylistFolder("folder-" + UUID.randomUUID().toString().take(8), name, provider, emptyList()))
    }

    fun renameFolder(id: String, name: String) = mutate { s -> s.copy(folders = s.folders.map { if (it.id == id) it.copy(name = name) else it }) }

    /** The playlists go back to the top level. */
    fun deleteFolder(id: String) = mutate { s -> s.copy(folders = s.folders.filterNot { it.id == id }) }

    /** Puts [items] in the folder, taking them out of any other: a playlist is in one folder at most. */
    fun setFolderItems(id: String, items: List<String>) = mutate { s ->
        s.copy(folders = s.folders.map { f -> if (f.id == id) f.copy(items = items.distinct()) else f.copy(items = f.items - items.toSet()) })
    }

    /** Sets the order of [provider]'s top level, and the order inside its folders. */
    fun arrange(provider: String, top: List<String>, inside: Map<String, List<String>>) = mutate { s ->
        val moved = inside.values.flatten().toSet()
        s.copy(
            order = s.order + (provider to top),
            folders = s.folders.map { f ->
                inside[f.id]?.let { f.copy(items = it) } ?: if (f.provider == provider) f.copy(items = f.items - moved) else f
            },
        )
    }

    /** A playlist saved from someone else: taken out of the account's library. */
    suspend fun removeSavedPlaylist(id: String) {
        ytm.setSaved(id, false)
        _state.update { s -> s.copy(accountPlaylists = s.accountPlaylists.filterNot { it.id == id }) }
    }

    /** Whether the account's playlist [item] is the user's own rather than one they saved. */
    fun isOwn(item: com.ruskcoder.wavemusic.data.innertube.PlaylistItem, accountName: String?): Boolean {
        if (pendingCreated.containsKey(item.id) || item.id == "LM" || item.id == "SE") return true
        // The grid says "Playlist • Author • 12 songs"; your own name the author, or no author at all.
        val authors = item.subtitle.split(" • ").map { it.trim() }.filter { p -> p.isNotEmpty() && p != "Playlist" && p != "Private" && p != "Unlisted" && p != "Public" && p.none(Char::isDigit) }
        return authors.isEmpty() || (accountName != null && authors.any { it.equals(accountName, ignoreCase = true) })
    }

    // ---- Albums and artists ------------------------------------------------------------------

    fun isAlbumSaved(id: String) = _state.value.albums.any { it.id == id }

    fun isFollowing(id: String) = _state.value.artists.any { it.id == id }

    fun setAlbumSaved(album: AlbumItem, saved: Boolean) {
        mutate { s -> s.copy(albums = if (saved) listOf(album) + s.albums.filterNot { it.id == album.id } else s.albums.filterNot { it.id == album.id }) }
        val playlistId = album.playlistId
        if (account.signedIn && playlistId != null) scope.launch { runCatching { ytm.setSaved(playlistId, saved) } }
    }

    fun setFollowing(artist: ArtistItem, channelId: String?, follow: Boolean) {
        mutate { s -> s.copy(artists = if (follow) listOf(artist) + s.artists.filterNot { it.id == artist.id } else s.artists.filterNot { it.id == artist.id }) }
        if (account.signedIn && channelId != null) scope.launch { runCatching { ytm.setSubscribed(channelId, follow) } }
    }

    // ---- Recent searches ---------------------------------------------------------------------

    fun addRecentSearch(query: String) {
        val q = query.trim().takeIf { it.isNotEmpty() } ?: return
        mutate { s -> s.copy(recentSearches = (listOf(q) + s.recentSearches.filterNot { it.equals(q, ignoreCase = true) }).take(20)) }
    }

    fun removeRecentSearch(query: String) = mutate { s -> s.copy(recentSearches = s.recentSearches - query) }

    // ---- Account sync ------------------------------------------------------------------------

    /** Reloads the account's playlists. Called on launch, after sign-in, and after edits. */
    /** Playlists created from Wave that the account's library list hasn't returned yet. */
    private val pendingCreated = java.util.concurrent.ConcurrentHashMap<String, com.ruskcoder.wavemusic.data.innertube.PlaylistItem>()

    suspend fun refreshAccount() {
        if (!account.signedIn) {
            _state.update { it.copy(accountPlaylists = emptyList(), syncing = false, syncError = null) }
            return
        }
        _state.update { it.copy(syncing = true, syncError = null) }
        // The list saved on the phone shows at once (the spinner by "YouTube Music" says it's
        // still refreshing); the fresh one replaces it when it arrives.
        if (_state.value.accountPlaylists.isEmpty()) {
            ytm.saved { libraryPlaylists() }?.let { saved ->
                _state.update { if (it.accountPlaylists.isEmpty()) it.copy(accountPlaylists = pendingCreated.values.toList() + saved) else it }
            }
        }
        val result = runCatching { ytm.libraryPlaylists() }.map { list ->
            // Playlists made here that the server's list doesn't have yet stay at the top.
            list.forEach { pendingCreated.remove(it.id) }
            pendingCreated.values.toList() + list
        }
        _state.update {
            it.copy(
                // An empty answer while there were playlists is far more likely a bad response
                // than every playlist deleted at once: keep what's shown.
                accountPlaylists = result.getOrNull()?.takeIf { list -> list.isNotEmpty() || it.accountPlaylists.isEmpty() } ?: it.accountPlaylists,
                syncing = false,
                syncError = result.exceptionOrNull()?.let { e -> "Couldn't load your YouTube Music playlists (${e.message})" },
            )
        }
        if (result.isSuccess) {
            val snapshot = _state.value
            scope.launch(Dispatchers.IO) { write(snapshot) }
        }
    }

    fun clearAccount() = mutate { it.copy(accountPlaylists = emptyList(), syncError = null) }

    // ---- Storage -----------------------------------------------------------------------------

    private fun mutate(transform: (LibraryState) -> LibraryState) {
        _state.update(transform)
        val snapshot = _state.value
        scope.launch(Dispatchers.IO) { write(snapshot) }
    }

    @Synchronized
    private fun write(s: LibraryState) {
        val root = JSONObject()
            .put("playlists", JSONArray(s.playlists.map { p -> JSONObject().put("id", p.id).put("name", p.name).put("songs", JSONArray(p.songs.map(::songJson))) }))
            .put("albums", JSONArray(s.albums.map(::albumJson)))
            .put("artists", JSONArray(s.artists.map { JSONObject().put("id", it.id).put("title", it.title).put("subtitle", it.subtitle).put("thumbnail", it.thumbnail) }))
            .put("recent", JSONArray(s.recentSearches))
            .put("order", JSONObject(s.order.mapValues { JSONArray(it.value) }))
            .put("folders", JSONArray(s.folders.map { JSONObject().put("id", it.id).put("name", it.name).put("provider", it.provider).put("items", JSONArray(it.items)) }))
            // The account's playlists as last loaded, so the library shows them straight away on
            // the next launch while they refresh.
            .put("account", JSONArray(s.accountPlaylists.map { JSONObject().put("id", it.id).put("title", it.title).put("subtitle", it.subtitle).put("thumbnail", it.thumbnail) }))
        val tmp = File(file.parentFile, "library.json.tmp")
        tmp.writeText(root.toString())
        tmp.renameTo(file)
    }

    private suspend fun read(): LibraryState? = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext null
        runCatching {
            val root = JSONObject(file.readText())
            LibraryState(
                playlists = root.objects("playlists").map { p ->
                    Playlist(p.getString("id"), p.getString("name"), p.objects("songs").map(::songFrom))
                },
                albums = root.objects("albums").map(::albumFrom),
                artists = root.objects("artists").map {
                    ArtistItem(it.getString("id"), it.getString("title"), it.optString("subtitle"), it.optStringOrNull("thumbnail"))
                },
                order = root.optJSONObject("order")?.let { o ->
                    o.keys().asSequence().associateWith { k -> o.getJSONArray(k).let { a -> (0 until a.length()).map(a::getString) } }
                }.orEmpty(),
                folders = root.objects("folders").map { f ->
                    PlaylistFolder(f.getString("id"), f.getString("name"), f.getString("provider"), f.optJSONArray("items")?.let { a -> (0 until a.length()).map(a::getString) }.orEmpty())
                },
                recentSearches = root.optJSONArray("recent")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
                accountPlaylists = root.objects("account").map {
                    PlaylistItem(it.getString("id"), it.optString("title"), it.optString("subtitle"), it.optStringOrNull("thumbnail"))
                },
            )
        }.getOrNull()
    }

    companion object {
        /** Ids of the sample playlists older versions created on first launch. */
        private val OLD_SAMPLE_IDS = setOf("liked", "best", "drive", "gym", "focus", "pop", "throwbacks", "ballads", "party", "rainy", "road")

        fun songJson(s: Song): JSONObject = JSONObject()
            .put("id", s.videoId)
            .put("title", s.title)
            .put("artist", s.artist)
            .put("duration", s.durationSec)
            .put("thumb", s.thumbnailUrl)
            .put("video", s.isVideo)
            .put("explicit", s.explicit)
            .put("artists", JSONArray(s.artists.map { JSONObject().put("id", it.id).put("name", it.name) }))
            .put("album", s.album?.let { JSONObject().put("id", it.id).put("name", it.name) })

        fun songFrom(o: JSONObject): Song = Song(
            videoId = o.getString("id"),
            title = o.getString("title"),
            artist = o.optString("artist"),
            durationSec = o.optInt("duration"),
            thumbnailUrl = o.optStringOrNull("thumb"),
            artists = o.objects("artists").map { ArtistRef(it.optStringOrNull("id"), it.optString("name")) },
            album = o.optJSONObject("album")?.let { AlbumRef(it.getString("id"), it.optString("name")) },
            isVideo = o.optBoolean("video"),
            explicit = o.optBoolean("explicit"),
        )

        private fun albumJson(a: AlbumItem) = JSONObject()
            .put("id", a.id).put("title", a.title).put("year", a.year).put("type", a.type)
            .put("thumbnail", a.thumbnail).put("playlistId", a.playlistId).put("subtitle", a.subtitle)
            .put("artists", JSONArray(a.artists.map { JSONObject().put("id", it.id).put("name", it.name) }))

        private fun albumFrom(o: JSONObject) = AlbumItem(
            id = o.getString("id"),
            title = o.getString("title"),
            artists = o.objects("artists").map { ArtistRef(it.optStringOrNull("id"), it.optString("name")) },
            year = o.optStringOrNull("year"),
            type = o.optStringOrNull("type"),
            thumbnail = o.optStringOrNull("thumbnail"),
            playlistId = o.optStringOrNull("playlistId"),
            subtitle = o.optString("subtitle"),
        )

        private fun JSONObject.objects(key: String): List<JSONObject> {
            val a = optJSONArray(key) ?: return emptyList()
            return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
        }

        private fun JSONObject.optStringOrNull(key: String): String? =
            if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }
    }
}
