package dev.wave.music.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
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
    /** [source] is the provider that found them, for showing credit and switching later. */
    data class Synced(val lines: List<LyricLine>, val source: LyricsProvider? = null, val wordSynced: Boolean = false) : LyricsResult
    data class Plain(val lines: List<LyricLine>, val source: LyricsProvider? = null) : LyricsResult
    data object NotFound : LyricsResult
}

/** Where lyrics can come from. Tried in the order set on the Lyrics settings page. */
enum class LyricsProvider(val label: String, val detail: String) {
    LrcLib("LRCLIB", "Community lyrics, mostly synced to the music"),
    BetterLyrics("BetterLyrics", "Lyrics timed word by word, where it has them"),
    KuGou("KuGou", "Large catalogue of synced lyrics, strong for Asian music"),
    YouTubeMusic("YouTube Music", "The lyrics YouTube Music shows, as plain text"),
}

/** One set of lyrics a search turned up, and where from. */
data class LyricsHit(val provider: LyricsProvider, val result: LyricsResult)

/**
 * Lyrics from several providers (LRCLIB, KuGou, YouTube Music), tried in the order and with the
 * on/off choices from [settings]. With "prefer synced" on, every provider is asked for synced
 * lyrics before plain ones are accepted.
 *
 * YouTube titles and channel names are noisy ("Song (Official Video)", "Artist - Topic"), so the
 * query is cleaned first. Results are cached in memory per video ID, and per provider so a later
 * provider switcher can show each one without asking again.
 */
