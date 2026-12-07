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
    /** Where Home's recommendations come from. Spotify only counts while signed in to it. */
    val homeFeed: HomeFeed = HomeFeed.YouTube,
    /** The Liked songs row in the Library. */
    val showLikedSongs: Boolean = true,
    val showSpotifyLiked: Boolean = true,
    /** The playing song's title in song rows fades into the accent colour. */
    val accentSongTitles: Boolean = true,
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
    /** How heavily the theme colour covers the app background, in %: 50 is each style's usual. */
    val backgroundTint: Int = 50,
    /** How blurred the app background's picture is, in %: 50 is the usual. */
    val backgroundBlur: Int = 50,
    /** Where the last new playlist was made: "local", "youtube" or "spotify". */
    val newPlaylistHome: String? = null,
    /** The newest What's new entry the user has opened the list since ("version@date"). */
    val whatsNewSeen: String? = null,
    /** How the full player's seek bar is drawn. */
    val playerSlider: PlayerSliderStyle = PlayerSliderStyle.Wavy,
    /** The seek bar's line thickness, in dp. */
    val playerSliderThickness: Int = 5,
    /** The thin progress line under the mini player's song name. */
    val miniProgress: Boolean = true,
    /** Play/pause morphs between its two shapes instead of switching at once. */
    val animatePlayPause: Boolean = true,
    /** The skip buttons' triangles slide along when pressed. */
    val animateSkip: Boolean = true,
    /** Skip buttons as a triangle and a bar instead of two triangles. */
    val classicSkipIcons: Boolean = true,
    /** "Now Playing" and the playlist name above the player's artwork. */
    val playerHeader: Boolean = true,
    /** Swiping the player's artwork sideways changes song. */
    val artSwipe: Boolean = true,
    val playButton: PlayButtonStyle = PlayButtonStyle.Filled,
    /** The lyrics page's own seek bar, thickness and play button. */
    val lyricsSlider: PlayerSliderStyle = PlayerSliderStyle.Wavy,
    val lyricsSliderThickness: Int = 5,
    val lyricsPlayButton: PlayButtonStyle = PlayButtonStyle.Icon,
    /** The song's art, title and artist above the lyrics; off, only a floating back button. */
    val lyricsHeader: Boolean = true,
    /** The player's seek bar in the accent colour. */
    val playerSliderAccent: Boolean = true,
    /** The lyrics page's seek bar and play button in the accent colour. */
    val lyricsSliderAccent: Boolean = true,
    val lyricsPlayAccent: Boolean = true,
    /** The lyrics page shares the player's seek bar / play button settings instead of its own. */
    val lyricsSliderSync: Boolean = false,
    val lyricsPlaySync: Boolean = false,
    /** The sung lyric line in the accent colour. */
    val lyricsAccentText: Boolean = true,
    /** The full player background's darkening, in %: over the blurred art, and over the colours. */
    val playerArtTint: Int = 52,
    val playerColorsTint: Int = 42,
    /** How far the blurred art is zoomed in behind the full player, in %. */
    val playerArtZoom: Int = 116,
    /** How blurred the art is behind the full player, in %. */
    val playerArtBlur: Int = 60,
    /** How many colour patches the full player's gradient background has. */
    val playerColorsStages: Int = 3,
    /** The mini player's background, the same controls as the full player's. */
    val miniArtTint: Int = 42,
    val miniArtBlur: Int = 40,
    val miniArtZoom: Int = 108,
    val miniColorsTint: Int = 42,
    val miniColorsStages: Int = 3,
    /** The play button in the accent colour (when there is one): its fill, or the icon itself. */
    val playerMatchAccent: Boolean = true,
    /** The codec and bitrate badge under the seek bar. */
    val showQualityBadge: Boolean = true,
    /** Double tap the player's artwork to like the song. */
    val doubleTapLike: Boolean = false,
    /** The bottom bar's left side: three icon buttons ([footerButtons]) instead of the loop pill. */
    val footerThree: Boolean = false,
    val footerButtons: List<FooterButton> = listOf(FooterButton.Shuffle, FooterButton.Loop, FooterButton.Like),
    /** Parts of the mini player drawn in the accent colour (when there is one). */
    val miniAccentTitle: Boolean = false,
    val miniAccentProgress: Boolean = true,
    val miniAccentPlay: Boolean = false,
    /** The mini player's corners. */
    val miniRounding: MiniRounding = MiniRounding.Full,
    /** Behind the full player: the art blurred, its colours, or plain. */
    val playerBackground: BackgroundStyle = BackgroundStyle.Artwork,
    /** Behind the mini player, the same choices. */
    val miniBackground: BackgroundStyle = BackgroundStyle.Artwork,
)

