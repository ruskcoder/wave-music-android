package dev.wave.music.data

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import dev.wave.music.WaveApp
import dev.wave.music.player.PlayerFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import java.io.File
import java.util.Collections
import java.util.concurrent.Executors

/** Where one song is in the download pipeline. */
sealed interface DownloadState {
    data object Queued : DownloadState
    data class Running(val done: Long, val total: Long) : DownloadState
    data class Done(val bytes: Long) : DownloadState
}

/** Low-priority threads for downloads and preloading, so they never compete with the UI. */
internal val BackgroundDispatcher = Executors.newFixedThreadPool(2) { r ->
    Thread(r, "wave-background").apply {
        isDaemon = true
        priority = Thread.MIN_PRIORITY
    }
}.asCoroutineDispatcher()

/**
 * Songs saved to the phone, fetched one at a time in the order asked. Each is the whole audio
 * stream written to `files/downloads/<videoId>`; playback reads that file instead of the network.
 */
@OptIn(UnstableApi::class)
class DownloadStore(private val app: WaveApp) {
    private val dir = File(app.filesDir, "downloads").apply { mkdirs() }
    private val scope = CoroutineScope(SupervisorJob() + BackgroundDispatcher)
    private val queue = Channel<String>(Channel.UNLIMITED)

    private val _states = MutableStateFlow<Map<String, DownloadState>>(
        dir.listFiles().orEmpty()
            .filter { !it.name.endsWith(".part") && it.length() > 0 }
            .associate { it.name to DownloadState.Done(it.length()) },
    )
    val states: StateFlow<Map<String, DownloadState>> = _states.asStateFlow()

    init {
        dir.listFiles().orEmpty().filter { it.name.endsWith(".part") }.forEach { it.delete() }
        scope.launch { for (id in queue) fetch(id) }
    }

    fun fileFor(videoId: String): File? = File(dir, videoId).takeIf { it.isFile && it.length() > 0 }

    fun isDownloaded(videoId: String) = _states.value[videoId] is DownloadState.Done

    fun download(songs: List<Song>) {
        var queued = false
        songs.map { it.videoId }.distinct().forEach { id ->
            if (_states.value[id] != null) return@forEach
            _states.update { it + (id to DownloadState.Queued) }
            queue.trySend(id)
            queued = true
        }
        // Keeps the queue running with the screen off; it stops itself once everything's done.
        if (queued) DownloadService.start(app)
    }

    fun remove(videoId: String) {
        File(dir, videoId).delete()
        _states.update { it - videoId }
    }

    private suspend fun fetch(id: String) {
        if (_states.value[id] != DownloadState.Queued) return
        val part = File(dir, "$id.part").apply { delete() }
        var total = 0L
        var ok = false
        // A dropped connection, a read timeout or an expired stream link used to end the song's
        // download for good. Now each failure retries, carrying on from the bytes already saved,
        // with a fresh stream link after the first failure; offline it waits for the network.
        for (attempt in 0 until MAX_ATTEMPTS) {
            if (_states.value[id] == null) break // removed while downloading
            if (!isOnline(app) && !awaitOnline()) break
            val result = runCatching {
                if (attempt > 0) app.resolver.invalidate(id, lowData = false)
                // Best quality for keeps, whatever the streaming data setting.
                val stream = app.resolver.resolve(id, lowData = false, useCache = attempt == 0)
                runInterruptible { total = copy(id, stream.url, part, total) }
            }
            result.exceptionOrNull()?.let { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w(TAG, "Download of $id failed (attempt ${attempt + 1} of $MAX_ATTEMPTS) at ${part.length()} of $total bytes", e)
            }
            if (result.isSuccess && part.length() > 0 && (total <= 0 || part.length() >= total)) {
                ok = part.renameTo(File(dir, id))
                break
            }
            if (result.isSuccess) Log.w(TAG, "Download of $id ended early at ${part.length()} of $total bytes")
            delay(2_000L * (attempt + 1))
        }
        if (ok) {
            _states.update { it + (id to DownloadState.Done(File(dir, id).length())) }
        } else {
            Log.w(TAG, "Gave up on downloading $id")
            part.delete()
            _states.update { it - id }
        }
    }

    /**
     * Appends the stream to [part] from where it left off. Returns the full length (the [known]
     * one when resuming, since a ranged request only reports what's left).
     */
    private fun copy(id: String, url: String, part: File, known: Long): Long {
        val source = PlayerFactory.network(app).createDataSource()
        try {
            val from = part.length()
            val length = source.open(DataSpec.Builder().setUri(Uri.parse(url)).setPosition(from).build())
            val total = when {
                known > 0 -> known
                length == C.LENGTH_UNSET.toLong() -> 0L
                else -> from + length
            }
            var done = from
            var lastReport = 0L
            val buffer = ByteArray(64 * 1024)
            _states.update { it + (id to DownloadState.Running(done, total)) }
            java.io.FileOutputStream(part, true).use { out ->
                while (true) {
                    val n = source.read(buffer, 0, buffer.size)
                    if (n == C.RESULT_END_OF_INPUT) break
                    out.write(buffer, 0, n)
                    done += n
                    val now = System.currentTimeMillis()
                    if (now - lastReport > 150) {
                        lastReport = now
                        _states.update { it + (id to DownloadState.Running(done, total)) }
                    }
                }
            }
            return total
        } finally {
            source.close()
        }
    }

    /** Waits up to ten minutes for a connection; false if none came. */
    private suspend fun awaitOnline(): Boolean {
        repeat(200) {
            if (isOnline(app)) return true
            delay(3_000)
        }
        return isOnline(app)
    }

    private companion object {
        const val TAG = "WaveDownloads"
        const val MAX_ATTEMPTS = 6
    }
}
/**
 * Fetches upcoming songs into the audio cache ahead of time: the next few in the queue, and the
 * top search result while typing. Each kind replaces its own previous request.
 */
@OptIn(UnstableApi::class)
class Preloader(private val app: WaveApp) {
    private val scope = CoroutineScope(SupervisorJob() + BackgroundDispatcher)
    private var queueJob: Job? = null
    private var searchJob: Job? = null
    /** Songs already fully cached this session, so they aren't fetched twice. */
    private val warmed = Collections.synchronizedSet(HashSet<String>())

    fun preloadQueue(ids: List<String>) {
        queueJob?.cancel()
        queueJob = scope.launch {
            // Let the song that's starting have the network first.
            delay(2_500)
            ids.forEach { warm(it) }
        }
    }

    fun preloadSearch(id: String) {
        searchJob?.cancel()
        searchJob = scope.launch {
            delay(400)
            warm(id)
        }
    }

    private suspend fun warm(id: String) {
        if (id in warmed || app.downloads.fileFor(id) != null) return
        val s = app.settings.state.value
        runCatching {
            val stream = app.resolver.resolve(id, s.lowData, s.cacheUrls)
            if (s.diskCache) {
                runInterruptible {
                    val source = CacheDataSource.Factory()
                        .setCache(app.audioCache)
                        .setUpstreamDataSourceFactory(PlayerFactory.network(app))
                        .createDataSource()
                    // Same key the player uses, so playback finds these bytes.
                    val spec = DataSpec.Builder().setUri(stream.url).setKey("$id:${stream.itag}").build()
                    CacheWriter(source, spec, null, null).cache()
                }
            }
            warmed += id
        }
    }
}
