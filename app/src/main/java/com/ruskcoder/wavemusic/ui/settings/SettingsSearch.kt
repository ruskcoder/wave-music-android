package com.ruskcoder.wavemusic.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruskcoder.wavemusic.ui.components.EmptyState
import com.ruskcoder.wavemusic.ui.components.GlassPanel
import com.ruskcoder.wavemusic.ui.components.Icons
import com.ruskcoder.wavemusic.ui.components.WaveIcon
import com.ruskcoder.wavemusic.ui.components.controlTint
import com.ruskcoder.wavemusic.ui.nav.Route
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors

/*
 * Search across every settings page, from the search button in the Options bar. Each setting is
 * listed here with the page it lives on; a result opens that page.
 */

/** One searchable setting: its title, the pages leading to it, and the page it's on. */
internal class SettingEntry(
    val title: String,
    /** The page path, top first: "Appearance", "Player". */
    val path: List<String>,
    val icon: Int,
    val route: Route,
    /** Other words it should be found by. */
    val keywords: String = "",
) {
    /** All of it in lower case, for matching. */
    val haystack = (listOf(title) + path + keywords).joinToString(" ").lowercase()
    /** Its separate words, for matching close spellings. */
    val words = haystack.split(Regex("[^a-z0-9.]+")).filter { it.isNotEmpty() }.toSet()
}

/** Words people use for the same thing: a query word also finds settings with its partners. */
private val Synonyms: List<Set<String>> = listOf(
    setOf("color", "colour", "accent", "tint"),
    setOf("dark", "night", "theme"),
    setOf("sound", "audio", "volume"),
    setOf("progress", "seek", "slider", "scrubber", "timeline"),
    setOf("art", "artwork", "cover", "album"),
    setOf("delete", "remove", "clear", "erase"),
    setOf("login", "sign", "account", "logout"),
    setOf("offline", "download", "downloads", "save"),
    setOf("speed", "fast", "loading", "buffer"),
    setOf("look", "appearance", "style", "design"),
    setOf("gap", "gapless", "crossfade", "fade"),
    setOf("data", "quality", "bitrate"),
    setOf("wallpaper", "background", "backdrop"),
    setOf("text", "words", "lyrics", "karaoke"),
    setOf("loud", "loudness", "normalization", "normalize"),
)

/** Edits (insert, delete, change) to turn [a] into [b], stopping early past [max]. */
private fun distance(a: String, b: String, max: Int): Int {
    if (kotlin.math.abs(a.length - b.length) > max) return max + 1
    var prev = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        val cur = IntArray(b.length + 1)
        cur[0] = i
        var best = cur[0]
        for (j in 1..b.length) {
            cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            best = minOf(best, cur[j])
        }
        if (best > max) return max + 1
        prev = cur
    }
    return prev[b.length]
}

/**
 * How well one typed word matches [entry]: 0 found as typed, 1 a word starts with it, 2 a word
 * a typo away (one slip in a short word, two in a long one), 3 through a synonym; null no match.
 */
private fun wordScore(word: String, entry: SettingEntry): Int? {
    if (word in entry.haystack) return 0
    if (entry.words.any { it.startsWith(word) }) return 1
    if (word.length >= 4) {
        val slips = if (word.length >= 7) 2 else 1
        // Against whole words, and against a word's start as long as what's typed so far.
        if (entry.words.any { distance(word, it, slips) <= slips || (it.length > word.length && distance(word, it.take(word.length), slips) <= slips) }) return 2
    }
    val partners = Synonyms.filter { set -> set.any { it == word || (word.length >= 4 && distance(word, it, 1) <= 1) } }.flatten()
    if (partners.any { p -> entry.words.any { it.startsWith(p) } }) return 3
    return null
}