/** The service Home's recommended rows come from. */
enum class HomeFeed { YouTube, Spotify }

/** The full player's seek bar. */
enum class PlayerSliderStyle(val label: String, val defaultThickness: Int) {
    Flat("Flat", 9),
    Wavy("Wavy", 3),
    Classic("Classic", 4),
}

/** The mini player's corners: a full pill, or a softly rounded card. */
/** The full player's play/pause button. */
enum class PlayButtonStyle(val label: String) {
    Icon("Icon"),
    Filled("Filled"),
    IconText("Icon + text"),
}

/** The most colour stages a gradient background can have (one per artwork sample point). */
const val MAX_STAGES = 9

/** What a button on the left of the full player's bottom bar does. */
enum class FooterButton(val label: String) {
    Shuffle("Shuffle"),
    Radio("Radio"),
    Like("Like"),
    Loop("Loop"),
    SleepTimer("Sleep timer"),
    Lyrics("Lyrics"),
    Queue("Queue"),
}

enum class MiniRounding(val label: String) {
    Full("Full"),
    Slight("Slight"),
}

/** Seek bar thickness range, in dp. */
const val MIN_SLIDER_THICKNESS = 2
const val MAX_SLIDER_THICKNESS = 14

/** One lyrics provider's place in the order, and whether it's used. */
data class ProviderSetting(val provider: LyricsProvider, val enabled: Boolean)

/** The app background behind every page. With nothing playing, the art styles show a smoke image. */
enum class BackgroundStyle(val label: String) {
    Artwork("Blurred"),
    Colors("Gradient"),
    Solid("None"),
    /** The smoke picture recoloured to the accent's hue. Only offered for the app background. */
    Accent("Accent"),
}

