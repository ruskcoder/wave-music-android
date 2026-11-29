package com.ruskcoder.wavemusic.data

import com.ruskcoder.wavemusic.data.innertube.PlaylistPage
import java.util.concurrent.ConcurrentHashMap

/**
 * YouTube Music playlists opened this session, by id and params, so reopening one shows it
 * straight away. Adding or removing songs edits the copy here too, so the change shows the next
 * time the playlist opens instead of only after the fresh page arrives.
 */
object PlaylistPageCache {
    private val pages = ConcurrentHashMap<String, PlaylistPage>()

    private fun key(id: String, params: String?) = "${id.removePrefix("VL")}|$params"

    operator fun get(id: String, params: String?): PlaylistPage? = pages[key(id, params)]

    operator fun set(id: String, params: String?, page: PlaylistPage) {
        pages[key(id, params)] = page
    }

    /** Only the playlist itself: "See all" lists (with params) aren't ones you add songs to. */
    private fun edit(id: String, change: (PlaylistPage) -> PlaylistPage) {
        pages.computeIfPresent(key(id, null)) { _, page -> change(page) }
    }

    /**
     * [songs] were added to the end of playlist [id]. [added] is what YouTube reported adding
     * (videoId to setVideoId), or null when it didn't say, in which case every song not already
     * there is taken as added.
     */
    fun added(id: String, songs: List<Song>, added: Map<String, String?>?) = edit(id) { page ->
        val have = page.songs.map { it.videoId }.toHashSet()
        val new = if (added == null) {
            songs.filter { have.add(it.videoId) }
        } else {
            songs.filter { it.videoId in added }.map { it.copy(setVideoId = added[it.videoId] ?: it.setVideoId) }
        }
        if (new.isEmpty()) return@edit page
        // Only part of a long playlist is loaded: the songs belong after the parts not loaded yet,
        // where scrolling down fetches them, so only the count changes here.
        page.copy(
            songs = if (page.continuation == null) page.songs + new else page.songs,
            stats = page.stats?.let { adjustCount(it, new.size) },
        )
    }

    /** The copy of [videoId] at [setVideoId] was removed from playlist [id]. */
    fun removed(id: String, videoId: String, setVideoId: String) = edit(id) { page ->
        val left = page.songs.filterNot { it.videoId == videoId && it.setVideoId == setVideoId }
        if (left.size == page.songs.size && page.continuation == null) return@edit page
        page.copy(songs = left, stats = page.stats?.let { adjustCount(it, -1) })
    }

    /** "24 songs • 1 hour" with the count moved by [by]. */
    private fun adjustCount(stats: String, by: Int): String =
        Regex("""([\d,]+)(\s+)(tracks?|songs?|videos?|episodes?)""", RegexOption.IGNORE_CASE).replace(stats) { m ->
            val n = m.groupValues[1].replace(",", "").toIntOrNull() ?: return@replace m.value
            val count = (n + by).coerceAtLeast(0)
            val unit = m.groupValues[3].trimEnd('s', 'S')
            val number = if (',' in m.groupValues[1]) String.format(java.util.Locale.US, "%,d", count) else count.toString()
            number + m.groupValues[2] + if (count == 1) unit else unit + "s"
        }
}
