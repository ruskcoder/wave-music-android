package com.ruskcoder.wavemusic.data

import android.content.Context

/** How a list of songs is ordered. */
enum class SongSort(val label: String) {
    DateAdded("Date added"),
    Name("Name"),
    Artist("Artist"),
}

/**
 * A sort and its direction. For [SongSort.DateAdded], descending is newest first; for name and
 * artist, ascending is A to Z.
 */
data class SortOrder(val sort: SongSort, val descending: Boolean)

/**
 * Sorts songs given in date-added order. [newestFirst] says which way round [songs] already are
 * (a phone playlist is oldest first; YouTube's Liked songs, downloads and likes are newest first).
 */
fun <T> sortSongs(items: List<T>, order: SortOrder, newestFirst: Boolean, song: (T) -> Song): List<T> = when (order.sort) {
    SongSort.DateAdded -> if (order.descending == newestFirst) items else items.reversed()
    SongSort.Name -> items.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { song(it).title }).let { if (order.descending) it.reversed() else it }
    SongSort.Artist -> items.sortedWith(
        compareBy<T, String>(String.CASE_INSENSITIVE_ORDER) { song(it).artist }.thenBy(String.CASE_INSENSITIVE_ORDER) { song(it).title },
    ).let { if (order.descending) it.reversed() else it }
}

/** The sort picked for each list (by a key such as a playlist ID), kept between launches. */
class SortStore(context: Context) {
    private val prefs = context.getSharedPreferences("sort", Context.MODE_PRIVATE)

    fun get(key: String, default: SortOrder): SortOrder {
        val raw = prefs.getString(key, null) ?: return default
        val sort = SongSort.entries.firstOrNull { it.name == raw.substringBefore(":") } ?: return default
        return SortOrder(sort, raw.substringAfter(":", "0") == "1")
    }

    fun set(key: String, order: SortOrder) {
        prefs.edit().putString(key, "${order.sort.name}:${if (order.descending) 1 else 0}").apply()
    }
}
