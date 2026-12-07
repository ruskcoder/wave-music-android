package com.ruskcoder.wavemusic.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Every loading-speed knob the screen exposes. All on by default; flip them off to compare. */
data class SpeedSettings(
    val lowData: Boolean = true,
    val cacheUrls: Boolean = true,
    val resolveOnPaste: Boolean = true,
    val fastStart: Boolean = true,
    val chunkedRanges: Boolean = true,
    val diskCache: Boolean = true,
    val smallThumbnails: Boolean = true,
    val prewarm: Boolean = true,
    /** Not a speed knob, but it lives with the other persisted toggles. */
    val darkTheme: Boolean = true,
    val accentMode: AccentMode = AccentMode.AlbumArt,
    /** ARGB seed used when [accentMode] is [AccentMode.Custom]. */
    val accentColor: Int = 0xFFE94F8A.toInt(),
    /** 0 = pure black/white surfaces, 1 = the strongest tint of the accent into backgrounds. */
    val surfaceTint: Float = 0.5f,
    /** Songs played here are added to the signed-in account's YouTube Music history. */
    val syncHistory: Boolean = true,
    /** Evens out loud and quiet songs using YouTube's loudness measurement of each one. */
    val normalizeVolume: Boolean = false,
    /** Skips silent stretches (long intros, gaps inside a track). */
    val skipSilence: Boolean = false,
    /** Seconds the end of one song overlaps the start of the next; 0 is off (gapless instead). */
    val crossfadeSec: Int = 0,
    /** Lyrics providers in the order they're tried, each with whether it's on. */
    val lyricsProviders: List<ProviderSetting> = LyricsProvider.entries.map { ProviderSetting(it, true) },
    /** Keep looking through the providers for synced lyrics before settling for plain ones. */
    val preferSyncedLyrics: Boolean = true,
    /** The Moods & genres and Charts buttons at the top of Home. */
    val showExplore: Boolean = true,
    /** The Liked songs row in the Library. */
    val showLikedSongs: Boolean = true,
    val showSpotifyLiked: Boolean = true,
    /** The Library's playlists as a grid of cards instead of a list of rows. */
    val playlistGrid: Boolean = false,
    /** Large playlists: 2 cards across instead of 3, or bigger rows. */
    val playlistLarge: Boolean = false,
    /** Songs added to a playlist here are downloaded too. */
    val downloadOnPlaylistAdd: Boolean = false,
    /** Songs liked here are downloaded too. */
    val downloadOnLike: Boolean = false,
    /** What sits behind the pages: the playing song's art, its colours, or plain. */
    val backgroundStyle: BackgroundStyle = BackgroundStyle.Artwork,
    /** Where the last new playlist was made: "local", "youtube" or "spotify". */
    val newPlaylistHome: String? = null,
    /** The newest What's new entry the user has opened the list since ("version@date"). */
    val whatsNewSeen: String? = null,
)

/** One lyrics provider's place in the order, and whether it's used. */
data class ProviderSetting(val provider: LyricsProvider, val enabled: Boolean)

/** The app background behind every page. With nothing playing, the art styles show a smoke image. */
enum class BackgroundStyle(val label: String) {
    Artwork("Blurred"),
    Colors("Gradient"),
    Solid("None"),
}

/** Where the accent colour comes from. */
enum class AccentMode(val label: String) {
    None("None"),
    Wallpaper("Wallpaper"),
    AlbumArt("Album art"),
    Custom("Custom"),
}