/** Every setting, page by page, in the order the pages show them. */
internal val settingsIndex: List<SettingEntry> = buildList {
    fun page(path: List<String>, route: Route, icon: Int, vararg items: Pair<String, String>) {
        items.forEach { (title, keywords) -> add(SettingEntry(title, path, icon, route, keywords)) }
    }

    // The pages themselves, so a page can be found by its name.
    add(SettingEntry("YouTube Music", listOf("Account"), Icons.User, Route.Accounts, "google sign in youtube ytm"))
    add(SettingEntry("Spotify", listOf("Account"), Icons.User, Route.Spotify, "sign in"))
    add(SettingEntry("Appearance", emptyList(), Icons.Palette, Route.Appearance, "look theme colors"))
    add(SettingEntry("Playback", emptyList(), Icons.AudioLines, Route.Playback, "sound audio"))
    add(SettingEntry("Downloads", emptyList(), Icons.Download, Route.DownloadSettings, "offline"))
    add(SettingEntry("Lyrics", emptyList(), Icons.Lyrics, Route.Lyrics, "providers"))
    add(SettingEntry("Recommended", emptyList(), Icons.Sparkles, Route.Recommended, "home feed"))
    add(SettingEntry("Scrobbling", emptyList(), Icons.TrendingUp, Route.Scrobbling, "listenbrainz last.fm lastfm"))
    add(SettingEntry("Discord", emptyList(), Icons.Gamepad, Route.Discord, "rich presence status"))
    add(SettingEntry("Backup and restore", emptyList(), Icons.DatabaseBackup, Route.Backup, "export import"))
    add(SettingEntry("Developer", emptyList(), Icons.Code, Route.Developer, "debug"))
    add(SettingEntry("What's new", emptyList(), Icons.Info, Route.WhatsNew, "changelog release notes"))
    add(SettingEntry("Stats", emptyList(), Icons.Stats, Route.Stats, "wrapped history recently played top songs minutes year"))

    page(
        listOf("Appearance"), Route.Appearance, Icons.Palette,
        "Accent color" to "album art custom none colour",
        "Dark theme" to "light mode night",
        "App background" to "tint blur artwork smoke wallpaper",
        "Animate play/pause icons" to "animation morph",
        "Animate skip icon" to "animation next",
        "Classic skip icon" to "next previous",
        "Match active song title with accent color" to "playing colour",
        "Playlist grid or list" to "playlists page layout library",
        "Playlist size" to "compact large playlists page",
    )
    page(
        listOf("Appearance", "Player"), Route.PlayerAppearance, Icons.Disc,
        "Background" to "artwork colors solid tint blur zoom stages",
        "Seek bar style" to "progress wavy flat classic slider",
        "Seek bar thickness" to "progress slider",
        "Match seek bar with accent color" to "progress colour",
        "Play button style" to "pause filled icon text",
        "Match play button with accent color" to "pause colour",
        "Now Playing header" to "layout",
        "Swipe artwork to change song" to "gesture skip",
        "Double tap artwork to like" to "gesture heart",
        "Quality badge" to "codec bitrate opus",
        "Bottom bar buttons" to "loop shuffle like footer",
    )
    page(
        listOf("Appearance", "Mini player"), Route.MiniPlayerAppearance, Icons.Music,
        "Background" to "artwork colors solid tint blur zoom",
        "Progress bar" to "mini",
        "Rounding" to "corners shape",
        "Match title with accent color" to "mini colour",
        "Match progress bar with accent color" to "mini colour",
        "Match play button with accent color" to "mini colour",
    )
    page(
        listOf("Appearance", "Lyrics"), Route.LyricsAppearance, Icons.Lyrics,
        "Above the lyrics" to "header song details back button",
        "Match lyrics color with accent" to "colour",
        "Seek bar style" to "lyrics progress wavy flat sync with player",
        "Play button style" to "lyrics pause sync with player",
    )
    page(
        listOf("Playback"), Route.Playback, Icons.AudioLines,
        "Volume normalization" to "loudness",
        "Skip silence" to "gaps",
        "Crossfade" to "fade gapless",
        *qualityOptions.map { it.title to "quality data" }.toTypedArray(),
        *speedOptions.map { it.title to "loading speed" }.toTypedArray(),
        "Clear URL and audio caches" to "storage",
    )
    page(
        listOf("Downloads"), Route.DownloadSettings, Icons.Download,
        "Auto-download on add to playlist" to "offline",
        "Auto-download on like" to "offline",
    )
    page(
        listOf("Lyrics"), Route.Lyrics, Icons.Lyrics,
        "Prefer synced lyrics" to "word line",
        "Lyrics providers" to "lrclib kugou betterlyrics youtube order",
        "Detect lyrics offset" to "whisper timing auto",
    )
    page(
        listOf("Recommended"), Route.Recommended, Icons.Sparkles,
        "Home feed" to "spotify yt music youtube",
        "Moods & genres and Charts" to "explore",
    )
    page(
        listOf("YouTube Music"), Route.Accounts, Icons.User,
        "Google account" to "sign in",
        "Liked songs auto playlist" to "likes",
        "Sync watch history" to "history",
        "Sign out" to "log out",
    )
    page(
        listOf("Spotify"), Route.Spotify, Icons.User,
        "Like songs on Spotify too" to "sync likes",
        "Spotify liked songs auto playlist" to "likes",
        "Blend" to "invitation join link",
    )
    page(
        listOf("Scrobbling"), Route.Scrobbling, Icons.TrendingUp,
        "ListenBrainz" to "connect",
        "Last.fm" to "lastfm connect",
    )
    page(
        listOf("Discord"), Route.Discord, Icons.Gamepad,
        "Show what you're listening to" to "rich presence status",
        "Application ID" to "client",
    )
    page(
        listOf("Backup and restore"), Route.Backup, Icons.DatabaseBackup,
        "Back up" to "export save",
        "Restore from backup" to "import",
    )
    page(
        listOf("Developer"), Route.Developer, Icons.Code,
        "Playback test" to "video id",
        "Stream stats" to "debug",
    )
}

