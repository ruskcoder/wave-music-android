package com.ruskcoder.wavemusic

import android.app.Application
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import com.ruskcoder.wavemusic.data.NewPipeDownloader
import com.ruskcoder.wavemusic.data.SettingsStore
import com.ruskcoder.wavemusic.data.StreamResolver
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
            // Its own request dispatcher: OkHttp's default of 5 per host, shared with page and
            // stream requests, left rows grey while a fast scroll queued dozens of thumbnails.
            .okHttpClient {
                okHttp.newBuilder()
                    .dispatcher(okhttp3.Dispatcher().apply { maxRequests = 64; maxRequestsPerHost = 16 })
                    .build()
            }
            .respectCacheHeaders(false)
            .memoryCache { coil.memory.MemoryCache.Builder(this).maxSizePercent(0.3).build() }
            .diskCache { coil.disk.DiskCache.Builder().directory(cacheDir.resolve("image_cache")).maxSizeBytes(250L * 1024 * 1024).build() }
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
    val lyrics: com.ruskcoder.wavemusic.data.LyricsRepository by lazy {
        com.ruskcoder.wavemusic.data.LyricsRepository(okHttp, { ytm }, { settings.state.value }, File(filesDir, "lyrics"))
    }
    val account: com.ruskcoder.wavemusic.data.AccountStore by lazy { com.ruskcoder.wavemusic.data.AccountStore(this) }
    val ytm: com.ruskcoder.wavemusic.data.innertube.YouTubeMusic by lazy {
        com.ruskcoder.wavemusic.data.innertube.YouTubeMusic(
            client = okHttp,
            cookie = { account.cookie },
            authUser = { account.authUser },
            pageId = { account.pageId },
            cache = com.ruskcoder.wavemusic.data.innertube.ResponseCache(File(filesDir, "ytm-pages")),
            online = { com.ruskcoder.wavemusic.data.isOnline(this) },
        )
    }
    val library: com.ruskcoder.wavemusic.data.LibraryStore by lazy {
        com.ruskcoder.wavemusic.data.LibraryStore(this, ytm, account, appScope)
    }

    val likes: com.ruskcoder.wavemusic.data.LikesStore by lazy { com.ruskcoder.wavemusic.data.LikesStore(this, ytm, account, appScope) }
    val history: com.ruskcoder.wavemusic.data.HistoryStore by lazy { com.ruskcoder.wavemusic.data.HistoryStore(this, appScope) }
    /** Every play, for listening stats. */
    val plays: com.ruskcoder.wavemusic.data.plays.PlayDb by lazy { com.ruskcoder.wavemusic.data.plays.PlayDb(this, appScope) }
    val lyricsEdits: com.ruskcoder.wavemusic.data.LyricsEditStore by lazy { com.ruskcoder.wavemusic.data.LyricsEditStore(this, appScope) }
    /** The opt-in speech model for lyrics auto-offset, and the detection that uses it. */
    val whisperModel: com.ruskcoder.wavemusic.data.align.WhisperModelStore by lazy { com.ruskcoder.wavemusic.data.align.WhisperModelStore(this, okHttp, appScope) }
    val autoOffset: com.ruskcoder.wavemusic.data.align.AutoOffset by lazy { com.ruskcoder.wavemusic.data.align.AutoOffset(this) }
    val plainSync: com.ruskcoder.wavemusic.data.align.PlainSync by lazy { com.ruskcoder.wavemusic.data.align.PlainSync(this) }
    val sorts: com.ruskcoder.wavemusic.data.SortStore by lazy { com.ruskcoder.wavemusic.data.SortStore(this) }
    val backup: com.ruskcoder.wavemusic.data.BackupManager by lazy { com.ruskcoder.wavemusic.data.BackupManager(this) }
    val loudness: com.ruskcoder.wavemusic.data.LoudnessStore by lazy { com.ruskcoder.wavemusic.data.LoudnessStore(this, ytm) }

    val spotify: com.ruskcoder.wavemusic.data.spotify.SpotifyStore by lazy { com.ruskcoder.wavemusic.data.spotify.SpotifyStore(this) }
    val scrobbler: com.ruskcoder.wavemusic.data.scrobble.Scrobbler by lazy { com.ruskcoder.wavemusic.data.scrobble.Scrobbler(this, okHttp, appScope) }

    /**
     * The one player for the whole process. It lives here rather than in the activity so Android
     * Auto, the home-screen widget and the media notification keep working with no activity open.
     */
    val player: com.ruskcoder.wavemusic.ui.PlayerViewModel by lazy { com.ruskcoder.wavemusic.ui.PlayerViewModel(this) }

    val downloads: com.ruskcoder.wavemusic.data.DownloadStore by lazy { com.ruskcoder.wavemusic.data.DownloadStore(this) }
    val preloader: com.ruskcoder.wavemusic.data.Preloader by lazy { com.ruskcoder.wavemusic.data.Preloader(this) }
    val queueStore: com.ruskcoder.wavemusic.data.QueueStore by lazy { com.ruskcoder.wavemusic.data.QueueStore(this) }
    val discord: com.ruskcoder.wavemusic.data.DiscordPresence by lazy { com.ruskcoder.wavemusic.data.DiscordPresence(this, okHttp) }

    /** LRU disk cache for audio bytes. Only one SimpleCache may exist per folder, so it lives here. */
    val audioCache: SimpleCache by lazy {
        SimpleCache(
            File(cacheDir, "audio"),
            LeastRecentlyUsedCacheEvictor(AUDIO_CACHE_BYTES),
            StandaloneDatabaseProvider(this),
        )
    }

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The player's media session, published by [com.ruskcoder.wavemusic.player.PlaybackService]. */
    @Volatile
    var mediaSession: androidx.media3.session.MediaLibraryService.MediaLibrarySession? = null

    override fun onCreate() {
        super.onCreate()
        // Each extraction request capped, so a stalled connection can't hold a song's start
        // for minutes (the read timeout alone restarts on every byte that trickles in).
        NewPipe.init(NewPipeDownloader(okHttp.newBuilder().callTimeout(15, TimeUnit.SECONDS).build()))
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
