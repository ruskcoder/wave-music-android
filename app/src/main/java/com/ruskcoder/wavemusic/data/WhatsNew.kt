package com.ruskcoder.wavemusic.data

import android.content.Context
import org.json.JSONArray
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * One release in `assets/whats_new.json`, newest first in the file.
 *
 * [changes] maps an area of the app ("Playback", "Library") to what changed in it, in the order
 * they're written in the file.
 */
data class WhatsNewEntry(
    val version: String,
    /** ISO date, `yyyy-MM-dd`. */
    val date: String,
    val changes: List<Pair<String, List<String>>>,
) {
    /** What the seen marker stores: a date alone could repeat, a version alone could be reused. */
    val key: String get() = "$version@$date"

    val displayDate: String
        get() = runCatching { LocalDate.parse(date).format(DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.getDefault())) }.getOrDefault(date)

    /** "Playback: a, b · Library: c", cut short where it's shown. */
    val summary: String
        get() = changes.joinToString(" · ") { (area, items) -> "$area: ${items.joinToString(", ")}" }
}

object WhatsNew {
    @Volatile private var cached: List<WhatsNewEntry>? = null

    /** Every entry, newest first. Read from assets once, then held. */
    fun entries(context: Context): List<WhatsNewEntry> = cached ?: runCatching {
        val text = context.applicationContext.assets.open("whats_new.json").bufferedReader().use { it.readText() }
        val array = JSONArray(text)
        (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            val changes = o.optJSONObject("changes")
            // Android's JSONObject keeps keys in the order they were written.
            val areas = changes?.keys()?.asSequence()?.map { area ->
                val items = changes.optJSONArray(area) ?: JSONArray()
                area to (0 until items.length()).map { items.getString(it) }
            }?.toList().orEmpty()
            WhatsNewEntry(o.getString("version"), o.getString("date"), areas)
        }
    }.getOrDefault(emptyList()).also { cached = it }
}