class LyricsRepository(
    private val client: OkHttpClient,
    private val ytm: () -> dev.wave.music.data.innertube.YouTubeMusic,
    private val settings: () -> SpeedSettings,
    /** Where each song's lyrics are kept on the phone, so they show offline and load at once. */
    private val diskDir: java.io.File? = null,
) {

    private val cache = HashMap<String, LyricsResult>()
    private val perProvider = HashMap<Pair<String, LyricsProvider>, LyricsResult>()

    suspend fun lyricsFor(videoId: String, rawTitle: String, rawArtist: String, durationMs: Long): LyricsResult {
        synchronized(cache) { cache[videoId] }?.let { return it }
        withContext(Dispatchers.IO) { diskRead(videoId) }?.let { saved ->
            synchronized(cache) { cache[videoId] = saved }
            return saved
        }
        return fetchAndSave(videoId, rawTitle, rawArtist, durationMs).also { r ->
            if (synchronized(cache) { cache[videoId] } === r) withContext(Dispatchers.IO) { diskWrite(videoId, r) }
        }
    }

    /** The provider chain itself; cached in memory when any provider answered. */
    private suspend fun fetchAndSave(videoId: String, rawTitle: String, rawArtist: String, durationMs: Long): LyricsResult {
        val s = settings()
        val order = s.lyricsProviders.filter { it.enabled }.map { it.provider }
        if (order.isEmpty()) return LyricsResult.NotFound
        var plain: LyricsResult? = null
        var anyAnswered = false
        for (provider in order) {
            val result = fromProvider(provider, videoId, rawTitle, rawArtist, durationMs) ?: continue
            anyAnswered = true
            when (result) {
                is LyricsResult.Synced -> return result.also { synchronized(cache) { cache[videoId] = it } }
                is LyricsResult.Plain -> {
                    if (!s.preferSyncedLyrics) return result.also { synchronized(cache) { cache[videoId] = it } }
                    if (plain == null) plain = result
                }
                LyricsResult.NotFound -> Unit
            }
        }
        // When no provider could be reached, nothing is cached, so it retries next time.
        if (!anyAnswered) return LyricsResult.NotFound
        val final = plain ?: LyricsResult.NotFound
        synchronized(cache) { cache[videoId] = final }
        return final
    }

    /**
     * Forgets cached results after the provider settings change. Lyrics saved on the phone are
     * kept (they still work offline); songs that had none are asked again.
     */
    fun clearCache() {
        synchronized(cache) { cache.clear() }
        diskDir?.listFiles()?.forEach { f ->
            if (runCatching { JSONObject(f.readText()).optString("kind") == "" }.getOrDefault(true)) f.delete()
        }
    }

    // ---- Saved on the phone ------------------------------------------------------------------

    private fun diskFile(videoId: String): java.io.File? =
        diskDir?.let { java.io.File(it, videoId.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json") }

    /** The saved lyrics; a saved "none found" counts for a week, then the song is asked again. */
    private fun diskRead(videoId: String): LyricsResult? {
        val f = diskFile(videoId)?.takeIf { it.isFile } ?: return null
        return runCatching {
            val o = JSONObject(f.readText())
            val kind = LyricsKind.entries.firstOrNull { it.name == o.optString("kind") }
            if (kind == null) {
                if (System.currentTimeMillis() - o.optLong("at") > NOT_FOUND_TTL_MS) return null
                return LyricsResult.NotFound
            }
            val source = LyricsProvider.entries.firstOrNull { it.name == o.optString("source") }
            val parsed = LyricsEditStore.parseEditedText(o.optString("text"), source)
            when {
                parsed is LyricsResult.Synced && kind == LyricsKind.WordSynced -> parsed.copy(wordSynced = true)
                parsed is LyricsResult.Synced && kind == LyricsKind.Plain -> LyricsResult.Plain(parsed.lines.map { LyricLine(null, it.text) }, source)
                else -> parsed
            }
        }.getOrNull()
    }

    private fun diskWrite(videoId: String, result: LyricsResult) {
        val f = diskFile(videoId) ?: return
        runCatching {
            f.parentFile?.mkdirs()
            val source = when (result) {
                is LyricsResult.Synced -> result.source
                is LyricsResult.Plain -> result.source
                LyricsResult.NotFound -> null
            }
            val o = JSONObject()
                .put("kind", result.kind?.name ?: "")
                .put("source", source?.name)
                .put("text", LyricsEditStore.toEditableText(result))
                .put("at", System.currentTimeMillis())
            val tmp = java.io.File(f.parentFile, f.name + ".tmp")
            tmp.writeText(o.toString())
            tmp.renameTo(f)
        }
    }

    /** One provider's answer; null when it couldn't be reached (not cached, so it's asked again). */
    suspend fun fromProvider(provider: LyricsProvider, videoId: String, rawTitle: String, rawArtist: String, durationMs: Long): LyricsResult? {
        val key = videoId to provider
        synchronized(perProvider) { perProvider[key] }?.let { return it }
        val result = withContext(Dispatchers.IO) {
            runCatching {
                when (provider) {
                    LyricsProvider.LrcLib -> lookup(rawTitle, rawArtist, durationMs)
                    LyricsProvider.KuGou -> kugou(rawTitle, rawArtist, durationMs)
                    LyricsProvider.BetterLyrics -> cleanQuery(rawTitle, rawArtist).let { (t, a) -> betterLyrics(t, a, durationMs) } ?: LyricsResult.NotFound
                    LyricsProvider.YouTubeMusic -> youTubeMusic(videoId)
                }
            }.onFailure { android.util.Log.w("WaveLyrics", "${provider.label} failed for $videoId: ${it.message}") }.getOrNull()
        }?.withSource(provider) ?: return null
        synchronized(perProvider) { perProvider[key] = result }
        return result
    }

    /**
     * Asks every provider (on or off in settings) for every match to [title] by [artist], for the
     * lyrics search. Each hit is passed to [onHit] as it arrives; providers run side by side.
     */
    suspend fun search(videoId: String, title: String, artist: String, durationMs: Long, onHit: (LyricsHit) -> Unit) {
        kotlinx.coroutines.coroutineScope {
            LyricsProvider.entries.forEach { provider ->
                launch(Dispatchers.IO) {
                    val found = runCatching {
                        when (provider) {
                            LyricsProvider.LrcLib -> lrclibAll(title, artist, durationMs)
                            LyricsProvider.BetterLyrics -> listOfNotNull(betterLyrics(title, artist, durationMs))
                            LyricsProvider.KuGou -> kugouAll(title, artist, durationMs, limit = 4)
                            LyricsProvider.YouTubeMusic -> listOf(youTubeMusic(videoId))
                        }
                    }.onFailure { android.util.Log.w("WaveLyrics", "${provider.label} search failed: ${it.message}") }.getOrDefault(emptyList())
                    found.filter { it !is LyricsResult.NotFound }
                        .distinctBy { it.lines.joinToString("\n") { l -> l.text }.lowercase() }
                        .forEach { onHit(LyricsHit(provider, it.withSource(provider))) }
                }
            }
        }
    }

    /**
     * Fetches the song's lyrics again, skipping the cache: from [provider] when given (the one
     * showing now), else through the usual provider order.
     */
    suspend fun refetch(videoId: String, provider: LyricsProvider?, rawTitle: String, rawArtist: String, durationMs: Long): LyricsResult {
        synchronized(cache) { cache.remove(videoId) }
        synchronized(perProvider) { perProvider.keys.removeAll { it.first == videoId } }
        diskFile(videoId)?.delete()
        val result = if (provider != null) {
            fromProvider(provider, videoId, rawTitle, rawArtist, durationMs) ?: error("Couldn't reach ${provider.label}")
        } else {
            lyricsFor(videoId, rawTitle, rawArtist, durationMs)
        }
        withContext(Dispatchers.IO) { diskWrite(videoId, result) }
        return result
    }

    private fun LyricsResult.withSource(p: LyricsProvider): LyricsResult = when (this) {
        is LyricsResult.Synced -> copy(source = p)
        is LyricsResult.Plain -> copy(source = p)
        LyricsResult.NotFound -> this
    }

    // ---- YouTube Music -----------------------------------------------------------------------

    private suspend fun youTubeMusic(videoId: String): LyricsResult {
        val text = ytm().lyrics(videoId) ?: return LyricsResult.NotFound
        val lines = text.lines().map { LyricLine(null, it.trim()) }
        return if (lines.any { it.text.isNotBlank() }) LyricsResult.Plain(lines) else LyricsResult.NotFound
    }

    // ---- KuGou -------------------------------------------------------------------------------

    /** Searches KuGou's lyric index by "artist - title" and length, then downloads the best LRC. */
    private fun kugou(rawTitle: String, rawArtist: String, durationMs: Long): LyricsResult {
        val (title, artist) = cleanQuery(rawTitle, rawArtist)
        return kugouAll(title, artist, durationMs, limit = 1).firstOrNull() ?: LyricsResult.NotFound
    }

    /** Up to [limit] of KuGou's matches, closest in length first. */
    private fun kugouAll(title: String, artist: String, durationMs: Long, limit: Int): List<LyricsResult> {
        val keyword = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" - ")
        val search = "https://lyrics.kugou.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("ver", "1")
            .addQueryParameter("man", "yes")
            .addQueryParameter("client", "pc")
            .addQueryParameter("keyword", keyword)
            .apply { if (durationMs > 0) addQueryParameter("duration", durationMs.toString()) }
            .build()
        val candidates = fetchObject(search)?.optJSONArray("candidates") ?: return emptyList()
        return (0 until candidates.length()).map { candidates.getJSONObject(it) }
            .filter { durationMs <= 0 || abs(it.optLong("duration") - durationMs) <= 8_000 }
            .sortedBy { abs(it.optLong("duration") - durationMs) }
            .take(limit)
            .mapNotNull { runCatching { kugouDownload(it) }.getOrNull() }
    }

    private fun kugouDownload(best: JSONObject): LyricsResult? {
        val download = "https://lyrics.kugou.com/download".toHttpUrl().newBuilder()
            .addQueryParameter("fmt", "lrc")
            .addQueryParameter("charset", "utf8")
            .addQueryParameter("client", "pc")
            .addQueryParameter("ver", "1")
            .addQueryParameter("id", best.optString("id"))
            .addQueryParameter("accesskey", best.optString("accesskey"))
            .build()
        val content = fetchObject(download)?.optString("content")?.takeIf { it.isNotBlank() } ?: return null
        val lrc = String(android.util.Base64.decode(content, android.util.Base64.DEFAULT), Charsets.UTF_8)
        // KuGou opens with credit lines ("Title - Artist", writer, composer) at time zero.
        val lines = parseLrc(lrc).filterNot { line ->
            line.timeMs == 0L && (line.text.contains(" - ") || CREDIT.containsMatchIn(line.text))
        }
        return if (lines.isNotEmpty()) LyricsResult.Synced(lines) else null
    }

    // ---- BetterLyrics ------------------------------------------------------------------------

    /**
     * BetterLyrics' lyrics API: TTML, with each line timed and, for many songs, each word too.
     * Null when it has nothing for the song.
     */
    private fun betterLyrics(title: String, artist: String, durationMs: Long): LyricsResult? {
        val url = "https://lyrics-api.boidu.dev/getLyrics".toHttpUrl().newBuilder()
            .addQueryParameter("s", title)
            .addQueryParameter("a", artist)
            .apply { if (durationMs > 0) addQueryParameter("d", (durationMs / 1000).toString()) }
            .build()
        val body = fetch(url)?.trim() ?: return null
        val ttml = if (body.startsWith("<")) body else runCatching { JSONObject(body).optString("ttml") }.getOrNull()
        if (ttml.isNullOrBlank()) return null
        return parseTtml(ttml)
    }

    // ---- LRCLIB ------------------------------------------------------------------------------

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

    /** Every LRCLIB match for the title and artist, closest in length first. */
    private fun lrclibAll(title: String, artist: String, durationMs: Long): List<LyricsResult> {
        val durationSec = durationMs / 1000
        val urls = listOfNotNull(
            if (artist.isNotBlank()) BASE.newBuilder().addPathSegments("api/search").addQueryParameter("track_name", title).addQueryParameter("artist_name", artist).build() else null,
            BASE.newBuilder().addPathSegments("api/search").addQueryParameter("q", "$title $artist".trim()).build(),
        )
        val seen = HashSet<Long>()
        return urls.flatMap { url ->
            val array = fetchArray(url) ?: return@flatMap emptyList<JSONObject>()
            (0 until array.length()).map { array.getJSONObject(it) }
        }
            .filter { !it.optBoolean("instrumental") && seen.add(it.optLong("id")) }
            .sortedBy { if (durationSec > 0) abs(it.optDouble("duration", 0.0) - durationSec) else 0.0 }
            .take(8)
            .mapNotNull { toResult(it) }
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
            if (!response.isSuccessful) error("${url.host} ${response.code}")
            return response.body?.string()
        }
    }

    companion object {
        private val BASE = "https://lrclib.net".toHttpUrl()
        private const val USER_AGENT = "Wave Music (Android)"

        private val TIMESTAMP = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")

        private val TTML_P = Regex("""<p\b([^>]*)>(.*?)</p>""", RegexOption.DOT_MATCHES_ALL)
        private val TTML_SPAN = Regex("""<span\b([^>]*)>(.*?)</span>""", RegexOption.DOT_MATCHES_ALL)
        private val TTML_BEGIN = Regex("""\bbegin="([^"]+)"""")
        private val TAG = Regex("<[^>]+>")

        /** TTML lyrics: a timed line per <p>, word-synced when its <span>s carry times too. */
        fun parseTtml(ttml: String): LyricsResult? {
            var words = false
            val lines = TTML_P.findAll(ttml).mapNotNull { m ->
                val begin = TTML_BEGIN.find(m.groupValues[1])?.groupValues?.get(1)?.let(::ttmlTime) ?: return@mapNotNull null
                val inner = m.groupValues[2]
                if (TTML_SPAN.findAll(inner).any { TTML_BEGIN.containsMatchIn(it.groupValues[1]) }) words = true
                // Background vocals and translations come as extra spans with a role; keep the main text.
                val text = unescape(inner.replace(Regex("""<span[^>]*ttm:role="x-(bg|translation)"[^>]*>.*?</span>""", RegexOption.DOT_MATCHES_ALL), "").replace(TAG, ""))
                    .replace(Regex("\\s+"), " ").trim()
                LyricLine(begin, text)
            }.toList()
            if (lines.isEmpty()) return null
            return LyricsResult.Synced(lines.sortedBy { it.timeMs }, wordSynced = words)
        }

        /** "12.345", "00:12.345", "1:02:03.4" or "12.3s", in ms. */
        private fun ttmlTime(raw: String): Long? {
            val t = raw.trim().removeSuffix("s")
            val parts = t.split(":")
            return runCatching {
                val seconds = parts.last().toDouble()
                val minutes = parts.getOrNull(parts.size - 2)?.toLong() ?: 0L
                val hours = parts.getOrNull(parts.size - 3)?.toLong() ?: 0L
                ((hours * 3600 + minutes * 60) * 1000 + (seconds * 1000).toLong())
            }.getOrNull()
        }

        private fun unescape(s: String): String = s
            .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'")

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

        private const val NOT_FOUND_TTL_MS = 7L * 24 * 3600 * 1000

        private val CREDIT = Regex("^(作词|作曲|编曲|词|曲|Lyrics|Composer|Written)\\s*[:：]", RegexOption.IGNORE_CASE)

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
