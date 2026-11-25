package dev.wave.music

import android.app.Application
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import dev.wave.music.data.NewPipeDownloader
import dev.wave.music.data.SettingsStore
import dev.wave.music.data.StreamResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.schabi.newpipe.extractor.NewPipe
import java.io.File
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
class WaveApp : Application(), coil.ImageLoaderFactory {

    /**
     * Artwork comes from the disk cache whenever it's there, whatever the image server's cache
     * headers say (thumbnail URLs never change), so pictures still show offline.
     */
    override fun newImageLoader(): coil.ImageLoader =
        coil.ImageLoader.Builder(this)
            .okHttpClient { okHttp }
            .respectCacheHeaders(false)
            .build()

    /**
     * One client for extraction, playback and pre-warming, so they all share a
     * connection pool (HTTP/2 + reused TLS sessions).
     */
    val okHttp: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    val settings: SettingsStore by lazy { SettingsStore(this) }
    val resolver: StreamResolver by lazy { StreamResolver(this) }
    val lyrics: dev.wave.music.data.LyricsRepository by lazy { dev.wave.music.data.LyricsRepository(okHttp) }
    val account: dev.wave.music.data.AccountStore by lazy { dev.wave.music.data.AccountStore(this) }
    val ytm: dev.wave.music.data.innertube.YouTubeMusic by lazy {
        dev.wave.music.data.innertube.YouTubeMusic(
            client = okHttp,
            cookie = { account.cookie },
            cache = dev.wave.music.data.innertube.ResponseCache(File(filesDir, "ytm-pages")),
            online = { dev.wave.music.data.isOnline(this) },
        )
    }
    val library: dev.wave.music.data.LibraryStore by lazy {
        dev.wave.music.data.LibraryStore(this, ytm, account, appScope)
    }

    val downloads: dev.wave.music.data.DownloadStore by lazy { dev.wave.music.data.DownloadStore(this) }
    val preloader: dev.wave.music.data.Preloader by lazy { dev.wave.music.data.Preloader(this) }
    val queueStore: dev.wave.music.data.QueueStore by lazy { dev.wave.music.data.QueueStore(this) }
    val discord: dev.wave.music.data.DiscordPresence by lazy { dev.wave.music.data.DiscordPresence(this, okHttp) }

    /** LRU disk cache for audio bytes. Only one SimpleCache may exist per folder, so it lives here. */
    val audioCache: SimpleCache by lazy {
        SimpleCache(
            File(cacheDir, "audio"),
            LeastRecentlyUsedCacheEvictor(AUDIO_CACHE_BYTES),
            StandaloneDatabaseProvider(this),
        )
    }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The player's media session, published by [dev.wave.music.player.PlaybackService]. */
    @Volatile
    var mediaSession: androidx.media3.session.MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        NewPipe.init(NewPipeDownloader(okHttp))
        if (settings.state.value.prewarm) prewarm()
    }

    /** Opens TLS connections to the extraction hosts so the first Play skips the handshakes. */
    fun prewarm() {
        appScope.launch {
            PREWARM_URLS.forEach { url ->
                runCatching {
                    okHttp.newCall(Request.Builder().url(url).head().build()).execute().close()
                }
            }
        }
    }

    fun clearAudioCache() {
        audioCache.keys.toList().forEach(audioCache::removeResource)
    }

    private companion object {
        const val AUDIO_CACHE_BYTES = 200L * 1024 * 1024
        val PREWARM_URLS = listOf(
            "https://www.youtube.com/generate_204",
            "https://youtubei.googleapis.com/generate_204",
        )
    }
}
