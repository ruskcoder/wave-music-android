package dev.wave.music.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/** One lyric line. [timeMs] is null for plain (unsynced) lyrics. */
data class LyricLine(val timeMs: Long?, val text: String)

sealed interface LyricsResult {
    data class Synced(val lines: List<LyricLine>) : LyricsResult
    data class Plain(val lines: List<LyricLine>) : LyricsResult
    data object NotFound : LyricsResult
}

/**
 * Lyrics from LRCLIB (lrclib.net): free, no key, synced LRC where available.
 *
 * YouTube titles and channel names are noisy ("Song (Official Video)", "Artist - Topic"), so the
 * query is cleaned first, then tried as an exact match by duration, then as a search.
 * Results are cached in memory per video ID.
 */
class LyricsRepository(private val client: OkHttpClient) {

    private val cache = HashMap<String, LyricsResult>()

    suspend fun lyricsFor(videoId: String, rawTitle: String, rawArtist: String, durationMs: Long): LyricsResult {
        synchronized(cache) { cache[videoId] }?.let { return it }
        val result = withContext(Dispatchers.IO) {
            runCatching { lookup(rawTitle, rawArtist, durationMs) }.getOrNull()
        } ?: return LyricsResult.NotFound // Network failure: don't cache, so it retries next time.
        synchronized(cache) { cache[videoId] = result }
        return result
    }

    private fun lookup(rawTitle: String, rawArtist: String, durationMs: Long): LyricsResult {
        val (title, artist) = cleanQuery(rawTitle, rawArtist)
        val durationSec = durationMs / 1000

        // 1. Exact match (LRCLIB allows a couple of seconds of duration slack).
        if (durationSec > 0 && artist.isNotBlank()) {
            val url = BASE.newBuilder()
                .addPathSegments("api/get")
                .addQueryParameter("track_name", title)
                .addQueryParameter("artist_name", artist)
                .addQueryParameter("duration", durationSec.toString())
                .build()
            fetchObject(url)?.let { toResult(it) }?.let { return it }
        }

        // 2. Search by title and artist, then by title alone; best duration match wins.
        val searches = buildList {
            if (artist.isNotBlank()) {
                add(
                    BASE.newBuilder().addPathSegments("api/search")
                        .addQueryParameter("track_name", title)
                        .addQueryParameter("artist_name", artist)
                        .build(),
                )
            }
            add(BASE.newBuilder().addPathSegments("api/search").addQueryParameter("q", "$title $artist".trim()).build())
            add(BASE.newBuilder().addPathSegments("api/search").addQueryParameter("track_name", title).build())
        }
        for (url in searches) {
            val array = fetchArray(url) ?: continue
            val candidates = (0 until array.length()).map { array.getJSONObject(it) }
                .filter { !it.optBoolean("instrumental") }
                .filter { durationSec <= 0 || abs(it.optDouble("duration", 0.0) - durationSec) <= 8 }
                .sortedWith(
                    compareByDescending<JSONObject> { !it.optString("syncedLyrics").isNullOrBlank() && it.optString("syncedLyrics") != "null" }
                        .thenBy { abs(it.optDouble("duration", 0.0) - durationSec) },
                )
            candidates.firstNotNullOfOrNull { toResult(it) }?.let { return it }
        }
        return LyricsResult.NotFound
    }

    private fun toResult(json: JSONObject): LyricsResult? {
        val synced = json.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
        if (synced != null) {
            val lines = parseLrc(synced)
            if (lines.isNotEmpty()) return LyricsResult.Synced(lines)
        }
        val plain = json.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
        if (plain != null) {
            return LyricsResult.Plain(plain.lines().map { LyricLine(null, it.trim()) })
        }
        return null
    }

    private fun fetchObject(url: HttpUrl): JSONObject? =
        fetch(url)?.let { runCatching { JSONObject(it) }.getOrNull() }

    private fun fetchArray(url: HttpUrl): JSONArray? =
        fetch(url)?.let { runCatching { JSONArray(it) }.getOrNull() }

    private fun fetch(url: HttpUrl): String? {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        client.newCall(request).execute().use { response ->
            if (response.code == 404) return null
            if (!response.isSuccessful) error("LRCLIB ${response.code}")
            return response.body?.string()
        }
    }

    companion object {
        private val BASE = "https://lrclib.net".toHttpUrl()
        private const val USER_AGENT = "Wave Music (Android)"

        private val TIMESTAMP = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")

        /** Parses LRC text. A line with several timestamps is repeated at each one. */
        fun parseLrc(lrc: String): List<LyricLine> =
            lrc.lines().flatMap { raw ->
                val stamps = TIMESTAMP.findAll(raw).toList()
                if (stamps.isEmpty()) return@flatMap emptyList()
                val text = raw.substring(stamps.last().range.last + 1).trim()
                stamps.map { m ->
                    val min = m.groupValues[1].toLong()
                    val sec = m.groupValues[2].toLong()
                    val fracRaw = m.groupValues[3]
                    val frac = when (fracRaw.length) {
                        0 -> 0L
                        1 -> fracRaw.toLong() * 100
                        2 -> fracRaw.toLong() * 10
                        else -> fracRaw.take(3).toLong()
                    }
                    LyricLine(min * 60_000 + sec * 1000 + frac, text)
                }
            }.sortedBy { it.timeMs }

        private val BRACKETS = Regex("""\s*[(\[【][^)\]】]*[)\]】]""")
        private val FEAT = Regex("""\s+(?:feat\.?|ft\.?|featuring)\s+.*$""", RegexOption.IGNORE_CASE)

        /** Strips YouTube noise. "Artist - Song (Official Video)" by "Label" becomes Song / Artist. */
        fun cleanQuery(rawTitle: String, rawArtist: String): Pair<String, String> {
            var title = rawTitle.replace(BRACKETS, "").trim()
            var artist = rawArtist
                .removeSuffix(" - Topic")
                .removeSuffix("VEVO")
                .trim()
            val dash = title.indexOf(" - ").takeIf { it > 0 } ?: title.indexOf(" – ").takeIf { it > 0 }
            if (dash != null) {
                artist = title.substring(0, dash).trim()
                title = title.substring(dash + 3).trim()
            }
            title = title.replace(FEAT, "").trim().trim('"', '\'', '“', '”')
            artist = artist.split(",", "&", " x ", " X ").first().replace(FEAT, "").trim()
            return title.ifBlank { rawTitle } to artist
        }
    }
}
