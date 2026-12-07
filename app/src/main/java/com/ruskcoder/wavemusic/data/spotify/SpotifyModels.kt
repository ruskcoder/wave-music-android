package com.ruskcoder.wavemusic.data.spotify

import com.ruskcoder.wavemusic.data.ArtistRef
import com.ruskcoder.wavemusic.data.Song
import com.ruskcoder.wavemusic.data.innertube.AlbumItem
import com.ruskcoder.wavemusic.data.innertube.PlaylistItem

/** A Spotify track. [uid] is its entry inside a playlist, needed to remove that entry. */
data class SpotifyTrack(
    val id: String,
    val title: String,
    val artists: List<String>,
    val album: String?,
    val durationMs: Long,
    val art: String?,
    val explicit: Boolean,
    val uid: String? = null,
) {
    val uri get() = "spotify:track:$id"

    /** For drawing a row only: its ID isn't a YouTube one, so it must never reach the player. */
    fun asRow() = Song(
        uri, title, artists.joinToString(", "), (durationMs / 1000).toInt(), art,
        artists.map { ArtistRef(null, it) }, explicit = explicit,
    )
}

data class SpotifyPlaylist(
    val uri: String,
    val name: String,
    val owner: String?,
    val art: String?,
    /** Songs can be added and removed (owned or collaborative). */
    val editable: Boolean,
    val owned: Boolean,
    val format: String? = null,
    /** How many songs, from the account's playlist list; null until it's loaded. */
    val count: Int? = null,
    /** Who made it as the playlist page says it ("Sam and 2 more" for a Blend); null until loaded. */
    val people: String? = null,
) {
    val isBlend get() = format?.contains("blend", ignoreCase = true) == true

    /** "Sam and 2 more • 50 songs": who made it (not for your own) and how many songs. */
    val subtitle: String get() {
        val who = people ?: if (isBlend) "Blend" else owner
        val songs = count?.let { "$it ${if (it == 1) "song" else "songs"}" }
        return listOfNotNull(who.takeUnless { owned && !isBlend && people == null }, songs).joinToString(" • ").ifEmpty { "Playlist" }
    }

    /** As a card or row; its "spotify:" ID is what sends it to the Spotify page when opened. */
    fun asItem() = PlaylistItem(uri, name, subtitle, art)
}

data class SpotifyPage(
    val title: String,
    val subtitle: String?,
    val art: String?,
    val tracks: List<SpotifyTrack>,
    /** Where the next page starts; null on the last one. */
    val nextOffset: Int?,
    val total: Int,
    val editable: Boolean,
    val owned: Boolean,
    /** Who made it; null for the user's own. A Blend lists its members. */
    val byline: com.ruskcoder.wavemusic.data.innertube.Byline? = null,
)

data class SpotifyAlbum(val uri: String, val title: String, val artists: List<String>, val art: String?) {
    fun asItem() = AlbumItem(uri, title, artists.map { ArtistRef(null, it) }, null, "Album", art, subtitle = artists.joinToString(", "))
}

data class SpotifyShelf(val title: String, val playlists: List<SpotifyPlaylist>, val albums: List<SpotifyAlbum>)
data class SpotifyResults(val tracks: List<SpotifyTrack>, val playlists: List<SpotifyPlaylist>, val albums: List<SpotifyAlbum>)
data class SpotifyProfile(val username: String, val name: String, val photo: String?)
data class BlendInvite(val id: String, val title: String, val subtitle: String?, val canJoin: Boolean, val playlistUri: String?)

/** The session is gone: the user has to sign in again. */
class SpotifySignedOut : java.io.IOException("Sign in to Spotify again in Settings")

/** Spotify answered with an error; [code] is its HTTP status. */
class SpotifyError(val code: Int, message: String) : java.io.IOException(message)

const val LIKED_URI = "spotify:collection:tracks"

/**
 * Queued Spotify songs carry their track URI as their ID until the player finds them on YouTube,
 * so the player can show them straight away from Spotify's own title and art.
 */
const val SPOTIFY_STUB = "spotify:track:"
