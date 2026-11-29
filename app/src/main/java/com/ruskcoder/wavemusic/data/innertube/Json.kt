package com.ruskcoder.wavemusic.data.innertube

import org.json.JSONArray
import org.json.JSONObject

/*
 * Small helpers for walking InnerTube's deeply nested JSON without a schema. Every lookup is
 * null-safe: YouTube Music changes shapes often, so a missing piece drops that one field or item
 * instead of failing the page.
 */

/** Follows object keys; returns null as soon as one is missing. */
internal fun JSONObject?.o(vararg path: String): JSONObject? {
    var cur: JSONObject? = this
    for (key in path) cur = cur?.optJSONObject(key) ?: return null
    return cur
}

internal fun JSONObject?.arr(key: String): List<JSONObject> {
    val a = this?.optJSONArray(key) ?: return emptyList()
    return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
}

internal fun JSONObject?.str(key: String): String? =
    this?.optString(key)?.takeIf { it.isNotEmpty() && it != "null" }

/** The text of a `{runs:[...]}` or `{simpleText:...}` object. */
internal fun JSONObject?.text(): String? {
    if (this == null) return null
    str("simpleText")?.let { return it }
    val runs = arr("runs")
    if (runs.isEmpty()) return null
    return runs.joinToString("") { it.optString("text") }
}

internal fun JSONObject?.runs(): List<JSONObject> = this.arr("runs")

/** Every value stored under [key], at any depth, in document order. */
internal fun findAll(root: Any?, key: String, out: MutableList<JSONObject> = ArrayList()): List<JSONObject> {
    when (root) {
        is JSONObject -> {
            val names = root.keys()
            while (names.hasNext()) {
                val k = names.next()
                val v = root.opt(k)
                if (k == key && v is JSONObject) out.add(v)
                findAll(v, key, out)
            }
        }
        is JSONArray -> for (i in 0 until root.length()) findAll(root.opt(i), key, out)
    }
    return out
}

internal fun findFirst(root: Any?, key: String): JSONObject? {
    when (root) {
        is JSONObject -> {
            root.optJSONObject(key)?.let { return it }
            val names = root.keys()
            while (names.hasNext()) findFirst(root.opt(names.next()), key)?.let { return it }
        }
        is JSONArray -> for (i in 0 until root.length()) findFirst(root.opt(i), key)?.let { return it }
    }
    return null
}

/** The largest thumbnail URL anywhere under [root]. */
internal fun bestThumbnail(root: JSONObject?): String? {
    val last = findThumbArray(root) ?: return null
    return last.optString("url").takeIf { it.isNotEmpty() }?.let(::fixUrl)
}

/** `thumbnails` is an array, so findFirst (objects only) can't return it; this finds its last entry. */
private fun findThumbArray(root: Any?): JSONObject? {
    when (root) {
        is JSONObject -> {
            root.optJSONArray("thumbnails")?.let { a -> if (a.length() > 0) return a.optJSONObject(a.length() - 1) }
            val names = root.keys()
            while (names.hasNext()) findThumbArray(root.opt(names.next()))?.let { return it }
        }
        is JSONArray -> for (i in 0 until root.length()) findThumbArray(root.opt(i))?.let { return it }
    }
    return null
}

private fun fixUrl(url: String): String = if (url.startsWith("//")) "https:$url" else url

/** The page type of a browse endpoint, e.g. MUSIC_PAGE_TYPE_ALBUM. */
internal fun JSONObject?.pageType(): String? =
    this.o("browseEndpointContextSupportedConfigs", "browseEndpointContextMusicConfig").str("pageType")
