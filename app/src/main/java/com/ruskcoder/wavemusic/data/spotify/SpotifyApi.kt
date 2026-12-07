package com.ruskcoder.wavemusic.data.spotify

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.TimeZone

/**
 * Spotify's web player services, used as the signed-in user. Reads and edits the library; never
 * reports plays.
 */
class SpotifyApi(
    private val client: OkHttpClient,
    private val session: SpotifySession,
    private val account: SpotifyAccount,
    cacheDir: java.io.File,
) {
    /** The first page of each playlist and the home rows as last loaded, for showing offline. */
    private val cache = java.io.File(cacheDir, "spotify-pages")

    private fun cacheFile(key: String): java.io.File {
        val name = java.security.MessageDigest.getInstance("SHA-1").digest("${account.username}|$key".toByteArray()).joinToString("") { "%02x".format(it) }
        return java.io.File(cache, name)
    }

    private fun keep(key: String, data: JSONObject) {
        runCatching {
            cache.mkdirs()
            val tmp = java.io.File(cache, "tmp-" + Thread.currentThread().id)
            tmp.writeText(data.toString())
            tmp.renameTo(cacheFile(key))
        }
    }

    private fun kept(key: String): JSONObject? = runCatching { JSONObject(cacheFile(key).readText()) }.getOrNull()

    fun clearCache() {
        cache.deleteRecursively()
    }

    /** [page] at its start as last loaded, or null. */
    fun savedPage(uri: String): SpotifyPage? = kept(uri)?.let { runCatching { parsePage(uri, it, 0) }.getOrNull() }

    fun savedHome(): List<SpotifyShelf>? = kept("home")?.let { runCatching { SpotifyParser.home(it, account.username) }.getOrNull() }

    fun savedPlaylists(): List<SpotifyPlaylist>? = kept("library")?.let { o ->
        val a = o.optJSONArray("playlists") ?: return null
        (0 until a.length()).map { a.getJSONObject(it) }.map {
            SpotifyPlaylist(
                it.getString("uri"), it.getString("name"), it.optString("owner").ifEmpty { null }, it.optString("art").ifEmpty { null },
                it.optBoolean("editable"), it.optBoolean("owned"), it.optString("format").ifEmpty { null },
                it.optInt("count", -1).takeIf { n -> n >= 0 }, it.optString("people").ifEmpty { null },
            )
        }
    }

    fun keepPlaylists(list: List<SpotifyPlaylist>) = keep(
        "library",
        JSONObject().put(
            "playlists",
            JSONArray(
                list.map {
                    JSONObject().put("uri", it.uri).put("name", it.name).put("owner", it.owner).put("art", it.art)
                        .put("editable", it.editable).put("owned", it.owned).put("format", it.format)
                        .put("count", it.count ?: -1).put("people", it.people)
                },
            ),
        ),
    )

    // ---- Reading -------------------------------------------------------------------------------

    /** The account signed in to. With a dead session the web player loads signed out, with no profile. */
    suspend fun profile(): SpotifyProfile {
        SpotifyParser.profile(query("profileAttributes", JSONObject()))?.let { return it }
        session.clear()
        account.setExpired()
        throw SpotifySignedOut()
    }

    suspend fun playlists(): List<SpotifyPlaylist> {
        val out = ArrayList<SpotifyPlaylist>()
        var offset = 0
        while (offset < 2000) {
            val page = query(
                "libraryV3",
                JSONObject().put("filters", JSONArray().put("Playlists")).put("order", JSONObject.NULL).put("textFilter", "")
                    .put("features", JSONArray(listOf("LIKED_SONGS", "YOUR_EPISODES_V2", "PRERELEASES", "PRERELEASES_V2", "CLIPS", "EVENTS")))
                    .put("limit", PAGE).put("offset", offset).put("flatten", true).put("expandedFolders", JSONArray())
                    .put("folderUri", JSONObject.NULL).put("includeFoldersWhenFlattening", false),
            )
            val (items, count, total) = SpotifyParser.library(page, account.username)
            out += items
            offset += PAGE
            if (count == 0 || offset >= total) break
        }
        return out.distinctBy { it.uri }.also(::keepPlaylists)
    }

    /** How many songs each of the account's playlists has, by URI. */
    suspend fun counts(): Map<String, Int> {
        val user = account.username ?: throw SpotifySignedOut()
        val c = rest("GET", "/playlist/v2/user/$user/rootlist?decorate=length&from=0&length=10000&format=json", null).optJSONObject("contents") ?: return emptyMap()
        val items = c.optJSONArray("items") ?: return emptyMap()
        val meta = c.optJSONArray("metaItems") ?: return emptyMap()
        return (0 until minOf(items.length(), meta.length())).mapNotNull { i ->
            val length = meta.optJSONObject(i)?.takeIf { it.has("length") }?.optInt("length") ?: return@mapNotNull null
            items.optJSONObject(i)?.optString("uri")?.takeIf { it.startsWith("spotify:playlist:") }?.let { it to length }
        }.toMap()
    }

    /** Who made a playlist, as its page puts it: a Blend's members, else its owner. Not kept offline. */
    suspend fun people(uri: String): String? = parsePage(
        uri,
        query("fetchPlaylist", JSONObject().put("uri", uri).put("offset", 0).put("limit", 1).put("enableWatchFeedEntrypoint", false).put("includeEpisodeContentRatingsV2", false)),
        0,
    ).byline?.text

    /** A page of a playlist, an album or Liked Songs. */
    suspend fun page(uri: String, offset: Int = 0): SpotifyPage {
        val data = when {
            uri == LIKED_URI -> query("fetchLibraryTracks", JSONObject().put("offset", offset).put("limit", PAGE))
            uri.startsWith("spotify:album:") -> query("getAlbum", JSONObject().put("uri", uri).put("locale", "").put("offset", offset).put("limit", PAGE))
            else -> query(
                "fetchPlaylist",
                JSONObject().put("uri", uri).put("offset", offset).put("limit", 100)
                    .put("enableWatchFeedEntrypoint", false).put("includeEpisodeContentRatingsV2", false),
            )
        }
        return parsePage(uri, data, offset).also { if (offset == 0) keep(uri, data) }
    }

    private fun parsePage(uri: String, data: JSONObject, offset: Int): SpotifyPage = when {
        uri == LIKED_URI -> SpotifyParser.liked(data, offset)
        uri.startsWith("spotify:album:") -> SpotifyParser.album(data, offset)
        else -> SpotifyParser.playlist(data, offset, account.username)
    }

    suspend fun search(term: String): SpotifyResults = SpotifyParser.search(
        query("searchDesktop", searchVars(term, 20).put("includeArtistHasConcertsField", false).put("includeLocalConcertsField", false)),
    )

    suspend fun searchTracks(term: String, limit: Int = 10): List<SpotifyTrack> = SpotifyParser.search(query("searchTracks", searchVars(term, limit))).tracks

    private fun searchVars(term: String, limit: Int) = JSONObject().put("searchTerm", term).put("offset", 0).put("limit", limit)
        .put("numberOfTopResults", 5).put("includeAudiobooks", false).put("includePreReleases", false).put("includeAuthors", false)

    suspend fun home(): List<SpotifyShelf> {
        val data = query(
            "home",
            JSONObject().put("includeHomeChapterVideoCards", false).put("homeEndUserIntegration", "INTEGRATION_WEB_PLAYER")
                .put("timeZone", TimeZone.getDefault().id).put("sp_t", cookieValue("sp_t")).put("facet", "")
                .put("sectionItemsLimit", 10).put("includeEpisodeContentRatingsV2", false),
        )
        return SpotifyParser.home(data, account.username).also { keep("home", data) }
    }

    // ---- Editing -------------------------------------------------------------------------------

    suspend fun like(uris: List<String>) {
        query("addToLibrary", JSONObject().put("uris", JSONArray(uris)))
    }

    suspend fun unlike(uris: List<String>) {
        val input = JSONObject()
            .put("curations", JSONArray().put(JSONObject().put("contextUri", LIKED_URI).put("curationType", "UNCURATE")))
            .put("itemUris", JSONArray(uris))
        query("applyCurations", JSONObject().put("input", input))
    }

    suspend fun addToPlaylist(uri: String, tracks: List<String>) = tracks.chunked(100).forEach { part ->
        query(
            "addToPlaylist",
            JSONObject().put("playlistUri", uri).put("playlistItemUris", JSONArray(part))
                .put("newPosition", JSONObject().put("moveType", "BOTTOM_OF_PLAYLIST").put("fromUid", JSONObject.NULL)),
        )
    }

    suspend fun removeFromPlaylist(uri: String, uids: List<String>) {
        query("removeFromPlaylist", JSONObject().put("playlistUri", uri).put("uids", JSONArray(uids)))
    }

    suspend fun createPlaylist(name: String): String {
        val uri = rest("POST", "/playlist/v2/playlist?format=json", JSONObject().put("ops", JSONArray().put(rename(name)))).getString("uri")
        query("addItemsToRootlist", JSONObject().put("uris", JSONArray().put(uri)))
        return uri
    }

    suspend fun renamePlaylist(uri: String, name: String) {
        val delta = JSONObject().put("ops", JSONArray().put(rename(name)))
            .put("info", JSONObject().put("source", JSONObject().put("client", "WEBPLAYER")))
        rest("POST", "/playlist/v2/playlist/${uri.substringAfterLast(':')}/changes?format=json", JSONObject().put("deltas", JSONArray().put(delta)))
    }

    private fun rename(name: String) = JSONObject().put("kind", "UPDATE_LIST_ATTRIBUTES")
        .put("updateListAttributes", JSONObject().put("newAttributes", JSONObject().put("values", JSONObject().put("name", name))))

    /** Takes a playlist out of the library; deleting one's own is the same thing on Spotify. */
    suspend fun removePlaylist(uri: String) {
        query("removeItemsFromRootlist", JSONObject().put("uris", JSONArray().put(uri)))
    }

    /** Spotify's radio for a song or playlist: the URI of the playlist it makes. */
    suspend fun radio(seed: String): String =
        rest("GET", "/inspiredby-mix/v2/seed_to_playlist/$seed?response-format=json", null)
            .optJSONArray("mediaItems")?.optJSONObject(0)?.optString("uri")?.takeIf { it.isNotEmpty() }
            ?: throw SpotifyError(404, "Spotify has no radio for this")

    /**
     * Moves [uri] in the account's library list to just after [after] (or to the top). The list
     * holds folders' start and end markers too, so places are found by URI.
     */
    suspend fun moveInLibrary(uri: String, after: String?) {
        val user = account.username ?: throw SpotifySignedOut()
        val list = rest("GET", "/playlist/v2/user/$user/rootlist?decorate=revision&from=0&length=10000&format=json", null)
        val items = list.optJSONObject("contents")?.optJSONArray("items") ?: return
        val uris = (0 until items.length()).map { items.getJSONObject(it).optString("uri") }
        val from = uris.indexOf(uri).takeIf { it >= 0 } ?: return
        // An insertion point among the items as they are before the move.
        val to = if (after == null) 0 else (uris.indexOf(after).takeIf { it >= 0 } ?: return) + 1
        if (to == from || to == from + 1) return
        val op = JSONObject().put("kind", "MOV").put("mov", JSONObject().put("fromIndex", from).put("length", 1).put("toIndex", to))
        val delta = JSONObject().put("ops", JSONArray().put(op)).put("info", JSONObject().put("source", JSONObject().put("client", "WEBPLAYER")))
        rest("POST", "/playlist/v2/user/$user/rootlist/changes?format=json", JSONObject().put("baseRevision", list.optString("revision")).put("deltas", JSONArray().put(delta)))
    }

    /** A link that lets whoever opens it add songs to [uri] for a week, as Spotify's Invite collaborators makes. */
    suspend fun inviteLink(uri: String): String {
        val id = uri.substringAfterLast(':')
        val body = JSONObject().put("permission", JSONObject().put("permissionLevel", "CONTRIBUTOR")).put("ttlMs", 604_800_000L)
        val token = rest("POST", "/playlist-permission/v1/playlist/$id/permission-grant", body).optString("token").ifEmpty { null }
            ?: throw SpotifyError(502, "Spotify didn't make an invite link")
        return "https://open.spotify.com/playlist/$id?pt=$token"
    }

    // ---- Blend ---------------------------------------------------------------------------------

    /** Makes a Blend invitation link. Spotify has no way to take one back. */
    suspend fun createBlend(): String = rest("POST", "/blend-invitation/v1/generate", null).getString("invite")

    suspend fun blendInvite(id: String): BlendInvite = SpotifyParser.blend(id, rest("GET", "/blend-invitation/v3/view-invitation/$id", null))

    suspend fun joinBlend(id: String): String? = rest("PUT", "/blend-invitation/v2/join/$id", null).optString("playlist_uri").takeIf { it.isNotEmpty() }

    // ---- Requests ------------------------------------------------------------------------------

    private fun cookieValue(name: String) =
        account.cookie.orEmpty().split(";").map { it.trim() }.firstOrNull { it.startsWith("$name=") }?.substringAfter('=').orEmpty()

    private suspend fun query(operation: String, variables: JSONObject): JSONObject {
        val body = JSONObject().put("variables", variables).put("operationName", operation)
            .put("extensions", JSONObject().put("persistedQuery", JSONObject().put("version", 1).put("sha256Hash", HASHES.getValue(operation))))
        val answer = send("POST", "https://api-partner.spotify.com/pathfinder/v2/query", body)
        val data = answer.optJSONObject("data")
        // A partial answer is still usable for reading; errors with nothing usable aren't.
        if (data == null || data.keys().asSequence().all { data.isNull(it) }) {
            val message = answer.optJSONArray("errors")?.optJSONObject(0)?.optString("message").orEmpty()
            throw when {
                "PersistedQuery" in message -> SpotifyError(410, "Spotify changed this request ($operation). Wave needs an update.")
                else -> SpotifyError(400, message.ifEmpty { "Spotify sent an empty answer" })
            }
        }
        return data
    }

    private suspend fun rest(method: String, path: String, body: JSONObject?) = send(method, "https://spclient.wg.spotify.com$path", body)

    private suspend fun send(method: String, url: String, body: JSONObject?): JSONObject = withContext(Dispatchers.IO) {
        var rejected: SpotifyTokens? = null
        var waited = false
        var answer: JSONObject? = null
        while (answer == null) {
            val tokens = session.get(rejected)
            val payload = if (method == "GET") null else (body?.toString() ?: "").toRequestBody(JSON)
            val request = Request.Builder().url(url).method(method, payload)
                .header("Authorization", tokens.authorization).header("User-Agent", SpotifySession.USER_AGENT)
                .header("Accept", "application/json").header("App-Platform", "WebPlayer")
                .header("Origin", "https://open.spotify.com").header("Referer", "https://open.spotify.com/")
            tokens.clientToken?.let { request.header("client-token", it) }
            tokens.appVersion?.let { request.header("spotify-app-version", it) }
            val (code, text, retryAfter) = client.newCall(request.build()).execute().use {
                Triple(it.code, it.body?.string().orEmpty(), it.header("Retry-After")?.toLongOrNull() ?: 2)
            }
            when {
                code in 200..299 -> answer = runCatching { if (text.isBlank()) JSONObject() else JSONObject(text) }
                    .getOrElse { throw SpotifyError(502, "Spotify sent something Wave can't read") }
                code == 401 && rejected == null -> rejected = tokens
                code == 401 -> {
                    account.setExpired()
                    throw SpotifySignedOut()
                }
                code == 429 && !waited && retryAfter <= 10 -> {
                    waited = true
                    delay(retryAfter * 1000)
                }
                else -> throw SpotifyError(code, if (code == 429) "Spotify is busy. Try again in a bit." else "Spotify answered $code")
            }
        }
        answer
    }

    private companion object {
        const val PAGE = 50
        val JSON = "application/json;charset=UTF-8".toMediaType()

        /** The web player's stored queries, by name. An ID changes when Spotify edits the query. */
        val HASHES = mapOf(
            "profileAttributes" to "08ffb4730af3746e04a8301396f20875dbbce10c75243803091a9274eacc8ac0",
            "libraryV3" to "83c39c86ce0bd2f045ba068154ef1bf7a75483951fa1c7f1bf28a77b9540f38c",
            "home" to "e8cedfc1aa7cc8bad7a83a3f39456164fbca7eb92dd626640a5910991ec898c0",
            "fetchPlaylist" to "9d10e82a075b6d371a5a8161fc8b1b802ca55971d52bb79d127a0251a432c57e",
            "searchDesktop" to "dd4baf2c2759133c5422531bda654eadd8363589991778e0496abb8b9d9a40bc",
            "searchTracks" to "b02683192a98dde7966b5e6655a79eeb62713eab703eda9902c932818dd52751",
            "fetchLibraryTracks" to "087278b20b743578a6262c2b0b4bcd20d879c503cc359a2285baf083ef944240",
            "getAlbum" to "b9bfabef66ed756e5e13f68a942deb60bd4125ec1f1be8cc42769dc0259b4b10",
            "addToLibrary" to "a3c1ff58e6a36fec5fe1e3a193dc95d9071d96b9ba53c5ba9c1494fb1ee73915",
            "applyCurations" to "05b739a3a73091c213385233b9d3ed8a857c2ca29d2eebadb3d04ed12e288697",
            "addToPlaylist" to "47b2a1234b17748d332dd0431534f22450e9ecbb3d5ddcdacbd83368636a0990",
            "removeFromPlaylist" to "47b2a1234b17748d332dd0431534f22450e9ecbb3d5ddcdacbd83368636a0990",
            "addItemsToRootlist" to "bd9c5cae1ee80ebca05d7ed12fd394216f49a20ce72d9dc762868df0f14522ea",
            "removeItemsFromRootlist" to "3422f1866532820a1d8d0560f88542dbdbd35d0377ee5ecd49593590f5f1e86b",
        )
    }
}
