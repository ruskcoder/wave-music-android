package dev.wave.music.data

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
)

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
        )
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
    }
}
