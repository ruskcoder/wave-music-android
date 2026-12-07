package com.ruskcoder.wavemusic.data.spotify

import android.util.Log
import com.ruskcoder.wavemusic.WaveApp
import com.ruskcoder.wavemusic.data.Song
import com.ruskcoder.wavemusic.data.innertube.SongItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.ConnectException
import java.net.UnknownHostException

data class SpotifyState(
    val playlists: List<SpotifyPlaylist> = emptyList(),
    val syncing: Boolean = false,
    val error: String? = null,
)

/** A YouTube song to write to Spotify: the track it surely is, or else the ones it might be. */
data class SpotifyMatch(val song: Song, val track: String?, val candidates: List<SpotifyTrack>)

/** The Spotify side of the library: playlists, song matching, and edits sent to the account. */
class SpotifyStore(private val wave: WaveApp) {
    val account = SpotifyAccount(wave)
    private val session = SpotifySession(wave, account)
    val api = SpotifyApi(wave.okHttp, session, account, wave.noBackupFilesDir)
    private val db = SpotifyDb(wave)
    private val _state = MutableStateFlow(SpotifyState())
    val state: StateFlow<SpotifyState> = _state.asStateFlow()
    private val flushing = Mutex()
    private val likeLock = Mutex()
    private var feed: Job? = null

    private val _matched = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Track ID to YouTube ID, for tracks matched since the app opened (marks the one playing). */
    val matched: StateFlow<Map<String, String>> = _matched.asStateFlow()

    val signedIn get() = account.state.value.signedIn

