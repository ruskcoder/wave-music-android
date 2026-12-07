package com.ruskcoder.wavemusic.data.innertube

import com.ruskcoder.wavemusic.data.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale

/**
 * A small client for YouTube Music's own web API (InnerTube, the WEB_REMIX client). Search,
 * artist, album and playlist pages, the home feed, radio, and, when signed in, the user's library.
 *
 * Signing in is cookie based: [cookie] is the music.youtube.com cookie captured by the login page.
 * Requests are then signed with SAPISIDHASH, the same way the website does it.
 */
class YouTubeMusic(
    private val client: OkHttpClient,
    private val cookie: () -> String?,
    /** `X-Goog-AuthUser`: which account in the cookie is meant (0 is the first). */
    private val authUser: () -> String? = { null },
    /** The brand account the YouTube channel belongs to, if it does. */
    private val pageId: () -> String? = { null },
    /** Saved page responses, for opening pages offline. */
    private val cache: ResponseCache? = null,
    /** Whether the phone has a connection; when it doesn't, saved pages are used straight away. */
    private val online: () -> Boolean = { true },
) {

    private val json = "application/json".toMediaType()

    /**
     * [post] for pages: from the server when online (saving the response), else the saved copy.
     * A failed request also falls back to the saved copy, so a flaky connection still shows pages.
     */
    private suspend fun cachedPost(endpoint: String, body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val savedOnly = coroutineContext[SavedOnly.Key] != null
        val store = cache ?: if (savedOnly) throw NotSaved() else return@withContext post(endpoint, body)
        // Keyed by account too, so one account's library never shows for another.
        val key = store.key(endpoint, body.toString(), cookie()?.let(::sapisid))
        if (savedOnly) {
            store.get(key)?.let { return@withContext JSONObject(it) }
            throw NotSaved()
        }
        if (!online()) {
            store.get(key)?.let { return@withContext JSONObject(it) }
            error("You're offline and this page isn't saved on your phone yet")
        }
        try {
            post(endpoint, body).also { store.put(key, it.toString()) }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            store.get(key)?.let { JSONObject(it) } ?: throw e
        }
    }

    /** Marks a coroutine whose page requests read only the saved copies (see [saved]). */
    private object SavedOnly : kotlin.coroutines.AbstractCoroutineContextElement(Key) {
        object Key : kotlin.coroutines.CoroutineContext.Key<SavedOnly>
    }

    private class NotSaved : Exception("Not saved")

    /**
     * Runs [block] (page calls like [playlist], [home], [libraryPlaylists]) against the pages
     * saved on the phone only, with no network: null when any page it needs isn't saved. Lets a
     * screen show the saved copy at once while the fresh one loads.
     */
    suspend fun <T> saved(block: suspend YouTubeMusic.() -> T): T? =
        if (cache == null) null
        else withContext(SavedOnly) { runCatching { block() }.getOrNull() }

    private suspend fun post(endpoint: String, body: JSONObject = JSONObject()): JSONObject = withContext(Dispatchers.IO) {
        // Requests that only reach the server (search, radio, player) have no saved copy.
        if (coroutineContext[SavedOnly.Key] != null) throw NotSaved()
        val c = cookie()?.takeIf { sapisid(it) != null }
        val public = isPublic(endpoint, body)
        // Google turned this sign-in down a moment ago: public pages go without it for now.
        val skipAuth = public && System.currentTimeMillis() < authRejectedUntil
        if (c == null || skipAuth) return@withContext send(endpoint, body, null)
        try {
            send(endpoint, body, c)
        } catch (e: AuthRejected) {
            if (!public) throw e
            // A refused sign-in shouldn't leave search and Home empty too.
            android.util.Log.w(TAG, "Signed-in $endpoint refused (${e.code}); loading it signed out")
            authRejectedUntil = System.currentTimeMillis() + AUTH_RETRY_AFTER_MS
            send(endpoint, body, null)
        }
    }

    @Volatile private var authRejectedUntil = 0L

    private class AuthRejected(val code: Int) :
        Exception("YouTube Music didn't accept your sign-in (HTTP $code). Try signing out and in again.")

    /** Requests that work without an account (and mean the same thing signed out). */
    private fun isPublic(endpoint: String, body: JSONObject): Boolean = when (endpoint) {
        "search", "music/get_search_suggestions", "next" -> true
        "browse" -> {
            val id = body.optString("browseId")
            !(id.startsWith("FEmusic_li") || id.startsWith("FEmusic_history") || id == "VLLM")
        }
        else -> false
    }

    private fun send(endpoint: String, original: JSONObject, cookie: String?): JSONObject {
        // A copy, so the caller's body (also the cache key) isn't changed by the context added here.
        val body = JSONObject(original.toString())
        val context = JSONObject().put(
            "client",
            JSONObject()
                .put("clientName", "WEB_REMIX")
                .put("clientVersion", CLIENT_VERSION)
                .put("hl", Locale.getDefault().language.ifBlank { "en" })
                .put("gl", Locale.getDefault().country.ifBlank { "US" }),
        )
        // A brand-account channel: act as it, the way the website does.
        val brand = if (cookie != null) pageId()?.takeIf { it.isNotBlank() } else null
        if (brand != null) context.put("user", JSONObject().put("onBehalfOfUser", brand))
        body.put("context", context)
        val builder = Request.Builder()
            .url("$BASE/$endpoint?prettyPrint=false")
            .post(body.toString().toRequestBody(json))
            .header("Content-Type", "application/json")
            .header("User-Agent", USER_AGENT)
            .header("Origin", ORIGIN)
            .header("Referer", "$ORIGIN/")
            .header("X-Origin", ORIGIN)
            .header("X-YouTube-Client-Name", "67")
            .header("X-YouTube-Client-Version", CLIENT_VERSION)
        if (cookie != null) {
            builder.header("Cookie", cookie)
            sapisidHash(cookie)?.let {
                builder.header("Authorization", it).header("X-Goog-AuthUser", authUser()?.ifBlank { null } ?: "0")
            }
            if (brand != null) builder.header("X-Goog-PageId", brand)
        }
        return client.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (cookie != null && (response.code == 401 || response.code == 403)) throw AuthRejected(response.code)
            if (!response.isSuccessful) error("YouTube Music ${response.code}")
            JSONObject(text)
        }
    }

    val signedIn: Boolean get() = cookie()?.let(::sapisid) != null

    // ---- Watch history -------------------------------------------------------------------------

    /** Where to report a play of [videoId], with a fresh playback nonce for this play. */
    suspend fun playTracking(videoId: String): PlayTracking = withContext(Dispatchers.IO) {
        check(signedIn) { "Not signed in" }
        val player = post("player", JSONObject().put("videoId", videoId))
        val urls = player.optJSONObject("playbackTracking")
        fun url(name: String) = urls?.optJSONObject(name)?.optString("baseUrl")?.takeIf { it.isNotBlank() }
            ?: error("No $name for $videoId")
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        PlayTracking(
            playbackUrl = url("videostatsPlaybackUrl"),
            watchTimeUrl = url("videostatsWatchtimeUrl"),
            nonce = (1..16).map { alphabet.random() }.joinToString(""),
            startedAtMs = android.os.SystemClock.elapsedRealtime(),
        )
    }

    /** Adds the play to the signed-in account's history, the way the website does. */
    suspend fun reportPlayStart(t: PlayTracking) = report(t, t.playbackUrl, emptyMap())

    /** Reports the [segments] (media positions, ms) heard since the last report. */
    suspend fun reportWatchTime(t: PlayTracking, segments: List<Pair<Long, Long>>, durationMs: Long, playing: Boolean, final: Boolean) {
        fun sec(ms: Long) = String.format(Locale.US, "%.3f", ms / 1000.0)
        val end = segments.lastOrNull()?.second ?: t.lastPositionMs
        // A long backlog goes in several requests, to keep their URLs short.
        val chunks = segments.chunked(20).ifEmpty { listOf(listOf(end to end)) }
        chunks.forEachIndexed { i, chunk ->
            val query = buildMap {
                put("cmt", sec(chunk.last().second))
                put("st", chunk.joinToString(",") { sec(it.first) })
                put("et", chunk.joinToString(",") { sec(it.second) })
                put("state", if (playing) "playing" else "paused")
                if (durationMs > 0) put("len", sec(durationMs))
                if (final && i == chunks.lastIndex) put("final", "1")
            }
            report(t, t.watchTimeUrl, query)
        }
        t.lastPositionMs = end
    }

    private suspend fun report(t: PlayTracking, base: String, query: Map<String, String>) = withContext(Dispatchers.IO) {
        val c = cookie()?.takeIf { sapisid(it) != null } ?: error("Not signed in")
        val url = base.toHttpUrl().newBuilder()
            .scheme("https")
            .setQueryParameter("ver", "2")
            .setQueryParameter("c", "WEB_REMIX")
            .setQueryParameter("cver", CLIENT_VERSION)
            .setQueryParameter("cpn", t.nonce)
            .setQueryParameter("rt", ((android.os.SystemClock.elapsedRealtime() - t.startedAtMs) / 1000).toString())
            .apply { query.forEach { (k, v) -> setQueryParameter(k, v) } }
            .build()
        // The sign-in cookie only ever goes to YouTube.
        check(url.host == "youtube.com" || url.host.endsWith(".youtube.com")) { "Unexpected host ${url.host}" }
        val request = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", USER_AGENT)
            .header("Origin", ORIGIN)
            .header("Referer", "$ORIGIN/")
            .header("Cookie", c)
            .apply {
                sapisidHash(c)?.let { header("Authorization", it).header("X-Goog-AuthUser", authUser()?.ifBlank { null } ?: "0") }
                pageId()?.takeIf { it.isNotBlank() }?.let { header("X-Goog-PageId", it) }
            }
            .build()
        client.newCall(request).execute().use { r ->
            if (!r.isSuccessful) error("History ${r.code}")
        }
    }

    // ---- Search --------------------------------------------------------------------------------

    suspend fun search(query: String, params: String? = null): SearchPage {
        val body = JSONObject().put("query", query)
        params?.let { body.put("params", it) }
        return Parser.searchPage(post("search", body))
    }

    suspend fun searchMore(continuation: String): ListPage =
        Parser.listContinuation(post("search", JSONObject().put("continuation", continuation)))

    suspend fun suggestions(input: String): SearchSuggestions =
        Parser.suggestions(post("music/get_search_suggestions", JSONObject().put("input", input)))

    // ---- Pages ---------------------------------------------------------------------------------

    private suspend fun browse(id: String, params: String? = null): JSONObject {
        val body = JSONObject().put("browseId", id)
        params?.let { body.put("params", it) }
        return cachedPost("browse", body)
    }

    private suspend fun browseMore(continuation: String): JSONObject =
        cachedPost("browse", JSONObject().put("continuation", continuation))

    suspend fun artist(id: String): ArtistPage = Parser.artistPage(id, browse(id))

    suspend fun album(id: String): AlbumPage = Parser.albumPage(id, browse(id))

    /** [id] is a playlist ID without the VL prefix. [params] comes from "See all" links. */
    suspend fun playlist(id: String, params: String? = null): PlaylistPage =
        Parser.playlistPage(id, browse(if (id.startsWith("VL")) id else "VL$id", params))

    suspend fun playlistMore(continuation: String): ListPage = Parser.listContinuation(browseMore(continuation))

    suspend fun grid(ref: BrowseRef): GridPage = Parser.gridPage(browse(ref.browseId, ref.params))

    suspend fun gridMore(continuation: String): GridPage = Parser.gridContinuation(browseMore(continuation))

    suspend fun home(): HomePage = Parser.homePage(browse("FEmusic_home"))

    suspend fun homeMore(continuation: String): HomePage = Parser.homePage(browseMore(continuation))

    /** A radio started from [videoId]: the song itself first, then about 50 more. */
    suspend fun radio(videoId: String, playlistId: String? = null, params: String? = null): Pair<List<Song>, String?> {
        val body = JSONObject()
            .put("videoId", videoId)
            .put("playlistId", playlistId ?: "RDAMVM$videoId")
            .put("isAudioOnly", true)
        params?.let { body.put("params", it) }
        return Parser.radio(post("next", body))
    }

    /** Songs of a watch playlist (an album's OLAK… list, a mix), without a starting song. */
    suspend fun watchPlaylist(playlistId: String, params: String? = null): List<Song> {
        val body = JSONObject().put("playlistId", playlistId).put("isAudioOnly", true)
        params?.let { body.put("params", it) }
        return Parser.radio(post("next", body)).first
    }

    suspend fun radioMore(continuation: String): Pair<List<Song>, String?> =
        Parser.radio(post("next", JSONObject().put("continuation", continuation).put("isAudioOnly", true)))

    // ---- Explore: moods, genres, charts --------------------------------------------------------

    /** YouTube Music's "Moods & genres" page: groups of coloured buttons, each a category page. */
    suspend fun moodsAndGenres(): List<MoodGroup> = Parser.moods(browse("FEmusic_moods_and_genres"))

    /** A page of shelves: a mood or genre category, or any other browse page made of sections. */
    suspend fun sections(ref: BrowseRef): HomePage = Parser.homePage(browse(ref.browseId, ref.params))

    /** The charts for [country] (an ISO code, or "ZZ" for global); null is the phone's region. */
    suspend fun charts(country: String? = null): ChartsPage {
        val body = JSONObject().put("browseId", "FEmusic_charts")
        if (country != null) body.put("formData", JSONObject().put("selectedValues", JSONArray().put(country)))
        return Parser.charts(cachedPost("browse", body))
    }

    // ---- Lyrics and loudness -------------------------------------------------------------------

    /** YouTube Music's own lyrics for a song (plain text), or null when it has none. */
    suspend fun lyrics(videoId: String): String? {
        val next = post("next", JSONObject().put("videoId", videoId).put("isAudioOnly", true))
        val browseId = findAll(next, "tabRenderer")
            .mapNotNull { it.o("endpoint", "browseEndpoint").str("browseId") }
            .firstOrNull { it.startsWith("MPLYt") }
            ?: return null
        val page = post("browse", JSONObject().put("browseId", browseId))
        return findFirst(page, "musicDescriptionShelfRenderer").o("description").text()?.takeIf { it.isNotBlank() }
    }

    /**
     * How much louder (positive) or quieter (negative) than YouTube's reference level the song is,
     * in dB; null when the player response doesn't say.
     */
    suspend fun loudnessDb(videoId: String): Double? {
        val player = post("player", JSONObject().put("videoId", videoId))
        val audio = player.o("playerConfig", "audioConfig") ?: return null
        return when {
            audio.has("loudnessDb") -> audio.optDouble("loudnessDb")
            audio.has("perceptualLoudnessDb") -> audio.optDouble("perceptualLoudnessDb") + 14.0
            else -> null
        }?.takeIf { !it.isNaN() }
    }

    // ---- Account -------------------------------------------------------------------------------

    /** Likes a song in the signed-in account (it joins "Liked songs"), or removes the like. */
    suspend fun setLiked(videoId: String, liked: Boolean) {
        val body = JSONObject().put("target", JSONObject().put("videoId", videoId))
        post(if (liked) "like/like" else "like/removelike", body)
    }

    /** The account's liked songs, newest first, following up to [maxPages] pages. */
    suspend fun likedSongs(maxPages: Int = 10): List<Song> {
        val first = Parser.playlistPage("LM", post("browse", JSONObject().put("browseId", "VLLM")))
        val songs = first.songs.toMutableList()
        var next = first.continuation
        var guard = 0
        while (next != null && guard++ < maxPages) {
            val more = Parser.listContinuation(post("browse", JSONObject().put("continuation", next)))
            songs += more.items.filterIsInstance<SongItem>().map { it.song }
            next = more.continuation.takeIf { more.items.isNotEmpty() }
        }
        return songs.distinctBy { it.videoId }
    }

    /** The account's listening history, in YouTube Music's day groups ("Today", "Yesterday", …). */
    suspend fun history(): List<Section> = Parser.homePage(post("browse", JSONObject().put("browseId", "FEmusic_history"))).sections

    suspend fun account(): AccountInfo? = Parser.account(post("account/account_menu"))

    /** The signed-in user's playlists, as shown in YouTube Music's library. */
    suspend fun libraryPlaylists(): List<PlaylistItem> {
        val page = Parser.gridPage(browse("FEmusic_liked_playlists"))
        val all = page.items.toMutableList()
        var next = page.continuation
        var guard = 0
        while (next != null && guard++ < 10) {
            val more = gridMore(next)
            all += more.items
            next = more.continuation.takeIf { more.items.isNotEmpty() }
        }
        return all.filterIsInstance<PlaylistItem>()
    }

    suspend fun createPlaylist(title: String, videoIds: List<String> = emptyList()): String? {
        val body = JSONObject()
            .put("title", title)
            .put("privacyStatus", "PRIVATE")
            .put("videoIds", JSONArray(videoIds))
        return post("playlist/create", body).str("playlistId")
    }

    /**
     * Adds [videoIds] to the end of the playlist. Returns the songs YouTube says it added, as
     * videoId to setVideoId (the id that removing a song needs); null when the reply doesn't
     * say whether it worked, empty when it says nothing was added.
     */
    suspend fun addToPlaylist(playlistId: String, videoIds: List<String>): Map<String, String?>? {
        val actions = JSONArray()
        videoIds.forEach { actions.put(JSONObject().put("action", "ACTION_ADD_VIDEO").put("addedVideoId", it)) }
        val reply = post("browse/edit_playlist", JSONObject().put("playlistId", playlistId.removePrefix("VL")).put("actions", actions))
        val status = reply.str("status")
        if (status != null && status != "STATUS_SUCCEEDED") return emptyMap()
        val results = reply.optJSONArray("playlistEditResults") ?: return null
        val added = LinkedHashMap<String, String?>()
        for (i in 0 until results.length()) {
            val data = results.optJSONObject(i)?.optJSONObject("playlistEditVideoAddedResultData") ?: continue
            data.str("videoId")?.let { added[it] = data.str("setVideoId") }
        }
        return added.takeIf { it.isNotEmpty() || status == null }
    }

    suspend fun removeFromPlaylist(playlistId: String, videoId: String, setVideoId: String) {
        val action = JSONObject()
            .put("action", "ACTION_REMOVE_VIDEO")
            .put("removedVideoId", videoId)
            .put("setVideoId", setVideoId)
        post("browse/edit_playlist", JSONObject().put("playlistId", playlistId.removePrefix("VL")).put("actions", JSONArray().put(action)))
    }

    suspend fun renamePlaylist(playlistId: String, title: String) {
        val action = JSONObject().put("action", "ACTION_SET_PLAYLIST_NAME").put("playlistName", title)
        post("browse/edit_playlist", JSONObject().put("playlistId", playlistId.removePrefix("VL")).put("actions", JSONArray().put(action)))
    }

    /** [privacy] is PUBLIC, UNLISTED or PRIVATE. */
    suspend fun setPrivacy(playlistId: String, privacy: String) {
        val action = JSONObject().put("action", "ACTION_SET_PLAYLIST_PRIVACY").put("playlistPrivacy", privacy)
        post("browse/edit_playlist", JSONObject().put("playlistId", playlistId.removePrefix("VL")).put("actions", JSONArray().put(action)))
    }

    /**
     * The link that lets people add songs to the user's playlist, turning collaboration on first
     * if it's off (as the Collaborate panel's switch does).
     */
    suspend fun inviteLink(playlistId: String): String? {
        val id = playlistId.removePrefix("VL")
        // The panel's params: field 138 holding field 1, the playlist ID.
        val inner = byteArrayOf(0x0a) + varint(id.length) + id.toByteArray()
        val params = android.util.Base64.encodeToString(
            byteArrayOf(0xd2.toByte(), 0x08) + varint(inner.size) + inner,
            android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING,
        )
        suspend fun panel() = findFirst(post("get_panel", JSONObject().put("panelId", "PAplaylist_collaborate").put("params", params)), "playlistCollaborationViewModel")
        fun link(vm: JSONObject?) = vm.o("copyLinkButton", "buttonViewModel", "onTap", "innertubeCommand", "copyLinkCommand").str("shortUrl")
        fun on(vm: JSONObject?, setting: String) = vm.o(setting, "switchListItemViewModel")?.optBoolean("switchedOnByDefault") == true
        val vm = panel()
        if (link(vm) != null && on(vm, "collaboratePlaylistCollaborationSetting") && on(vm, "allowNewCollaboratorsPlaylistCollaborationSetting")) return link(vm)
        val create = JSONObject().put("action", "ACTION_CREATE_COLLABORATION_INVITE_LINK")
        post("browse/edit_playlist", JSONObject().put("playlistId", id).put("actions", JSONArray().put(create)))
        return link(panel())
    }

    private fun varint(n: Int): ByteArray {
        val out = ArrayList<Byte>()
        var v = n
        while (v >= 0x80) {
            out += ((v and 0x7f) or 0x80).toByte()
            v = v ushr 7
        }
        out += v.toByte()
        return out.toByteArray()
    }

    suspend fun deletePlaylist(playlistId: String) {
        post("playlist/delete", JSONObject().put("playlistId", playlistId.removePrefix("VL")))
    }

    /** Saves (likes) an album or playlist to the YouTube Music library, or removes it. */
    suspend fun setSaved(playlistId: String, saved: Boolean) {
        val body = JSONObject().put("target", JSONObject().put("playlistId", playlistId.removePrefix("VL")))
        post(if (saved) "like/like" else "like/removelike", body)
    }

    suspend fun setSubscribed(channelId: String, subscribed: Boolean) {
        val body = JSONObject().put("channelIds", JSONArray().put(channelId))
        post(if (subscribed) "subscription/subscribe" else "subscription/unsubscribe", body)
    }

    companion object {
        private const val BASE = "https://music.youtube.com/youtubei/v1"
        private const val TAG = "WaveYtm"
        /** After a refused sign-in, public pages skip it for this long before trying it again. */
        private const val AUTH_RETRY_AFTER_MS = 10 * 60 * 1000L
        const val ORIGIN = "https://music.youtube.com"
        private const val CLIENT_VERSION = "1.20251110.03.00"
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        fun sapisid(cookie: String): String? = cookie.split(";")
            .map { it.trim() }
            .firstOrNull { it.startsWith("SAPISID=") || it.startsWith("__Secure-3PAPISID=") }
            ?.substringAfter("=")
            ?.takeIf { it.isNotBlank() }

        private fun sapisidHash(cookie: String): String? {
            val sapisid = sapisid(cookie) ?: return null
            val time = System.currentTimeMillis() / 1000
            val digest = MessageDigest.getInstance("SHA-1").digest("$time $sapisid $ORIGIN".toByteArray())
            val hex = digest.joinToString("") { "%02x".format(it) }
            return "SAPISIDHASH ${time}_$hex"
        }
    }
}

/** Where YouTube takes reports of one play, and the nonce that ties them together. */
class PlayTracking(val playbackUrl: String, val watchTimeUrl: String, val nonce: String, val startedAtMs: Long) {
    @Volatile var lastPositionMs: Long = 0
}
