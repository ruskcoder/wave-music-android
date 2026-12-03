package com.ruskcoder.wavemusic.data

/**
 * A song or video. [videoId] is the YouTube video it plays. [artist] is the display line;
 * [artists] and [album] carry IDs for "Go to artist / album" when the song came from YouTube Music.
 * [thumbnailUrl] is square album art when known; otherwise the video thumbnail is used.
 */
data class Song(
    val videoId: String,
    val title: String,
    val artist: String,
    val durationSec: Int,
    val thumbnailUrl: String? = null,
    val artists: List<ArtistRef> = emptyList(),
    val album: AlbumRef? = null,
    val isVideo: Boolean = false,
    /** YouTube Music's per-entry ID inside a playlist; needed to remove the entry again. */
    val setVideoId: String? = null,
    val explicit: Boolean = false,
)

data class ArtistRef(val id: String?, val name: String)
data class AlbumRef(val id: String, val name: String)

data class Playlist(
    val id: String,
    val name: String,
    val songs: List<Song>,
) {
    val totalSec: Int get() = songs.sumOf { it.durationSec }
}

/** "3h 1m 8s", "24m 5s". */
fun formatTotal(sec: Int): String {
    val h = sec / 3600
    val m = sec % 3600 / 60
    val s = sec % 60
    return if (h > 0) "${h}h ${m}m ${s}s" else "${m}m ${s}s"
}

/** "3:33". */
fun formatDuration(sec: Int): String = "%d:%02d".format(sec / 60, sec % 60)
