package com.ruskcoder.wavemusic.data

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import org.json.JSONObject
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.util.concurrent.ConcurrentHashMap

data class ResolvedStream(
    val videoId: String,
    val url: String,
    val itag: Int,
    val codec: String,
    val kbps: Int,
    val title: String,
    val artist: String,
    /** Wall-clock time the googlevideo URL stops working (from its `expire` param). */
    val expiresAtMs: Long,
    val extractionMs: Long = 0,
    val fromCache: Boolean = false,
)

/** A video-only stream, played alongside the audio stream when the player shows the video. */
data class VideoStream(val url: String, val itag: Int, val width: Int, val height: Int)

/**
 * Turns a video ID into a playable audio URL.
 *
 * Extraction is the slow part (several YouTube API calls, sometimes a player JS download),
 * so results are cached in memory and on disk until the URL's own expiry (~6 hours).
 */
class StreamResolver(context: Context) {

    private val prefs = context.getSharedPreferences("stream_url_cache", Context.MODE_PRIVATE)
    private val memory = ConcurrentHashMap<String, ResolvedStream>()

    /**
     * Extractions still running, by cache key. A tap on a song the search preload is still
     * resolving joins that extraction instead of starting a second one. They run in the
     * resolver's own scope, so cancelling the preload doesn't cancel the tap's wait.
     */
    private val inFlight = ConcurrentHashMap<String, Deferred<ResolvedStream>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * The shared client (same connection pool) with a cap on each whole player request, so a
     * stalled connection fails over to the next client in seconds instead of hanging.
     */
    private val http by lazy {
        (context.applicationContext as com.ruskcoder.wavemusic.WaveApp).okHttp.newBuilder()
            .callTimeout(PLAYER_CALL_TIMEOUT_S, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }

    private val app by lazy { context.applicationContext as com.ruskcoder.wavemusic.WaveApp }

    init {
        // Every resolved song (including each preloaded one) is stored here, and the file was
        // never trimmed: it grew without end, and each store rewrote all of it. Drop expired URLs
        // whose audio isn't fully cached (those are what offline playback still needs), and cap
        // the rest to the newest.
        scope.async { prune() }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun prune() = runCatching {
        val now = System.currentTimeMillis()
        val entries = prefs.all.mapNotNull { (k, v) -> (v as? String)?.let(::decode)?.let { k to it } }
        val keep = entries.filter { (_, s) -> s.expiresAtMs > now || isFullyCached(s.videoId, s.itag) }
            .sortedByDescending { (_, s) -> s.expiresAtMs }
            .take(MAX_STORED)
            .map { it.first }
            .toSet()
        val drop = prefs.all.keys - keep
        if (drop.isNotEmpty()) {
            prefs.edit().apply { drop.forEach(::remove) }.apply()
            android.util.Log.i(TAG, "Pruned ${drop.size} stored stream URLs, kept ${keep.size}")
        }
    }

    suspend fun resolve(videoId: String, lowData: Boolean, useCache: Boolean, preferFallback: Boolean = false): ResolvedStream =
        withContext(Dispatchers.IO) {
            // Offline, a song whose audio is fully in the cache still plays. Otherwise try the
            // network, and fall back to the cached audio if that fails.
            if (!isOnline(app)) {
                return@withContext offline(videoId, lowData) ?: error("You're offline and this song isn't saved on your phone")
            }
            try {
                online(videoId, lowData, useCache, preferFallback)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                offline(videoId, lowData) ?: throw e
            }
        }

    /**
     * The song's last resolved stream, however old its URL, when that format's audio is fully in
     * the disk cache: the player is keyed by video + format, so it reads it all from disk.
     */
    private fun offline(videoId: String, lowData: Boolean): ResolvedStream? {
        val keys = listOf(cacheKey(videoId, lowData), cacheKey(videoId, !lowData))
        return keys.firstNotNullOfOrNull { key ->
            val stream = memory[key] ?: prefs.getString(key, null)?.let(::decode)
            stream?.takeIf { isFullyCached(videoId, it.itag) }
        }?.copy(fromCache = true, extractionMs = 0)
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun isFullyCached(videoId: String, itag: Int): Boolean = runCatching {
        val cache = app.audioCache
        val key = "$videoId:$itag"
        val length = androidx.media3.datasource.cache.ContentMetadata.getContentLength(cache.getContentMetadata(key))
        length > 0 && cache.isCached(key, 0, length)
    }.getOrDefault(false)

    /** True when [videoId] can play with no connection (from the audio cache). */
    fun playableOffline(videoId: String): Boolean = offline(videoId, lowData = false) != null

    private suspend fun online(videoId: String, lowData: Boolean, useCache: Boolean, preferFallback: Boolean): ResolvedStream =
        withContext(Dispatchers.IO) {
            val key = cacheKey(videoId, lowData)
            if (useCache) {
                cached(key)?.let { return@withContext it.copy(fromCache = true, extractionMs = 0) }
            }
            // One extraction per song at a time, shared: a tap on a song the search preload is
            // still extracting waits for that one instead of starting over.
            if (!preferFallback) {
                val job = inFlight.computeIfAbsent(key) { scope.async { extractAndStore(videoId, lowData, key, false) } }
                job.invokeOnCompletion { inFlight.remove(key, job) }
                return@withContext job.await()
            }
            extractAndStore(videoId, lowData, key, preferFallback)
        }

    /**
     * Right after the app starts or the phone wakes, the connection can be up but DNS not yet
     * working, so every client fails at once with "Unable to resolve host". Those are worth a
     * short wait and another go; anything else (a refused video, a parse error) is not.
     */
    private suspend fun extractAndStore(videoId: String, lowData: Boolean, key: String, preferFallback: Boolean): ResolvedStream {
        var attempt = 0
        while (true) {
            try {
                return extractOnce(videoId, lowData, key, preferFallback)
            } catch (e: Exception) {
                if (attempt >= NETWORK_RETRY_DELAYS_MS.size || !isNetworkNotReady(e)) throw e
                android.util.Log.w(TAG, "Network not ready for $videoId, retrying in ${NETWORK_RETRY_DELAYS_MS[attempt]} ms")
                kotlinx.coroutines.delay(NETWORK_RETRY_DELAYS_MS[attempt++])
            }
        }
    }

    private fun isNetworkFailure(e: Throwable): Boolean =
        generateSequence(e) { it.cause }.take(8).any {
            it is java.net.UnknownHostException || it is java.net.ConnectException ||
                it is java.net.SocketTimeoutException || it is java.net.NoRouteToHostException ||
                it is java.io.InterruptedIOException
        }

    /**
     * Only "the network isn't up yet" is worth another full round: a timeout means the network
     * is up but slow, and retrying every client again would just multiply the wait.
     */
    private fun isNetworkNotReady(e: Throwable): Boolean =
        generateSequence(e) { it.cause }.take(8).any {
            it is java.net.UnknownHostException || it is java.net.ConnectException || it is java.net.NoRouteToHostException
        }

    private fun extractOnce(videoId: String, lowData: Boolean, key: String, preferFallback: Boolean): ResolvedStream {
        val start = SystemClock.elapsedRealtime()
        // The VR app's player API first: one request, plain URLs, no player JS to download or
        // run, so it's both the fastest and the lightest on the CPU. NewPipe next (it handles
        // some videos VR refuses), then YouTube Kids for made-for-kids songs. When this song's
        // last URL broke mid-song ([preferFallback]), the other extractors go first.
        val order: List<Pair<String, () -> ResolvedStream>> = buildList {
            val vr = "ANDROID_VR" to { direct(videoId, lowData, start, VR) }
            val newPipe = "NewPipe" to { extract(videoId, lowData, start) }
            val kids = "ANDROID_KIDS" to { direct(videoId, lowData, start, KIDS) }
            if (preferFallback) addAll(listOf(newPipe, kids, vr)) else addAll(listOf(vr, newPipe, kids))
        }
        var first: Throwable? = null
        for ((name, attempt) in order) {
            val result = runCatching(attempt)
            result.getOrNull()?.let { store(key, it); return it }
            val e = result.exceptionOrNull()!!
            android.util.Log.w(TAG, "$name failed for $videoId after ${SystemClock.elapsedRealtime() - start} ms: $e")
            if (first == null) first = e
            // Every client failing on the network means retrying the next one is pointless.
            if (isNetworkFailure(e) && SystemClock.elapsedRealtime() - start > EXTRACTION_BUDGET_MS) break
        }
        throw first!!
    }

    /**
     * A video-only stream (no audio) of at most 720p, for showing the video. H.264 first since
     * every phone decodes it in hardware. Video streams aren't cached: they're only fetched when
     * the video is switched on.
     */
    suspend fun resolveVideo(videoId: String): VideoStream = withContext(Dispatchers.IO) {
        runCatching { directVideo(videoId, VR) }.getOrNull()
            ?: runCatching { extractVideo(videoId) }.getOrNull()
            ?: directVideo(videoId, KIDS)
    }

    private fun directVideo(videoId: String, client: DirectClient): VideoStream {
        val json = playerResponse(videoId, client)
        val formats = json.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats") ?: error("No streams")
        val video = (0 until formats.length()).map { formats.getJSONObject(it) }
            .filter { it.optString("mimeType").startsWith("video/") && it.has("url") }
        val chosen = VIDEO_ITAGS.firstNotNullOfOrNull { itag -> video.firstOrNull { it.optInt("itag") == itag } }
            ?: video.filter { it.optInt("height") in 1..720 }.maxByOrNull { it.optInt("height") }
            ?: error("No video stream")
        return VideoStream(chosen.getString("url"), chosen.optInt("itag"), chosen.optInt("width"), chosen.optInt("height"))
    }

    private fun extractVideo(videoId: String): VideoStream {
        val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
        val video = info.videoOnlyStreams.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
        val chosen = VIDEO_ITAGS.firstNotNullOfOrNull { itag -> video.firstOrNull { it.itag == itag } }
            ?: video.filter { it.height in 1..720 }.maxByOrNull { it.height }
            ?: error("No video stream")
        return VideoStream(chosen.content, chosen.itag, chosen.width, chosen.height)
    }

    /**
     * A YouTube app identity whose player API answers with plain stream URLs (no signature
     * work). Its [userAgent] must also be sent when streaming, or googlevideo answers 403.
     */
    private class DirectClient(
        val name: String,
        val id: Int,
        val version: String,
        val userAgent: String,
        val fields: Map<String, Any>,
    )

    /** The player API as one of the [DirectClient] apps. */
    private fun playerResponse(videoId: String, client: DirectClient): JSONObject {
        val context = JSONObject()
            .put("clientName", client.name)
            .put("clientVersion", client.version)
            .put("hl", "en")
            .put("gl", "US")
        client.fields.forEach { (k, v) -> context.put(k, v) }
        val body = JSONObject()
            .put("videoId", videoId)
            .put("contentCheckOk", true)
            .put("racyCheckOk", true)
            .put("context", JSONObject().put("client", context))
        val request = okhttp3.Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .header("User-Agent", client.userAgent)
            .header("X-YouTube-Client-Name", client.id.toString())
            .header("X-YouTube-Client-Version", client.version)
            .post(okhttp3.RequestBody.create("application/json".toMediaTypeOrNull(), body.toString()))
            .build()
        val json = http.newCall(request).execute().use { r ->
            check(r.isSuccessful) { "Player request failed: HTTP ${r.code}" }
            JSONObject(r.body!!.string())
        }
        return json
    }

    /** The player API as [client]: plain audio URLs, no deciphering. */
    private fun direct(videoId: String, lowData: Boolean, start: Long, client: DirectClient): ResolvedStream {
        val json = playerResponse(videoId, client)
        val status = json.optJSONObject("playabilityStatus")
        check(status?.optString("status") == "OK") { status?.optString("reason")?.ifBlank { null } ?: "This song can't be played" }
        val formats = json.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats") ?: error("No streams")
        val audio = (0 until formats.length()).map { formats.getJSONObject(it) }
            .filter { it.optString("mimeType").startsWith("audio/") && it.has("url") }
            // Original track only, when a video carries dubbed ones.
            .let { all -> all.filter { it.optJSONObject("audioTrack")?.optBoolean("audioIsDefault", true) != false }.ifEmpty { all } }
        check(audio.isNotEmpty()) { "No audio stream" }
        val preference = if (lowData) LOW_DATA_ITAGS else HIGH_QUALITY_ITAGS
        val chosen = preference.firstNotNullOfOrNull { itag -> audio.firstOrNull { it.optInt("itag") == itag } }
            ?: if (lowData) audio.minBy { it.optInt("bitrate") } else audio.maxBy { it.optInt("bitrate") }
        val itag = chosen.optInt("itag")
        val url = chosen.getString("url")
        val details = json.optJSONObject("videoDetails")
        return ResolvedStream(
            videoId = videoId,
            url = url,
            itag = itag,
            codec = ITAG_CODEC[itag] ?: chosen.optString("mimeType").substringAfter("codecs=\"").substringBefore("\""),
            kbps = ITAG_KBPS[itag] ?: (chosen.optInt("averageBitrate", chosen.optInt("bitrate")) / 1000),
            title = details?.optString("title").orEmpty(),
            artist = details?.optString("author").orEmpty().removeSuffix(" - Topic"),
            expiresAtMs = expiryOf(url),
            extractionMs = SystemClock.elapsedRealtime() - start,
        )
    }

    private fun extract(videoId: String, lowData: Boolean, start: Long): ResolvedStream {
            val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
            val chosen = pickAudio(info.audioStreams, lowData)
                ?: error("No progressive audio stream found for $videoId")

            val url = chosen.content
            val resolved = ResolvedStream(
                videoId = videoId,
                url = url,
                itag = chosen.itag,
                codec = ITAG_CODEC[chosen.itag] ?: chosen.format?.suffix ?: "audio",
                kbps = chosen.kbps(),
                title = info.name,
                artist = info.uploaderName.orEmpty().removeSuffix(" - Topic"),
                expiresAtMs = expiryOf(url),
                extractionMs = SystemClock.elapsedRealtime() - start,
            )
            return resolved
    }

    fun invalidate(videoId: String, lowData: Boolean) {
        // Offline the stored stream is what lets cached audio play, so keep it.
        if (!isOnline(app)) return
        val key = cacheKey(videoId, lowData)
        memory.remove(key)
        prefs.edit().remove(key).apply()
    }

    fun clear() {
        memory.clear()
        prefs.edit().clear().apply()
    }

    private fun pickAudio(streams: List<AudioStream>, lowData: Boolean): AudioStream? {
        val playable = streams.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
        // Skip dubbed / descriptive tracks when the original is available.
        val original = playable.filter { it.audioTrackType == null || it.audioTrackType == AudioTrackType.ORIGINAL }
        val candidates = original.ifEmpty { playable }
        if (candidates.isEmpty()) return null

        val preference = if (lowData) LOW_DATA_ITAGS else HIGH_QUALITY_ITAGS
        return preference.firstNotNullOfOrNull { itag -> candidates.firstOrNull { it.itag == itag } }
            ?: if (lowData) candidates.minBy { it.kbps() } else candidates.maxBy { it.kbps() }
    }

    private fun AudioStream.kbps(): Int =
        averageBitrate.takeIf { it > 0 } ?: ITAG_KBPS[itag] ?: 0

    private fun cached(key: String): ResolvedStream? {
        val now = System.currentTimeMillis()
        val hit = memory[key] ?: prefs.getString(key, null)?.let(::decode)?.also { memory[key] = it }
        return hit?.takeIf { it.expiresAtMs - now > MIN_REMAINING_MS }
    }

    private fun store(key: String, stream: ResolvedStream) {
        memory[key] = stream
        prefs.edit().putString(key, encode(stream)).apply()
    }

    private fun encode(s: ResolvedStream): String = JSONObject()
        .put("videoId", s.videoId)
        .put("url", s.url)
        .put("itag", s.itag)
        .put("codec", s.codec)
        .put("kbps", s.kbps)
        .put("title", s.title)
        .put("artist", s.artist)
        .put("expiresAtMs", s.expiresAtMs)
        .toString()

    private fun decode(json: String): ResolvedStream? = runCatching {
        val o = JSONObject(json)
        ResolvedStream(
            videoId = o.getString("videoId"),
            url = o.getString("url"),
            itag = o.getInt("itag"),
            codec = o.getString("codec"),
            kbps = o.getInt("kbps"),
            title = o.getString("title"),
            artist = o.optString("artist"),
            expiresAtMs = o.getLong("expiresAtMs"),
        )
    }.getOrNull()

    private fun expiryOf(url: String): Long =
        Uri.parse(url).getQueryParameter("expire")?.toLongOrNull()?.times(1000)
            ?: (System.currentTimeMillis() + DEFAULT_TTL_MS)

    private fun cacheKey(videoId: String, lowData: Boolean) = "$videoId|${if (lowData) "low" else "high"}"

    private companion object {
        /** Don't hand out a URL that's about to expire mid-song. */
        const val MIN_REMAINING_MS = 10 * 60 * 1000L
        const val DEFAULT_TTL_MS = 5 * 60 * 60 * 1000L
        const val TAG = "WaveStreams"
        /** Most stream URLs kept on disk. */
        const val MAX_STORED = 400
        /** Waits before each retry when the network isn't reachable yet (about 4.5 s in all). */
        val NETWORK_RETRY_DELAYS_MS = longArrayOf(1_000, 1_500, 2_000)
        /** Cap on one player API request (connect, send, and read the whole answer). */
        const val PLAYER_CALL_TIMEOUT_S = 10L
        /** Past this, a network failure stops trying further clients. */
        const val EXTRACTION_BUDGET_MS = 20_000L

        val VR = DirectClient(
            name = "ANDROID_VR",
            id = 28,
            version = "1.60.19",
            userAgent = com.ruskcoder.wavemusic.player.StreamUserAgent.VR,
            fields = mapOf(
                "deviceMake" to "Oculus",
                "deviceModel" to "Quest 3",
                "androidSdkVersion" to 32,
                "osName" to "Android",
                "osVersion" to "12L",
            ),
        )

        /**
         * The YouTube Kids Android app: the one identity that still gets made-for-kids songs
         * (nursery rhymes, kids' show themes) as plain, fully downloadable URLs. It refuses
         * much ordinary music, so it's tried last.
         */
        val KIDS = DirectClient(
            name = "ANDROID_KIDS",
            id = 31,
            version = "10.11.0",
            userAgent = com.ruskcoder.wavemusic.player.StreamUserAgent.KIDS,
            fields = mapOf(
                "androidSdkVersion" to 34,
                "osName" to "Android",
                "osVersion" to "14",
            ),
        )

        val DIRECT_CLIENTS = listOf(VR, KIDS)

        /** 249 ≈ 50 kbps Opus, 250 ≈ 70 kbps Opus, 139 ≈ 48 kbps HE-AAC. */
        val LOW_DATA_ITAGS = listOf(249, 250, 139)

        /** 251 ≈ 160 kbps Opus, 140 ≈ 128 kbps AAC. */
        val HIGH_QUALITY_ITAGS = listOf(251, 140, 250)

        /** 136/135/134: 720p/480p/360p H.264; 247/244/243: the same in VP9. */
        val VIDEO_ITAGS = listOf(136, 247, 135, 244, 134, 243)

        val ITAG_KBPS = mapOf(249 to 50, 250 to 70, 251 to 160, 139 to 48, 140 to 128, 141 to 256)
        val ITAG_CODEC = mapOf(249 to "opus", 250 to "opus", 251 to "opus", 139 to "aac", 140 to "aac", 141 to "aac")
    }
}
