package com.ruskcoder.wavemusic.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import com.ruskcoder.wavemusic.WaveApp
import com.ruskcoder.wavemusic.data.SpeedSettings
import java.util.concurrent.atomic.AtomicLong

/** Counters the UI reads to show how much came over the network vs. from disk. */
class PlaybackStats {
    val networkBytes = AtomicLong()
    val cacheBytes = AtomicLong()
}

@OptIn(UnstableApi::class)
object PlayerFactory {

    private const val CHUNK_BYTES = 512L * 1024

    /** Buffer-ahead target: long enough to hold a whole song. */
    private const val FULL_SONG_MS = 30 * 60 * 1000

    /**
     * Data source stack, top to bottom:
     *   CacheDataSource (disk cache, optional)
     *   → ChunkedDataSource (Range requests, optional)
     *   → ResolvingDataSource (sets the right User-Agent)
     *   → OkHttpDataSource (shared connection pool)
     */
    /** Plain network source (User-Agent fixed, 512 KB ranges): for downloads and preloading. */
    fun network(app: WaveApp): DataSource.Factory {
        val http = OkHttpDataSource.Factory(app.okHttp)
        val withUserAgent = ResolvingDataSource.Factory(http) { spec ->
            spec.withAdditionalHeaders(mapOf("User-Agent" to StreamUserAgent.forUrl(spec.uri)))
        }
        return ChunkedDataSource.Factory(withUserAgent, CHUNK_BYTES)
    }

    /** [network], keeping what it reads in the player's disk cache and reading back what's there. */
    fun saving(app: WaveApp): DataSource.Factory = CacheDataSource.Factory()
        .setCache(app.audioCache)
        .setUpstreamDataSourceFactory(network(app))
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    /** The player plus the source factory it uses, for building a merged audio + video source. */
    class Built(val player: ExoPlayer, val sources: MediaSource.Factory)

    fun create(context: Context, app: WaveApp, settings: SpeedSettings, stats: PlaybackStats): Built {
        val http = OkHttpDataSource.Factory(app.okHttp)
            .setTransferListener(NetworkByteCounter(stats))

        val withUserAgent = ResolvingDataSource.Factory(http) { spec ->
            spec.withAdditionalHeaders(mapOf("User-Agent" to StreamUserAgent.forUrl(spec.uri)))
        }

        val ranged: DataSource.Factory =
            if (settings.chunkedRanges) ChunkedDataSource.Factory(withUserAgent, CHUNK_BYTES) else withUserAgent

        val source: DataSource.Factory =
            if (settings.diskCache) {
                CacheDataSource.Factory()
                    .setCache(app.audioCache)
                    .setUpstreamDataSourceFactory(ranged)
                    .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                    .setEventListener(object : CacheDataSource.EventListener {
                        override fun onCachedBytesRead(cacheSizeBytes: Long, cachedBytesRead: Long) {
                            stats.cacheBytes.addAndGet(cachedBytesRead)
                        }

                        override fun onCacheIgnored(reason: Int) = Unit
                    })
            } else {
                ranged
            }

        // Min = max so loading never pauses: the whole song is fetched from the start (bounded
        // by the default byte target, which covers any normal song's audio).
        val loadControl = if (settings.fastStart) {
            // Start as soon as 250 ms of audio is buffered.
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(FULL_SONG_MS, FULL_SONG_MS, 250, 1_000)
                .build()
        } else {
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(FULL_SONG_MS, FULL_SONG_MS, 2_500, 5_000)
                .build()
        }

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        // DefaultDataSource reads downloaded files itself and hands http(s) to [source].
        val sources = DefaultMediaSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(context, source))
        val player = ExoPlayer.Builder(context)
            .setMediaSourceFactory(sources)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        return Built(player, sources)
    }

    private class NetworkByteCounter(private val stats: PlaybackStats) : TransferListener {
        override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
            if (isNetwork) stats.networkBytes.addAndGet(bytesTransferred.toLong())
        }
        override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
    }
}