/**
 * The settings matching [query]: every word has to appear somewhere in a setting (its title, its
 * pages or its other words). Titles starting with the query come first, then titles containing it.
 */
internal fun searchSettings(query: String): List<SettingEntry> {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return emptyList()
    val words = q.split(Regex("\\s+"))
    return settingsIndex
        .mapNotNull { e ->
            val scores = words.map { wordScore(it, e) ?: return@mapNotNull null }
            val t = e.title.lowercase()
            // The title itself matching beats a match in its pages or other words.
            val titleRank = when {
                t.startsWith(q) -> 0
                q in t -> 1
                words.all { it in t } -> 2
                else -> 4
            }
            e to titleRank * 10 + scores.sum()
        }
        .sortedBy { it.second }
        .map { it.first }
}

/**
 * What the Options page shows while its search is open: the results grouped by the page they
 * live on, or, before anything is typed, every settings page to jump to.
 */
@Composable
internal fun SettingsSearchResults(query: String, onOpen: (SettingEntry) -> Unit) {
    val colors = LocalWaveColors.current
    if (query.isBlank()) {
        Hint("Search every setting, or jump to a page")
        Group("Pages") {
            settingsIndex.filter { it.path.isEmpty() || it.path == listOf("Account") }.forEach { e ->
                ResultRow(e, query = "", showPath = false, onClick = { onOpen(e) })
            }
        }
        return
    }
    val results = remember(query) { searchSettings(query) }
    if (results.isEmpty()) {
        EmptyState("No settings match \"${query.trim()}\"", "Try another word, like \"accent\" or \"lyrics\".")
        return
    }
    Hint(if (results.size == 1) "1 result" else "${results.size} results")
    // Grouped by the top page, in the order the pages are listed.
    results.groupBy { it.path.firstOrNull() ?: "Pages" }.forEach { (section, entries) ->
        Group(section) {
            entries.forEach { e -> ResultRow(e, query, showPath = true, onClick = { onOpen(e) }) }
        }
    }
    Spacer(Modifier.height(8.dp))
    Text(
        "Tap a result to open its page.",
        fontSize = 13.sp,
        color = colors.contentDim,
        modifier = Modifier.padding(horizontal = 32.dp),
    )
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        color = LocalWaveColors.current.contentDim,
        modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = 4.dp, bottom = 14.dp),
    )
}

/** A result: the setting's icon, its title with the typed words in the accent, and where it lives. */
@Composable
private fun ResultRow(entry: SettingEntry, query: String, showPath: Boolean, onClick: () -> Unit) {
    val colors = LocalWaveColors.current
    val title = remember(entry, query, colors.accent) { highlight(entry.title, query, SpanStyle(color = colors.accent)) }
    Row(
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 72.dp)
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 20.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(controlTint()), contentAlignment = Alignment.Center) {
            WaveIcon(entry.icon, size = 22.dp, tint = colors.content)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 18.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = colors.content)
            val where = if (showPath) entry.path.joinToString(" › ") else ""
            if (where.isNotEmpty()) {
                Text(where, fontSize = 13.sp, lineHeight = 17.sp, color = colors.contentDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        WaveIcon(Icons.ChevronRight, size = 22.dp, tint = colors.contentDim)
    }
}

/** [text] with each of [query]'s words picked out in [style]. */
private fun highlight(text: String, query: String, style: SpanStyle): AnnotatedString {
    val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return AnnotatedString(text)
    val lower = text.lowercase()
    val marked = BooleanArray(text.length)
    words.forEach { w ->
        var from = lower.indexOf(w)
        while (from >= 0) {
            for (i in from until from + w.length) marked[i] = true
            from = lower.indexOf(w, from + w.length)
        }
    }
    return buildAnnotatedString {
        var i = 0
        while (i < text.length) {
            val on = marked[i]
            var j = i
            while (j < text.length && marked[j] == on) j++
            if (on) withStyle(style.copy(fontWeight = FontWeight.SemiBold)) { append(text.substring(i, j)) } else append(text.substring(i, j))
            i = j
        }
    }
}