class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences("speed_settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<SpeedSettings> = _state.asStateFlow()

    fun update(transform: (SpeedSettings) -> SpeedSettings) {
        val next = transform(_state.value)
        _state.value = next
        prefs.edit()
            .putBoolean(K_LOW_DATA, next.lowData)
            .putBoolean(K_CACHE_URLS, next.cacheUrls)
            .putBoolean(K_RESOLVE_ON_PASTE, next.resolveOnPaste)
            .putBoolean(K_FAST_START, next.fastStart)
            .putBoolean(K_CHUNKED, next.chunkedRanges)
            .putBoolean(K_DISK_CACHE, next.diskCache)
            .putBoolean(K_SMALL_THUMBS, next.smallThumbnails)
            .putBoolean(K_PREWARM, next.prewarm)
            .putBoolean(K_DARK_THEME, next.darkTheme)
            .putString(K_ACCENT_MODE, next.accentMode.name)
            .putInt(K_ACCENT_COLOR, next.accentColor)
            .putFloat(K_SURFACE_TINT, next.surfaceTint)
            .putBoolean(K_SYNC_HISTORY, next.syncHistory)
            .putBoolean(K_NORMALIZE, next.normalizeVolume)
            .putBoolean(K_SKIP_SILENCE, next.skipSilence)
            .putInt(K_CROSSFADE, next.crossfadeSec)
            .putString(K_LYRICS_PROVIDERS, next.lyricsProviders.joinToString(",") { "${it.provider.name}:${if (it.enabled) 1 else 0}" })
            .putBoolean(K_PREFER_SYNCED, next.preferSyncedLyrics)
            .putBoolean(K_SHOW_EXPLORE, next.showExplore)
            .putBoolean(K_SHOW_LIKED, next.showLikedSongs)
            .putBoolean(K_SHOW_SPOTIFY_LIKED, next.showSpotifyLiked)
            .putBoolean(K_PLAYLIST_GRID, next.playlistGrid)
            .putBoolean(K_PLAYLIST_LARGE, next.playlistLarge)
            .putBoolean(K_DOWNLOAD_PLAYLIST, next.downloadOnPlaylistAdd)
            .putBoolean(K_DOWNLOAD_LIKE, next.downloadOnLike)
            .putString(K_NEW_PLAYLIST, next.newPlaylistHome)
            .putString(K_WHATS_NEW_SEEN, next.whatsNewSeen)
            .putString(K_BACKGROUND, next.backgroundStyle.name)
            .apply()
    }

    private fun read(): SpeedSettings {
        val d = SpeedSettings()
        return SpeedSettings(
            lowData = prefs.getBoolean(K_LOW_DATA, d.lowData),
            cacheUrls = prefs.getBoolean(K_CACHE_URLS, d.cacheUrls),
            resolveOnPaste = prefs.getBoolean(K_RESOLVE_ON_PASTE, d.resolveOnPaste),
            fastStart = prefs.getBoolean(K_FAST_START, d.fastStart),
            chunkedRanges = prefs.getBoolean(K_CHUNKED, d.chunkedRanges),
            diskCache = prefs.getBoolean(K_DISK_CACHE, d.diskCache),
            smallThumbnails = prefs.getBoolean(K_SMALL_THUMBS, d.smallThumbnails),
            prewarm = prefs.getBoolean(K_PREWARM, d.prewarm),
            darkTheme = prefs.getBoolean(K_DARK_THEME, d.darkTheme),
            accentMode = AccentMode.entries.firstOrNull { it.name == prefs.getString(K_ACCENT_MODE, null) }
                ?: d.accentMode,
            accentColor = prefs.getInt(K_ACCENT_COLOR, d.accentColor),
            surfaceTint = prefs.getFloat(K_SURFACE_TINT, d.surfaceTint),
            syncHistory = prefs.getBoolean(K_SYNC_HISTORY, d.syncHistory),
            normalizeVolume = prefs.getBoolean(K_NORMALIZE, d.normalizeVolume),
            skipSilence = prefs.getBoolean(K_SKIP_SILENCE, d.skipSilence),
            crossfadeSec = prefs.getInt(K_CROSSFADE, d.crossfadeSec),
            lyricsProviders = parseProviders(prefs.getString(K_LYRICS_PROVIDERS, null)) ?: d.lyricsProviders,
            preferSyncedLyrics = prefs.getBoolean(K_PREFER_SYNCED, d.preferSyncedLyrics),
            showExplore = prefs.getBoolean(K_SHOW_EXPLORE, d.showExplore),
            showLikedSongs = prefs.getBoolean(K_SHOW_LIKED, d.showLikedSongs),
            showSpotifyLiked = prefs.getBoolean(K_SHOW_SPOTIFY_LIKED, d.showSpotifyLiked),
            playlistGrid = prefs.getBoolean(K_PLAYLIST_GRID, d.playlistGrid),
            playlistLarge = prefs.getBoolean(K_PLAYLIST_LARGE, d.playlistLarge),
            downloadOnPlaylistAdd = prefs.getBoolean(K_DOWNLOAD_PLAYLIST, d.downloadOnPlaylistAdd),
            downloadOnLike = prefs.getBoolean(K_DOWNLOAD_LIKE, d.downloadOnLike),
            newPlaylistHome = prefs.getString(K_NEW_PLAYLIST, null),
            whatsNewSeen = prefs.getString(K_WHATS_NEW_SEEN, null),
            backgroundStyle = BackgroundStyle.entries.firstOrNull { it.name == prefs.getString(K_BACKGROUND, null) }
                ?: d.backgroundStyle,
        )
    }

    /** "LrcLib:1,KuGou:0"; providers added in a later version join the end, switched on. */
    private fun parseProviders(raw: String?): List<ProviderSetting>? {
        if (raw.isNullOrBlank()) return null
        val saved = raw.split(",").mapNotNull { part ->
            val provider = LyricsProvider.entries.firstOrNull { it.name == part.substringBefore(":") } ?: return@mapNotNull null
            ProviderSetting(provider, part.substringAfter(":", "1") != "0")
        }.distinctBy { it.provider }
        return saved + LyricsProvider.entries.filter { p -> saved.none { it.provider == p } }.map { ProviderSetting(it, true) }
    }

    private companion object {
        const val K_LOW_DATA = "lowData"
        const val K_CACHE_URLS = "cacheUrls"
        const val K_RESOLVE_ON_PASTE = "resolveOnPaste"
        const val K_FAST_START = "fastStart"
        const val K_CHUNKED = "chunkedRanges"
        const val K_DISK_CACHE = "diskCache"
        const val K_SMALL_THUMBS = "smallThumbnails"
        const val K_PREWARM = "prewarm"
        const val K_DARK_THEME = "darkTheme"
        const val K_ACCENT_MODE = "accentMode"
        const val K_ACCENT_COLOR = "accentColor"
        const val K_SURFACE_TINT = "surfaceTint"
        const val K_SYNC_HISTORY = "syncHistory"
        const val K_NORMALIZE = "normalizeVolume"
        const val K_SKIP_SILENCE = "skipSilence"
        const val K_CROSSFADE = "crossfadeSec"
        const val K_LYRICS_PROVIDERS = "lyricsProviders"
        const val K_PREFER_SYNCED = "preferSyncedLyrics"
        const val K_SHOW_EXPLORE = "showExplore"
        const val K_SHOW_LIKED = "showLikedSongs"
        const val K_SHOW_SPOTIFY_LIKED = "showSpotifyLiked"
        const val K_PLAYLIST_GRID = "playlistGrid"
        const val K_PLAYLIST_LARGE = "playlistLarge"
        const val K_DOWNLOAD_PLAYLIST = "downloadOnPlaylistAdd"
        const val K_DOWNLOAD_LIKE = "downloadOnLike"
        const val K_NEW_PLAYLIST = "newPlaylistHome"
        const val K_WHATS_NEW_SEEN = "whatsNewSeen"
        const val K_BACKGROUND = "backgroundStyle"
    }
}
