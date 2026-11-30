package com.ruskcoder.wavemusic.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/** One word (or syllable) of a word-synced line, sung from [startMs] to [endMs]. [text] keeps any space after it. */
data class LyricWord(val startMs: Long, val endMs: Long, val text: String)

/** One lyric line. [timeMs] is null for plain (unsynced) lyrics; [words] is set when it's timed word by word. */
data class LyricLine(val timeMs: Long?, val text: String, val words: List<LyricWord>? = null)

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
    private val ytm: () -> com.ruskcoder.wavemusic.data.innertube.YouTubeMusic,
    private val settings: () -> SpeedSettings,
    /** Where each song's lyrics are kept on the phone, so they show offline and load at once. */
    private val diskDir: java.io.File? = null,
) {

    private val cache = HashMap<String, LyricsResult>()
    private val perProvider = HashMap<Pair<String, LyricsProvider>, LyricsResult>()
    /**
     * Songs whose kept lyrics were picked while some provider couldn't be reached, so a better
     * kind (word sync) may still be out there. Asked again when the lyrics page opens.
     */
    private val partial = HashSet<String>()

    /** Lookups run here, not in the caller, so leaving the lyrics page doesn't throw one away. */
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    /** Lookups under way, so the lyrics page joins the one started when the song began playing. */
    private val inFlight = HashMap<String, kotlinx.coroutines.Deferred<LyricsResult>>()

    suspend fun lyricsFor(videoId: String, rawTitle: String, rawArtist: String, durationMs: Long): LyricsResult {
        synchronized(cache) { cache[videoId] }?.let { return it }
        return load(videoId, rawTitle, rawArtist, durationMs).await()
    }

    /**
     * Starts finding [videoId]'s lyrics in the background (when it starts playing), kept in memory
     * and on the phone, so the lyrics page shows them at once.
     */
    fun prefetch(videoId: String, rawTitle: String, rawArtist: String, durationMs: Long) {
        if (synchronized(cache) { cache.containsKey(videoId) }) {
            startUpgrade(videoId, rawTitle, rawArtist, durationMs)
            return
        }
        load(videoId, rawTitle, rawArtist, durationMs)
    }

    private fun load(videoId: String, rawTitle: String, rawArtist: String, durationMs: Long): kotlinx.coroutines.Deferred<LyricsResult> =
        synchronized(inFlight) {
            inFlight[videoId]?.takeIf { it.isActive }?.let { return it }
            val job = scope.async {
                try {
                    diskRead(videoId)?.let { saved ->
                        synchronized(cache) { cache[videoId] = saved }
                        // Saved lyrics show at once; a look for better ones runs behind them.
                        startUpgrade(videoId, rawTitle, rawArtist, durationMs)
                        return@async saved
                    }
                    fetchAndSave(videoId, rawTitle, rawArtist, durationMs).also { r ->
                        if (synchronized(cache) { cache[videoId] } === r) diskWrite(videoId, r, isPartial(videoId))
                    }
                } finally {
                    synchronized(inFlight) { inFlight.remove(videoId) }
                }
            }
            inFlight[videoId] = job
            job
        }

    /**
     * Asks every enabled provider at once and keeps the best: with "prefer synced" on, word sync
     * beats line sync beats plain, and the provider order only breaks ties; with it off, the first
     * provider (in order) with any lyrics wins. Cached in memory when any provider answered.
     */
    private suspend fun fetchAndSave(videoId: String, rawTitle: String, rawArtist: String, durationMs: Long, keep: Boolean = true): LyricsResult {
        val s = settings()
        val order = s.lyricsProviders.filter { it.enabled }.map { it.provider }
        if (order.isEmpty()) return LyricsResult.NotFound
        // Started in the repository's scope: ones not waited for still fill the per-provider cache.
        val asks = order.map { p -> scope.async { fromProvider(p, videoId, rawTitle, rawArtist, durationMs) } }
        var best: LyricsResult? = null
        var anyAnswered = false
        var anyMissed = false
        for (ask in asks) {
            val result = ask.await()
            if (result == null) {
                anyMissed = true
                continue
            }
            anyAnswered = true
            val kind = result.kind ?: continue
            if (!s.preferSyncedLyrics) {
                best = result
                break
            }
            if (best == null || kind.ordinal < best.kind!!.ordinal) best = result
            // Nothing beats word sync, and every provider above this one has already answered.
            if (kind == LyricsKind.WordSynced) break
        }
        // When no provider could be reached, nothing is cached, so it retries next time.
        if (!anyAnswered) return LyricsResult.NotFound
        val final = best ?: LyricsResult.NotFound
        // Word sync can't be beaten; anything less, picked while a provider was down, may be.
        val couldImprove = anyMissed && final.kind != LyricsKind.WordSynced
        synchronized(partial) { if (couldImprove) partial.add(videoId) else partial.remove(videoId) }
        if (keep) synchronized(cache) { cache[videoId] = final }
        return final
    }

    private fun isPartial(videoId: String) = synchronized(partial) { videoId in partial }

    /** Background looks for better lyrics, by video ID, so the lyrics page can wait on one. */
    private val upgrades = HashMap<String, kotlinx.coroutines.Deferred<LyricsResult?>>()

    /**
     * When [videoId]'s kept lyrics were picked while a provider couldn't be reached, asks the
     * providers again in the background. Better lyrics (word sync) replace the kept ones in memory
     * and on the phone; what's showing is never swapped for something worse. The user's own picks
     * and edits live elsewhere and aren't touched.
     */
    private fun startUpgrade(videoId: String, rawTitle: String, rawArtist: String, durationMs: Long) {
        if (!isPartial(videoId)) return
        synchronized(upgrades) {
            if (upgrades[videoId]?.isActive == true) return
            upgrades[videoId] = scope.async {
                try {
                    val old = synchronized(cache) { cache[videoId] } ?: return@async null
                    val fresh = fetchAndSave(videoId, rawTitle, rawArtist, durationMs, keep = false)
                    val oldRank = old.kind?.ordinal ?: Int.MAX_VALUE
                    val newRank = fresh.kind?.ordinal ?: Int.MAX_VALUE
                    // With "prefer synced" off, provider order decides, so the fresh pick stands as it is.
                    val better = if (settings().preferSyncedLyrics) newRank < oldRank else fresh !is LyricsResult.NotFound && fresh != old
                    val kept = if (better) fresh else old
                    synchronized(cache) { if (cache[videoId] === old) cache[videoId] = kept }
                    diskWrite(videoId, kept, isPartial(videoId))
                    if (better) fresh else null
                } finally {
                    synchronized(upgrades) { upgrades.remove(videoId) }
                }
            }
        }
    }

    /**
     * Waits for a background look for better lyrics already under way for [videoId] (started
     * when the song began playing) and returns what it found, or null. Never starts one itself,
     * so opening the lyrics page doesn't set off a lookup in front of the user.
     */
    suspend fun awaitUpgrade(videoId: String): LyricsResult? =
        synchronized(upgrades) { upgrades[videoId] }?.let { runCatching { it.await() }.getOrNull() }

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
            // Saved before the flag existed: worth one more look for word sync.
            val mayImprove = if (o.has("partial")) o.optBoolean("partial") else true
            if (mayImprove && kind != LyricsKind.WordSynced) synchronized(partial) { partial.add(videoId) }
            val parsed = LyricsEditStore.parseEditedText(o.optString("text"), source)
            when {
                // Saved before word timings were kept: look it up again to get them.
                kind == LyricsKind.WordSynced && parsed.lines.none { it.words != null } -> null
                parsed is LyricsResult.Synced && kind == LyricsKind.WordSynced -> parsed.copy(wordSynced = true)
                parsed is LyricsResult.Synced && kind == LyricsKind.Plain -> LyricsResult.Plain(parsed.lines.map { LyricLine(null, it.text) }, source)
                else -> parsed
            }
        }.getOrNull()
    }

    private fun diskWrite(videoId: String, result: LyricsResult, partial: Boolean = false) {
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
                .put("text", LyricsEditStore.toStoredText(result))
                .put("at", System.currentTimeMillis())
                .put("partial", partial)
            val tmp = java.io.File(f.parentFile, f.name + ".tmp")
            tmp.writeText(o.toString())
            tmp.renameTo(f)
        }
    }

    /** One provider's answer; null when it couldn't be reached (not cached, so it's asked again). */
    suspend fun fromProvider(provider: LyricsProvider, videoId: String, rawTitle: String, rawArtist: String, durationMs: Long): LyricsResult? {
        val key = videoId to provider
        synchronized(perProvider) { perProvider[key] }?.let { return it }
        suspend fun ask() = when (provider) {
            LyricsProvider.LrcLib -> lookup(rawTitle, rawArtist, durationMs)
            LyricsProvider.KuGou -> kugou(rawTitle, rawArtist, durationMs)
            LyricsProvider.BetterLyrics -> cleanQuery(rawTitle, rawArtist).let { (t, a) -> betterLyrics(t, a, durationMs) } ?: LyricsResult.NotFound
            LyricsProvider.YouTubeMusic -> youTubeMusic(videoId)
        }
        // One retry: a provider that hiccups once shouldn't lose to a worse kind of lyrics.
        val result = withContext(Dispatchers.IO) {
            runCatching { ask() }.recoverCatching {
                android.util.Log.w("WaveLyrics", "${provider.label} failed for $videoId, retrying: ${it.message}")
                kotlinx.coroutines.delay(600)
                ask()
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

        var plainFallback: LyricsResult? = null

        // 1. Exact match (LRCLIB allows a couple of seconds of duration slack).
        if (durationSec > 0 && artist.isNotBlank()) {
            val url = BASE.newBuilder()
                .addPathSegments("api/get")
                .addQueryParameter("track_name", title)
                .addQueryParameter("artist_name", artist)
                .addQueryParameter("duration", durationSec.toString())
                .build()
            val exact = fetchObject(url)?.let { toResult(it) }
            if (exact is LyricsResult.Synced) return exact
            // Plain-only exact match: another LRCLIB entry may have synced lyrics, so keep looking.
            plainFallback = exact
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
            val hit = candidates.firstNotNullOfOrNull { toResult(it) }
            if (hit is LyricsResult.Synced) return hit
            if (hit != null && plainFallback == null) plainFallback = hit
        }
        return plainFallback ?: LyricsResult.NotFound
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
        private val TTML_END = Regex("""\bend="([^"]+)"""")
        /** A background-vocal, translation or romanization span, with any spans inside it. */
        private val TTML_EXTRA = Regex(
            """<span[^>]*ttm:role="x-(?:bg|translation|roman)"[^>]*>(?:<span[^>]*>.*?</span>|[^<]+)*</span>""",
            RegexOption.DOT_MATCHES_ALL,
        )
        private val TAG = Regex("<[^>]+>")
        private val WHITESPACE = Regex("\\s+")

        /** An enhanced-LRC word stamp: "<01:02.34>". */
        private val WORD_STAMP = Regex("""<(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?>""")

        /** TTML lyrics: a timed line per <p>, word-synced when its <span>s carry times too. */
        fun parseTtml(ttml: String): LyricsResult? {
            val parsed = TTML_P.findAll(ttml).mapNotNull { m ->
                val attrs = m.groupValues[1]
                val begin = TTML_BEGIN.find(attrs)?.groupValues?.get(1)?.let(::ttmlTime) ?: return@mapNotNull null
                val end = TTML_END.find(attrs)?.groupValues?.get(1)?.let(::ttmlTime)
                // Background vocals and translations come as extra spans with a role; keep the main text.
                val inner = m.groupValues[2].replace(TTML_EXTRA, "")
                val words = ttmlWords(inner)
                val text = words?.joinToString("") { it.text }?.trim()
                    ?: unescape(inner.replace(TAG, "")).replace(WHITESPACE, " ").trim()
                Triple(begin, end, LyricLine(begin, text, words))
            }.sortedBy { it.first }.toList()
            if (parsed.isEmpty()) return null
            // A word with no end of its own runs to the next word, else to its line's end (or the next line).
            val lines = parsed.mapIndexed { i, (begin, end, line) ->
                val lineEnd = end ?: parsed.getOrNull(i + 1)?.first ?: (begin + 5_000)
                val words = line.words?.let { ws ->
                    ws.mapIndexed { j, w -> if (w.endMs >= 0) w else w.copy(endMs = ws.getOrNull(j + 1)?.startMs ?: lineEnd) }
                }
                line.copy(words = words)
            }
            return LyricsResult.Synced(lines, wordSynced = lines.any { it.words != null })
        }

        /** The timed <span>s of one line, each word keeping the space after it; null when untimed. */
        private fun ttmlWords(inner: String): List<LyricWord>? {
            val words = ArrayList<LyricWord>()
            var last = 0
            for (span in TTML_SPAN.findAll(inner)) {
                val gap = inner.substring(last, span.range.first)
                last = span.range.last + 1
                if (gap.isNotEmpty() && gap.isBlank() && words.isNotEmpty()) words[words.lastIndex] = words.last().withSpace()
                val attrs = span.groupValues[1]
                val start = TTML_BEGIN.find(attrs)?.groupValues?.get(1)?.let(::ttmlTime) ?: continue
                val end = TTML_END.find(attrs)?.groupValues?.get(1)?.let(::ttmlTime) ?: -1L
                val text = unescape(span.groupValues[2].replace(TAG, "")).replace(WHITESPACE, " ")
                if (text.isBlank()) {
                    if (words.isNotEmpty()) words[words.lastIndex] = words.last().withSpace()
                    continue
                }
                words += LyricWord(start, end, if (words.isEmpty()) text.trimStart() else text)
            }
            if (words.isEmpty()) return null
            words[words.lastIndex] = words.last().let { it.copy(text = it.text.trimEnd()) }
            return words
        }

        private fun LyricWord.withSpace() = if (text.endsWith(" ")) this else copy(text = "$text ")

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

        /**
         * Parses LRC text. A line with several timestamps is repeated at each one. Enhanced LRC
         * word stamps ("[00:12.00]<00:12.00>Hello <00:12.50>world<00:13.10>") make it word-synced.
         */
        fun parseLrc(lrc: String): List<LyricLine> {
            val lines = lrc.lines().flatMap { raw ->
                val stamps = TIMESTAMP.findAll(raw).toList()
                if (stamps.isEmpty()) return@flatMap emptyList()
                val rest = raw.substring(stamps.last().range.last + 1)
                val words = lrcWords(rest)
                val text = words?.joinToString("") { it.text }?.trim() ?: rest.replace(WORD_STAMP, "").trim()
                stamps.map { m -> LyricLine(stampMs(m), text, words) }
            }.sortedBy { it.timeMs }
            // A last word without an end stamp runs to the next line.
            return lines.mapIndexed { i, line ->
                val words = line.words ?: return@mapIndexed line
                if (words.none { it.endMs < 0 }) return@mapIndexed line
                val next = lines.getOrNull(i + 1)?.timeMs?.takeIf { it > (line.timeMs ?: 0) }
                line.copy(words = words.map { w -> if (w.endMs >= 0) w else w.copy(endMs = next ?: (w.startMs + 1_000)) })
            }
        }

        /** The words of an enhanced LRC line. An empty stretch after a stamp just ends the word before it. */
        private fun lrcWords(rest: String): List<LyricWord>? {
            val tags = WORD_STAMP.findAll(rest).toList()
            if (tags.isEmpty()) return null
            val words = ArrayList<LyricWord>()
            tags.forEachIndexed { i, tag ->
                val at = stampMs(tag)
                val segment = rest.substring(tag.range.last + 1, tags.getOrNull(i + 1)?.range?.first ?: rest.length)
                if (words.isNotEmpty() && words.last().endMs < 0) words[words.lastIndex] = words.last().copy(endMs = at)
                when {
                    segment.isNotBlank() -> words += LyricWord(at, -1, if (words.isEmpty()) segment.trimStart() else segment)
                    segment.isNotEmpty() && words.isNotEmpty() -> words[words.lastIndex] = words.last().withSpace()
                }
            }
            if (words.isEmpty()) return null
            words[words.lastIndex] = words.last().let { it.copy(text = it.text.trimEnd()) }
            return words
        }

        private fun stampMs(m: MatchResult): Long {
            val min = m.groupValues[1].toLong()
            val sec = m.groupValues[2].toLong()
            val fracRaw = m.groupValues[3]
            val frac = when (fracRaw.length) {
                0 -> 0L
                1 -> fracRaw.toLong() * 100
                2 -> fracRaw.toLong() * 10
                else -> fracRaw.take(3).toLong()
            }
            return min * 60_000 + sec * 1000 + frac
        }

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