/** Where the accent colour comes from. */
enum class AccentMode(val label: String) {
    None("None"),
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
            .putString(K_HOME_FEED, next.homeFeed.name)
            .putBoolean(K_SHOW_LIKED, next.showLikedSongs)
            .putBoolean(K_SHOW_SPOTIFY_LIKED, next.showSpotifyLiked)
            .putBoolean(K_PLAYLIST_GRID, next.playlistGrid)
            .putBoolean(K_ACCENT_SONG_TITLES, next.accentSongTitles)
            .putBoolean(K_PLAYLIST_LARGE, next.playlistLarge)
            .putBoolean(K_DOWNLOAD_PLAYLIST, next.downloadOnPlaylistAdd)
            .putBoolean(K_DOWNLOAD_LIKE, next.downloadOnLike)
            .putString(K_NEW_PLAYLIST, next.newPlaylistHome)
            .putString(K_WHATS_NEW_SEEN, next.whatsNewSeen)
            .putString(K_BACKGROUND, next.backgroundStyle.name)
            .putInt(K_BACKGROUND_TINT, next.backgroundTint)
            .putInt(K_BACKGROUND_BLUR, next.backgroundBlur)
            .putString(K_PLAYER_SLIDER, next.playerSlider.name)
            .putInt(K_SLIDER_THICKNESS, next.playerSliderThickness)
            .putBoolean(K_MINI_PROGRESS, next.miniProgress)
            .putBoolean(K_ANIM_PLAY_PAUSE, next.animatePlayPause)
            .putBoolean(K_ANIM_SKIP, next.animateSkip)
            .putBoolean(K_CLASSIC_SKIP, next.classicSkipIcons)
            .putBoolean(K_PLAYER_HEADER, next.playerHeader)
            .putBoolean(K_ART_SWIPE, next.artSwipe)
            .putString(K_PLAY_BUTTON, next.playButton.name)
            .putString(K_LYRICS_SLIDER, next.lyricsSlider.name)
            .putInt(K_LYRICS_THICKNESS, next.lyricsSliderThickness)
            .putString(K_LYRICS_PLAY_BUTTON, next.lyricsPlayButton.name)
            .putBoolean(K_LYRICS_HEADER, next.lyricsHeader)
            .putBoolean(K_PLAYER_SLIDER_ACCENT, next.playerSliderAccent)
            .putBoolean(K_LYRICS_SLIDER_ACCENT, next.lyricsSliderAccent)
            .putBoolean(K_LYRICS_PLAY_ACCENT, next.lyricsPlayAccent)
            .putBoolean(K_LYRICS_SLIDER_SYNC, next.lyricsSliderSync)
            .putBoolean(K_LYRICS_PLAY_SYNC, next.lyricsPlaySync)
            .putBoolean(K_LYRICS_ACCENT_TEXT, next.lyricsAccentText)
            .putInt(K_ART_TINT, next.playerArtTint)
            .putInt(K_COLORS_TINT, next.playerColorsTint)
            .putInt(K_ART_ZOOM, next.playerArtZoom)
            .putInt(K_ART_BLUR, next.playerArtBlur)
            .putInt(K_COLORS_STAGES, next.playerColorsStages)
            .putInt(K_MINI_ART_TINT, next.miniArtTint)
            .putInt(K_MINI_ART_BLUR, next.miniArtBlur)
            .putInt(K_MINI_ART_ZOOM, next.miniArtZoom)
            .putInt(K_MINI_COLORS_TINT, next.miniColorsTint)
            .putInt(K_MINI_COLORS_STAGES, next.miniColorsStages)
            .putBoolean(K_QUALITY_BADGE, next.showQualityBadge)
            .putBoolean(K_PLAYER_ACCENT, next.playerMatchAccent)
            .putBoolean(K_DOUBLE_TAP_LIKE, next.doubleTapLike)
            .putBoolean(K_FOOTER_THREE, next.footerThree)
            .putString(K_FOOTER_BUTTONS, next.footerButtons.joinToString(",") { it.name })
            .putString(K_MINI_ROUNDING, next.miniRounding.name)
            .putBoolean(K_MINI_ACCENT_TITLE, next.miniAccentTitle)
            .putBoolean(K_MINI_ACCENT_PROGRESS, next.miniAccentProgress)
            .putBoolean(K_MINI_ACCENT_PLAY, next.miniAccentPlay)
            .putString(K_PLAYER_BG, next.playerBackground.name)
            .putString(K_MINI_BG, next.miniBackground.name)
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
            homeFeed = HomeFeed.entries.firstOrNull { it.name == prefs.getString(K_HOME_FEED, null) } ?: d.homeFeed,
            showLikedSongs = prefs.getBoolean(K_SHOW_LIKED, d.showLikedSongs),
            showSpotifyLiked = prefs.getBoolean(K_SHOW_SPOTIFY_LIKED, d.showSpotifyLiked),
            playlistGrid = prefs.getBoolean(K_PLAYLIST_GRID, d.playlistGrid),
            accentSongTitles = prefs.getBoolean(K_ACCENT_SONG_TITLES, d.accentSongTitles),
            playlistLarge = prefs.getBoolean(K_PLAYLIST_LARGE, d.playlistLarge),
            downloadOnPlaylistAdd = prefs.getBoolean(K_DOWNLOAD_PLAYLIST, d.downloadOnPlaylistAdd),
            downloadOnLike = prefs.getBoolean(K_DOWNLOAD_LIKE, d.downloadOnLike),
            newPlaylistHome = prefs.getString(K_NEW_PLAYLIST, null),
            whatsNewSeen = prefs.getString(K_WHATS_NEW_SEEN, null),
            backgroundStyle = BackgroundStyle.entries.firstOrNull { it.name == prefs.getString(K_BACKGROUND, null) }
                ?: d.backgroundStyle,
            backgroundTint = prefs.getInt(K_BACKGROUND_TINT, d.backgroundTint).coerceIn(0, 100),
            backgroundBlur = prefs.getInt(K_BACKGROUND_BLUR, d.backgroundBlur).coerceIn(0, 100),
            playerSlider = PlayerSliderStyle.entries.firstOrNull { it.name == prefs.getString(K_PLAYER_SLIDER, null) }
                ?: d.playerSlider,
            playerSliderThickness = prefs.getInt(K_SLIDER_THICKNESS, d.playerSliderThickness)
                .coerceIn(MIN_SLIDER_THICKNESS, MAX_SLIDER_THICKNESS),
            miniProgress = prefs.getBoolean(K_MINI_PROGRESS, d.miniProgress),
            animatePlayPause = prefs.getBoolean(K_ANIM_PLAY_PAUSE, d.animatePlayPause),
            animateSkip = prefs.getBoolean(K_ANIM_SKIP, d.animateSkip),
            classicSkipIcons = prefs.getBoolean(K_CLASSIC_SKIP, d.classicSkipIcons),
            playerHeader = prefs.getBoolean(K_PLAYER_HEADER, d.playerHeader),
            artSwipe = prefs.getBoolean(K_ART_SWIPE, d.artSwipe),
            playButton = PlayButtonStyle.entries.firstOrNull { it.name == prefs.getString(K_PLAY_BUTTON, null) }
                ?: d.playButton,
            lyricsSlider = PlayerSliderStyle.entries.firstOrNull { it.name == prefs.getString(K_LYRICS_SLIDER, null) }
                ?: d.lyricsSlider,
            lyricsSliderThickness = prefs.getInt(K_LYRICS_THICKNESS, d.lyricsSliderThickness)
                .coerceIn(MIN_SLIDER_THICKNESS, MAX_SLIDER_THICKNESS),
            lyricsPlayButton = PlayButtonStyle.entries.firstOrNull { it.name == prefs.getString(K_LYRICS_PLAY_BUTTON, null) }
                ?: d.lyricsPlayButton,
            lyricsHeader = prefs.getBoolean(K_LYRICS_HEADER, d.lyricsHeader),
            playerSliderAccent = prefs.getBoolean(K_PLAYER_SLIDER_ACCENT, d.playerSliderAccent),
            lyricsSliderAccent = prefs.getBoolean(K_LYRICS_SLIDER_ACCENT, d.lyricsSliderAccent),
            lyricsPlayAccent = prefs.getBoolean(K_LYRICS_PLAY_ACCENT, d.lyricsPlayAccent),
            lyricsSliderSync = prefs.getBoolean(K_LYRICS_SLIDER_SYNC, d.lyricsSliderSync),
            lyricsPlaySync = prefs.getBoolean(K_LYRICS_PLAY_SYNC, d.lyricsPlaySync),
            lyricsAccentText = prefs.getBoolean(K_LYRICS_ACCENT_TEXT, d.lyricsAccentText),
            playerArtTint = prefs.getInt(K_ART_TINT, d.playerArtTint).coerceIn(0, 90),
            playerColorsTint = prefs.getInt(K_COLORS_TINT, d.playerColorsTint).coerceIn(0, 90),
            playerArtZoom = prefs.getInt(K_ART_ZOOM, d.playerArtZoom).coerceIn(100, 200),
            playerArtBlur = prefs.getInt(K_ART_BLUR, d.playerArtBlur).coerceIn(0, 100),
            playerColorsStages = prefs.getInt(K_COLORS_STAGES, d.playerColorsStages).coerceIn(2, MAX_STAGES),
            miniArtTint = prefs.getInt(K_MINI_ART_TINT, d.miniArtTint).coerceIn(0, 90),
            miniArtBlur = prefs.getInt(K_MINI_ART_BLUR, d.miniArtBlur).coerceIn(0, 100),
            miniArtZoom = prefs.getInt(K_MINI_ART_ZOOM, d.miniArtZoom).coerceIn(100, 200),
            miniColorsTint = prefs.getInt(K_MINI_COLORS_TINT, d.miniColorsTint).coerceIn(0, 90),
            miniColorsStages = prefs.getInt(K_MINI_COLORS_STAGES, d.miniColorsStages).coerceIn(2, MAX_STAGES),
            showQualityBadge = prefs.getBoolean(K_QUALITY_BADGE, d.showQualityBadge),
            playerMatchAccent = prefs.getBoolean(K_PLAYER_ACCENT, d.playerMatchAccent),
            doubleTapLike = prefs.getBoolean(K_DOUBLE_TAP_LIKE, d.doubleTapLike),
            footerThree = prefs.getBoolean(K_FOOTER_THREE, d.footerThree),
            footerButtons = prefs.getString(K_FOOTER_BUTTONS, null)
                ?.split(",")
                ?.mapNotNull { n -> FooterButton.entries.firstOrNull { it.name == n } }
                ?.takeIf { it.size == 3 }
                ?: d.footerButtons,
            miniAccentTitle = prefs.getBoolean(K_MINI_ACCENT_TITLE, d.miniAccentTitle),
            miniAccentProgress = prefs.getBoolean(K_MINI_ACCENT_PROGRESS, d.miniAccentProgress),
            miniAccentPlay = prefs.getBoolean(K_MINI_ACCENT_PLAY, d.miniAccentPlay),
            miniRounding = MiniRounding.entries.firstOrNull { it.name == prefs.getString(K_MINI_ROUNDING, null) }
                ?: d.miniRounding,
            playerBackground = BackgroundStyle.entries.firstOrNull { it.name == prefs.getString(K_PLAYER_BG, null) }
                ?: d.playerBackground,
            miniBackground = BackgroundStyle.entries.firstOrNull { it.name == prefs.getString(K_MINI_BG, null) }
                ?: d.miniBackground,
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
        const val K_HOME_FEED = "homeFeed"
        const val K_SHOW_LIKED = "showLikedSongs"
        const val K_SHOW_SPOTIFY_LIKED = "showSpotifyLiked"
        const val K_PLAYLIST_GRID = "playlistGrid"
        const val K_ACCENT_SONG_TITLES = "accentSongTitles"
        const val K_PLAYLIST_LARGE = "playlistLarge"
        const val K_DOWNLOAD_PLAYLIST = "downloadOnPlaylistAdd"
        const val K_DOWNLOAD_LIKE = "downloadOnLike"
        const val K_NEW_PLAYLIST = "newPlaylistHome"
        const val K_WHATS_NEW_SEEN = "whatsNewSeen"
        const val K_BACKGROUND = "backgroundStyle"
        const val K_BACKGROUND_TINT = "backgroundTint"
        const val K_BACKGROUND_BLUR = "backgroundBlur"
        const val K_PLAYER_SLIDER = "playerSlider"
        const val K_SLIDER_THICKNESS = "playerSliderThickness"
        const val K_MINI_PROGRESS = "miniProgress"
        const val K_ANIM_PLAY_PAUSE = "animatePlayPause"
        const val K_ANIM_SKIP = "animateSkip"
        const val K_CLASSIC_SKIP = "classicSkipIcons"
        const val K_PLAYER_HEADER = "playerHeader"
        const val K_ART_SWIPE = "artSwipe"
        const val K_PLAY_BUTTON = "playButton"
        const val K_LYRICS_SLIDER = "lyricsSlider"
        const val K_LYRICS_THICKNESS = "lyricsSliderThickness"
        const val K_LYRICS_PLAY_BUTTON = "lyricsPlayButton"
        const val K_LYRICS_HEADER = "lyricsHeader"
        const val K_PLAYER_SLIDER_ACCENT = "playerSliderAccent"
        const val K_LYRICS_SLIDER_ACCENT = "lyricsSliderAccent"
        const val K_LYRICS_PLAY_ACCENT = "lyricsPlayAccent"
        const val K_LYRICS_SLIDER_SYNC = "lyricsSliderSync"
        const val K_LYRICS_PLAY_SYNC = "lyricsPlaySync"
        const val K_LYRICS_ACCENT_TEXT = "lyricsAccentText"
        const val K_ART_TINT = "playerArtTint"
        const val K_COLORS_TINT = "playerColorsTint"
        const val K_ART_ZOOM = "playerArtZoom"
        const val K_ART_BLUR = "playerArtBlur"
        const val K_COLORS_STAGES = "playerColorsStages"
        const val K_MINI_ART_TINT = "miniArtTint"
        const val K_MINI_ART_BLUR = "miniArtBlur"
        const val K_MINI_ART_ZOOM = "miniArtZoom"
        const val K_MINI_COLORS_TINT = "miniColorsTint"
        const val K_MINI_COLORS_STAGES = "miniColorsStages"
        const val K_QUALITY_BADGE = "showQualityBadge"
        const val K_PLAYER_ACCENT = "playerMatchAccent"
        const val K_DOUBLE_TAP_LIKE = "doubleTapLike"
        const val K_FOOTER_THREE = "footerThree"
        const val K_FOOTER_BUTTONS = "footerButtons"
        const val K_MINI_ROUNDING = "miniRounding"
        const val K_MINI_ACCENT_TITLE = "miniAccentTitle"
        const val K_MINI_ACCENT_PROGRESS = "miniAccentProgress"
        const val K_MINI_ACCENT_PLAY = "miniAccentPlay"
        const val K_PLAYER_BG = "playerBackground"
        const val K_MINI_BG = "miniBackground"
    }
}
