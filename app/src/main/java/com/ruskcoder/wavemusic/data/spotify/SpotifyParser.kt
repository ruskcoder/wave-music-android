package com.ruskcoder.wavemusic.data.spotify

import org.json.JSONObject
import kotlin.math.abs

internal object SpotifyParser {
    private fun JSONObject?.o(vararg path: String): JSONObject? = path.fold(this) { at, k -> at?.optJSONObject(k) }
    private fun JSONObject?.s(key: String): String? = if (this == null || isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }
    private fun JSONObject?.list(key: String): List<JSONObject> {
        val a = this?.optJSONArray(key) ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    }

    /** The picture nearest 300px: enough for cards and headers without the 640px one in lists. */
    private fun art(holder: JSONObject?): String? =
        holder.list("sources").minByOrNull { abs((it.optInt("width").takeIf { w -> w > 0 } ?: 300) - 300) }.s("url")

    private fun artists(o: JSONObject?) = o.o("artists").list("items").mapNotNull { it.o("profile").s("name") }

    fun profile(data: JSONObject): SpotifyProfile? {
        val p = data.o("me", "profile") ?: return null
        val user = p.s("username") ?: return null
        return SpotifyProfile(user, p.s("name") ?: user, art(p.o("avatar")))
    }

    private fun track(o: JSONObject?, uid: String? = null, uri: String? = null, album: String? = null, cover: String? = null): SpotifyTrack? {
        val id = (o.s("uri") ?: uri)?.takeIf { it.startsWith("spotify:track:") } ?: return null
        return SpotifyTrack(
            id = id.substringAfterLast(':'),
            title = o.s("name") ?: return null,
            artists = artists(o),
            album = o.o("albumOfTrack").s("name") ?: album,
            durationMs = (o.o("trackDuration") ?: o.o("duration"))?.optLong("totalMilliseconds") ?: 0,
            art = art(o.o("albumOfTrack", "coverArt")) ?: cover,
            explicit = o.o("contentRating").s("label") == "EXPLICIT",
            uid = uid,
        )
    }

    private fun playlistOf(o: JSONObject?, me: String?): SpotifyPlaylist? {
        val uri = o.s("uri")?.takeIf { it.startsWith("spotify:playlist:") } ?: return null
        val owner = o.o("ownerV2", "data")
        return SpotifyPlaylist(
            uri, o.s("name") ?: return null, owner.s("name"), art(o.o("images").list("items").firstOrNull()),
            editable = o.o("currentUserCapabilities")?.optBoolean("canEditItems") ?: false,
            owned = me != null && (owner.s("username") == me || owner.s("uri") == "spotify:user:$me"),
            format = o.s("format"),
        )
    }

    private fun albumOf(o: JSONObject?): SpotifyAlbum? {
        val uri = o.s("uri")?.takeIf { it.startsWith("spotify:album:") } ?: return null
        return SpotifyAlbum(uri, o.s("name") ?: return null, artists(o), art(o.o("coverArt")))
    }

    /** Playlists on this library page, how many entries it had, and how many there are in all. */
    fun library(data: JSONObject, me: String?): Triple<List<SpotifyPlaylist>, Int, Int> {
        val page = data.o("me", "libraryV3") ?: throw SpotifyError(502, "Spotify didn't send the library")
        val items = page.list("items")
        return Triple(items.mapNotNull { playlistOf(it.o("item", "data"), me) }, items.size, page.optInt("totalCount"))
    }

    private fun next(offset: Int, got: Int, total: Int) = (offset + got).takeIf { got > 0 && it < total }

    fun playlist(data: JSONObject, offset: Int, me: String?): SpotifyPage {
        val p = data.o("playlistV2")
        if (p.s("__typename") != "Playlist") throw SpotifyError(404, "Spotify can't open this playlist")
        val items = p.o("content").list("items")
        val info = playlistOf(p, me)
        val total = p.o("content")?.optInt("totalCount", offset + items.size) ?: items.size
        // A Blend's or shared playlist's members, or else the owner; your own only once others joined.
        val people = p.o("members").list("items").mapNotNull { it.o("user", "data") }.ifEmpty { listOfNotNull(p.o("ownerV2", "data")) }
        val byline = people.takeIf { it.isNotEmpty() && (info?.owned != true || info.isBlend || people.size > 1) }?.let { list ->
            val first = list[0].s("name") ?: list[0].s("username") ?: "Spotify"
            com.ruskcoder.wavemusic.data.innertube.Byline(
                if (list.size > 1) "$first and ${list.size - 1} more" else first,
                list.take(3).map { art(it.o("avatar")) },
            )
        }
        return SpotifyPage(
            p.s("name").orEmpty(), info?.owner, info?.art,
            items.mapNotNull { track(it.o("itemV2", "data"), it.s("uid")) },
            next(offset, items.size, total), total, info?.editable == true, info?.owned == true, byline,
        )
    }

    fun liked(data: JSONObject, offset: Int): SpotifyPage {
        val page = data.o("me", "library", "tracks") ?: throw SpotifyError(502, "Spotify didn't send your Liked Songs")
        val items = page.list("items")
        // The URI sits beside the track's details rather than in them.
        val tracks = items.mapNotNull { track(it.o("track", "data"), uri = it.o("track").s("_uri")) }
        val total = page.optInt("totalCount")
        return SpotifyPage("Liked Songs", null, tracks.firstOrNull()?.art, tracks, next(offset, items.size, total), total, editable = false, owned = false)
    }

    fun album(data: JSONObject, offset: Int): SpotifyPage {
        val a = data.o("albumUnion") ?: throw SpotifyError(404, "Spotify can't open this album")
        val cover = art(a.o("coverArt"))
        val title = a.s("name").orEmpty()
        val items = a.o("tracksV2").list("items")
        val total = a.o("tracksV2")?.optInt("totalCount") ?: 0
        return SpotifyPage(
            title, artists(a).joinToString(", "), cover,
            items.mapNotNull { track(it.o("track"), album = title, cover = cover) },
            next(offset, items.size, total), total, editable = false, owned = false,
            byline = artists(a).takeIf { it.isNotEmpty() }?.let { com.ruskcoder.wavemusic.data.innertube.Byline(it.joinToString(", "), emptyList()) },
        )
    }

    fun search(data: JSONObject): SpotifyResults {
        val r = data.o("searchV2")
        return SpotifyResults(
            r.o("tracksV2").list("items").mapNotNull { track(it.o("item", "data")) }.distinctBy { it.id },
            r.o("playlists").list("items").mapNotNull { playlistOf(it.o("data"), null) }.distinctBy { it.uri },
            r.o("albumsV2").list("items").mapNotNull { albumOf(it.o("data")) }.distinctBy { it.uri },
        )
    }

    fun home(data: JSONObject, me: String?): List<SpotifyShelf> =
        data.o("home", "sectionContainer", "sections").list("items").mapNotNull { s ->
            val title = s.o("data", "title").s("transformedLabel") ?: return@mapNotNull null
            val entries = s.o("sectionItems").list("items").mapNotNull { it.o("content", "data") }
            SpotifyShelf(title, entries.mapNotNull { playlistOf(it, me) }.distinctBy { it.uri }, entries.mapNotNull(::albumOf).distinctBy { it.uri })
                .takeIf { it.playlists.isNotEmpty() || it.albums.isNotEmpty() }
        }

    fun blend(id: String, o: JSONObject) = BlendInvite(
        id, o.s("title") ?: "Blend invitation", o.s("subtitle"),
        canJoin = o.s("page_type")?.startsWith("READY_TO_JOIN") == true, playlistUri = o.s("playlist_uri"),
    )
}