    init {
        // What was loaded last time shows until the fresh list arrives, and while offline.
        if (account.username != null) wave.appScope.launch { api.savedPlaylists()?.let { saved -> _state.update { if (it.playlists.isEmpty()) it.copy(playlists = saved) else it } } }
        // Called at once when there's a connection, and whenever one comes back.
        runCatching {
            wave.getSystemService(android.net.ConnectivityManager::class.java).registerDefaultNetworkCallback(
                object : android.net.ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: android.net.Network) {
                        wave.appScope.launch { if (_state.value.playlists.isEmpty() || account.username?.let(db::edits)?.isNotEmpty() == true) refresh() }
                    }
                },
            )
        }
    }

    suspend fun signIn(cookie: String): SpotifyProfile {
        session.clear()
        account.signIn(cookie)
        return api.profile().also {
            account.setProfile(it)
            wave.appScope.launch { refresh() }
        }
    }

    fun signOut() {
        feed?.cancel()
        session.clear()
        account.signOut()
        api.clearCache()
        _state.value = SpotifyState()
        wave.appScope.launch { db.clearEdits() }
        clearCookies()
    }

    /** Only Spotify's cookies: the same jar holds the Google sign-in. */
    fun clearCookies() {
        val jar = android.webkit.CookieManager.getInstance()
        listOf("https://open.spotify.com", "https://accounts.spotify.com").forEach { site ->
            jar.getCookie(site).orEmpty().split(";").map { it.substringBefore('=').trim() }.filter { it.isNotEmpty() }.forEach { name ->
                jar.setCookie(site, "$name=; Max-Age=0; Path=/")
                jar.setCookie(site, "$name=; Max-Age=0; Domain=.spotify.com; Path=/")
            }
        }
        jar.flush()
    }

    suspend fun refresh() {
        if (!signedIn) return
        _state.update { it.copy(syncing = true, error = null) }
        try {
            // Asked every time: it's how a dead session is noticed.
            val user = api.profile().also(account::setProfile).username
            val known = _state.value.playlists.associateBy { it.uri }
            // Counts and names already found carry over until the new ones arrive.
            val list = api.playlists().map { p -> known[p.uri]?.let { k -> p.copy(count = k.count, people = k.people) } ?: p }
            if (account.username == user) _state.update { it.copy(playlists = list) }
            wave.appScope.launch { fillIn(user) }
            flush()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(error = e.message ?: "Couldn't load Spotify") }
        } finally {
            _state.update { it.copy(syncing = false) }
        }
    }

    /**
     * Song counts for every playlist, and who made the ones that aren't yours (a Blend lists its
     * members only on its own page, so those are asked one by one, a few at a time).
     */
    private suspend fun fillIn(user: String) {
        runCatching { api.counts() }.getOrNull()?.let { counts ->
            _state.update { s -> s.copy(playlists = s.playlists.map { p -> counts[p.uri]?.let { p.copy(count = it) } ?: p }) }
        }
        val gate = kotlinx.coroutines.sync.Semaphore(4)
        kotlinx.coroutines.coroutineScope {
            _state.value.playlists.filter { !it.owned || it.isBlend }.forEach { p ->
                launch {
                    gate.acquire()
                    try {
                        val people = runCatching { api.people(p.uri) }.getOrNull() ?: return@launch
                        _state.update { s -> s.copy(playlists = s.playlists.map { if (it.uri == p.uri) it.copy(people = people) else it }) }
                    } finally {
                        gate.release()
                    }
                }
            }
        }
        if (account.username == user) api.keepPlaylists(_state.value.playlists)
    }

    // ---- Matching ------------------------------------------------------------------------------

    private fun of(t: SpotifyTrack) = MatchSong(t.title, t.artists, t.album, t.durationMs, t.explicit)

    private fun of(s: Song) =
        MatchSong(s.title, s.artists.map { it.name }.ifEmpty { listOf(s.artist) }, s.album?.name, s.durationSec * 1000L, s.explicit, s.isVideo)

    /** YouTube songs that might be [track], best first. */
    suspend fun youtubeChoices(track: SpotifyTrack): List<Pair<Song, MatchScore>> = withContext(Dispatchers.Default) {
        val page = wave.ytm.search("${track.title} ${track.artists.joinToString(" ")}")
        val songs = buildList {
            (page.top?.item as? SongItem)?.let { add(it.song) }
            page.top?.songs?.forEach { add(it.song) }
            page.items.forEach { item -> (item as? SongItem)?.let { add(it.song) } }
        }.distinctBy { it.videoId }
        songs.map { it to SongMatcher.score(of(track), of(it)) }.sortedWith(compareBy({ it.second.level }, { -it.second.score }))
    }

    /** The YouTube song to play for [track], under Spotify's title and cover; null when none is close. */
    /** Spotify's details of queued tracks, by ID, for finding them on YouTube when they come up. */
    private val stubs = java.util.concurrent.ConcurrentHashMap<String, SpotifyTrack>()

    /** The YouTube song for a queued Spotify stand-in (see [SPOTIFY_STUB]). */
    suspend fun youtubeForStub(stub: Song): Song? {
        val id = stub.videoId.removePrefix(SPOTIFY_STUB)
        val track = stubs[id] ?: SpotifyTrack(
            id, stub.title, stub.artists.map { it.name }.ifEmpty { listOf(stub.artist) }, stub.album?.name,
            stub.durationSec * 1000L, stub.thumbnailUrl, stub.explicit,
        )
        return youtubeFor(track)
    }

    suspend fun youtubeFor(track: SpotifyTrack): Song? {
        val known = withContext(Dispatchers.IO) { db.match(track.id) }
        val song = known?.song ?: run {
            val (best, score) = youtubeChoices(track).firstOrNull { it.second.level != MatchLevel.No } ?: return null
            withContext(Dispatchers.IO) { db.save(track.id, best, score.level == MatchLevel.Sure) }
            best
        }
        _matched.update { it + (track.id to song.videoId) }
        return song.copy(title = track.title, artist = track.artists.joinToString(", "), thumbnailUrl = track.art ?: song.thumbnailUrl, setVideoId = null)
    }

    /** The tracks of [tracks] with a YouTube song, a few looked up at a time. */
    suspend fun youtubeForAll(tracks: List<SpotifyTrack>): List<Pair<Song, SpotifyTrack>> = coroutineScope {
        tracks.chunked(4).flatMap { part ->
            part.map { t -> async { youtubeFor(t)?.let { it to t } } }.awaitAll().filterNotNull()
        }.distinctBy { it.first.videoId }
    }

    /** Every track of a playlist, album or Liked Songs. */
    suspend fun allTracks(uri: String): List<SpotifyTrack> {
        val out = ArrayList<SpotifyTrack>()
        var next: Int? = 0
        while (next != null && out.size < 10_000) {
            val page = api.page(uri, next)
            out += page.tracks
            next = page.nextOffset
        }
        return out
    }

    /** The user picked [song] for the track [trackId]. */
    suspend fun choose(trackId: String, song: Song) {
        withContext(Dispatchers.IO) { db.save(trackId, song, true) }
        _matched.update { it + (trackId to song.videoId) }
    }

    /** The Spotify track [song] is, when that's certain; otherwise what it could be. */
    suspend fun spotifyFor(song: Song): SpotifyMatch {
        withContext(Dispatchers.IO) { db.trackFor(song.videoId) }?.let { return SpotifyMatch(song, it, emptyList()) }
        val artist = song.artists.firstOrNull()?.name ?: song.artist
        val scored = api.searchTracks("${song.title} $artist".trim()).map { it to SongMatcher.score(of(song), of(it)) }
            .sortedWith(compareBy({ it.second.level }, { -it.second.score }))
        val sure = scored.firstOrNull()?.takeIf { it.second.level == MatchLevel.Sure }?.first
        // A song picked by hand for that track stays.
        if (sure != null) withContext(Dispatchers.IO) { if (db.match(sure.id)?.sure != true) db.save(sure.id, song, true) }
        return SpotifyMatch(song, sure?.id, if (sure != null) emptyList() else scored.map { it.first })
    }

    // ---- Playing -------------------------------------------------------------------------------

    /**
     * Plays [tracks] from [index]: the first is matched and started, the rest are matched a few
     * ahead of the player and added as it gets to them, then the pages of [uri] from
     * [nextOffset]. Stops when another queue is played.
     */
    /**
     * Plays Spotify tracks. They're all queued at once as stand-ins, so the player opens straight
     * away with Spotify's title and art, and each is found on YouTube as it comes up. With [uri],
     * the rest of the playlist is added as the queue nears its end.
     */
    fun play(tracks: List<SpotifyTrack>, index: Int, name: String, uri: String?, nextOffset: Int?, onError: (String) -> Unit) {
        feed?.cancel()
        tracks.forEach { stubs[it.id] = it }
        val player = wave.player
        player.playQueue(tracks.map { it.asRow() }, index, name)
        var next = nextOffset.takeIf { uri != null } ?: return
        val token = player.queueToken
        feed = wave.appScope.launch(Dispatchers.Main) {
            try {
                while (true) {
                    // Wait for the player to near the end of what's queued, or for another queue.
                    player.queueState.first { it.songs.size - it.index <= AHEAD || player.queueToken != token }
                    if (player.queueToken != token) return@launch
                    val page = try {
                        api.page(uri!!, next)
                    } catch (e: SpotifySignedOut) {
                        throw e
                    } catch (e: IOException) {
                        if (e is SpotifyError && e.code in 400..499 && e.code != 429) throw e
                        // Offline or a hiccup: the same page again shortly.
                        delay(5_000)
                        continue
                    }
                    if (player.queueToken != token) return@launch
                    page.tracks.forEach { stubs[it.id] = it }
                    player.addToQueue(page.tracks.map { it.asRow() })
                    next = page.nextOffset ?: return@launch
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError(e.message ?: "Couldn't load the rest of the playlist")
            }
        }
    }

    // ---- Editing -------------------------------------------------------------------------------

    /** A request that surely never got there, so sending it again can't do it twice. */
    private fun neverSent(e: Exception) = e is UnknownHostException || e is ConnectException

    /** Adds tracks to a Spotify playlist. False: there's no connection, so they're sent later. */
    suspend fun add(playlistUri: String, trackIds: List<String>): Boolean {
        val uris = trackIds.map { "spotify:track:$it" }
        val user = account.username
        // With no connection the hidden page for a token fails too, so ask the phone first.
        if (user != null && !com.ruskcoder.wavemusic.data.isOnline(wave)) return queueAdds(user, playlistUri, uris)
        return try {
            api.addToPlaylist(playlistUri, uris)
            true
        } catch (e: IOException) {
            // A list over 100 songs goes in parts, some of which may be in already.
            if (user == null || !neverSent(e) || uris.size > 100) throw e
            queueAdds(user, playlistUri, uris)
        }
    }

    private suspend fun queueAdds(user: String, playlistUri: String, uris: List<String>): Boolean = withContext(Dispatchers.IO) {
        uris.forEach { db.queue(user, "add", playlistUri, it) }
        false
    }

    suspend fun setLiked(trackId: String, liked: Boolean) = likeLock.withLock {
        val uri = "spotify:track:$trackId"
        val user = account.username
        try {
            if (liked) api.like(listOf(uri)) else api.unlike(listOf(uri))
            if (user != null) withContext(Dispatchers.IO) { db.dropLikes(user, uri) }
        } catch (e: IOException) {
            val refused = e is SpotifySignedOut || (e is SpotifyError && e.code in 400..499 && e.code != 429)
            if (refused || user == null) throw e
            withContext(Dispatchers.IO) { db.queue(user, if (liked) "like" else "unlike", LIKED_URI, uri) }
        }
    }

    /** No connection, so [song]'s track can't be looked up: the add waits with the song. */
    suspend fun addLater(playlistUri: String, song: Song) = withContext(Dispatchers.IO) {
        account.username?.let { db.queue(it, "add", playlistUri, song.videoId, song) }
    }

    /**
     * Mirrors a like made in Wave. Returns the match when Spotify has no certain track for it, so
     * the user can be asked; null when there's nothing to ask.
     */
    suspend fun mirrorLike(song: Song, liked: Boolean, track: String? = null): SpotifyMatch? {
        if (!signedIn || !account.state.value.syncLikes) return null
        val user = account.username ?: return null
        val match = try {
            if (track != null) SpotifyMatch(song, track, emptyList()) else spotifyFor(song)
        } catch (e: IOException) {
            if (e is SpotifySignedOut || e is SpotifyError) throw e
            withContext(Dispatchers.IO) { db.queue(user, if (liked) "like" else "unlike", LIKED_URI, song.videoId, song) }
            return null
        }
        withContext(Dispatchers.IO) { db.dropLikes(user, song.videoId) }
        match.track?.let { setLiked(it, liked) }
        return match.takeIf { liked && it.track == null && it.candidates.isNotEmpty() }
    }

    suspend fun create(name: String): SpotifyPlaylist {
        val uri = api.createPlaylist(name)
        val made = SpotifyPlaylist(uri, name, account.state.value.profile?.name, null, editable = true, owned = true)
        _state.update { s -> s.copy(playlists = listOf(made) + s.playlists) }
        return made
    }

    suspend fun rename(uri: String, name: String) {
        api.renamePlaylist(uri, name)
        _state.update { s -> s.copy(playlists = s.playlists.map { if (it.uri == uri) it.copy(name = name) else it }) }
    }

    suspend fun remove(uri: String) {
        api.removePlaylist(uri)
        _state.update { s -> s.copy(playlists = s.playlists.filterNot { it.uri == uri }) }
    }

    /** Sends edits that were waiting for a connection. */
    private suspend fun flush() = flushing.withLock {
        val user = account.username ?: return@withLock
        for (e in withContext(Dispatchers.IO) { db.edits(user) }) {
            try {
                val uri = if (e.song == null) e.uri else spotifyFor(e.song).track?.let { "spotify:track:$it" }
                if (uri == null) {
                    withContext(Dispatchers.IO) { db.done(e.id) }
                    _state.update { it.copy(error = "Couldn't match \"${e.song?.title}\" to a Spotify song") }
                    continue
                }
                when (e.kind) {
                    "like", "unlike" -> likeLock.withLock {
                        // Changed again while this ran: the newer one has been sent or is queued.
                        if (withContext(Dispatchers.IO) { db.edits(user) }.none { it.id == e.id }) return@withLock
                        if (e.kind == "like") api.like(listOf(uri)) else api.unlike(listOf(uri))
                    }
                    "add" -> api.addToPlaylist(e.target, listOf(uri))
                }
                withContext(Dispatchers.IO) { db.done(e.id) }
            } catch (x: SpotifySignedOut) {
                return@withLock
            } catch (x: IOException) {
                Log.w("WaveSpotify", "Couldn't send a waiting ${e.kind}", x)
                val answered = x is SpotifyError
                withContext(Dispatchers.IO) {
                    when {
                        neverSent(x) -> Unit
                        // It may have gone through: dropped rather than risk listing the song twice.
                        e.kind == "add" || e.tries >= 4 -> db.done(e.id)
                        else -> db.tried(e.id)
                    }
                }
                if (e.kind == "add" && !neverSent(x)) _state.update { it.copy(error = "A song saved for later may not have been added to Spotify") }
                if (!answered) return@withLock
            }
        }
    }

    private companion object {
        const val AHEAD = 6
    }
}
