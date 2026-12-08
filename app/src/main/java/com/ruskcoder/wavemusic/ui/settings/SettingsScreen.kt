package com.ruskcoder.wavemusic.ui.settings

import com.ruskcoder.wavemusic.ui.menus.askText

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.ruskcoder.wavemusic.data.SpeedSettings
import com.ruskcoder.wavemusic.data.VideoIds
import com.ruskcoder.wavemusic.ui.Status
import com.ruskcoder.wavemusic.ui.UiState
import com.ruskcoder.wavemusic.ui.components.FrostedPage
import com.ruskcoder.wavemusic.ui.components.GlassPanel
import com.ruskcoder.wavemusic.ui.components.Icons
import com.ruskcoder.wavemusic.ui.components.PillButton
import com.ruskcoder.wavemusic.ui.components.WaveIcon
import com.ruskcoder.wavemusic.ui.components.controlTint
import com.ruskcoder.wavemusic.ui.nav.LocalApp
import com.ruskcoder.wavemusic.ui.nav.LocalNavEntry
import com.ruskcoder.wavemusic.ui.nav.Route
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt
import androidx.compose.runtime.setValue

/*
 * Settings, split into pages like BlueSync's: a frosted page per topic, rows grouped on inset
 * glass panels, an icon in a pale disc at the start of each row.
 */

@Composable
internal fun SettingsPage(title: String, contentPadding: PaddingValues, content: @Composable ColumnScope.() -> Unit) {
    val entry = LocalNavEntry.current
    val scroll = rememberScrollState()
    val fade = with(androidx.compose.ui.platform.LocalDensity.current) { 56.dp.toPx() }
    androidx.compose.runtime.SideEffect { entry?.title = title }
    androidx.compose.runtime.LaunchedEffect(scroll, entry) {
        androidx.compose.runtime.snapshotFlow { (scroll.value / fade).coerceIn(0f, 1f) }
            .collect { entry?.barSolid = it }
    }
    FrostedPage {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(top = contentPadding.calculateTopPadding() + 8.dp, bottom = contentPadding.calculateBottomPadding() + 32.dp),
            content = content,
        )
    }
}

@Composable
internal fun Group(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(bottom = 22.dp)) {
        if (title != null) {
            Text(
                title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = LocalWaveColors.current.accent,
                modifier = Modifier.padding(start = 32.dp, end = 32.dp, bottom = 10.dp),
            )
        }
        GlassPanel(shape = androidx.compose.foundation.shape.RoundedCornerShape(SettingsCorner), content = content)
    }
}

/**
 * A settings card's corner radius. A row is 72dp tall with a 44dp icon, so the icon's centre sits
 * 36dp in from the top; the row puts it 36dp in from the side too, making it the centre of the
 * card's rounded corner.
 */
private val SettingsCorner = 36.dp

@Composable
internal fun SettingsRow(
    title: String,
    icon: Int? = null,
    /** Only the Playback page uses these; every other row is its title alone. */
    description: String? = null,
    chevron: Boolean = false,
    destructive: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    /** A service's own logo, drawn in its colours in place of [icon]. */
    brand: Int? = null,
    onClick: (() -> Unit)? = null,
) {
    val colors = LocalWaveColors.current
    val color = if (destructive) Color(0xFFFF5A5F) else colors.content
    Row(
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 72.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(start = if (icon != null || brand != null) SettingsCorner - 22.dp else 20.dp, end = 20.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        if (brand != null) {
            androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(brand), null, Modifier.size(44.dp))
        } else if (icon != null) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(controlTint()), contentAlignment = Alignment.Center) {
                WaveIcon(icon, size = 22.dp, tint = color)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // Tight lines, so a title on two lines still fits the row's usual height.
            Text(title, fontSize = 18.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = color)
            if (description != null) Text(description, fontSize = 14.sp, lineHeight = 18.sp, color = colors.contentDim)
        }
        trailing?.invoke()
        if (chevron) WaveIcon(Icons.ChevronRight, size = 22.dp, tint = colors.contentDim)
    }
}

@Composable
internal fun ToggleRow(title: String, checked: Boolean, icon: Int? = null, description: String? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val colors = LocalWaveColors.current
    Box(Modifier.alpha(if (enabled) 1f else 0.4f)) {
    SettingsRow(
        title = title,
        icon = icon,
        description = description,
        trailing = {
            Switch(
                checked = checked,
                onCheckedChange = onChange,
                enabled = enabled,
                colors = SwitchDefaults.colors(
                    checkedTrackColor = colors.accent,
                    checkedThumbColor = colors.onAccent,
                    checkedBorderColor = colors.accent,
                    uncheckedTrackColor = controlTint(),
                ),
            )
        },
        onClick = if (enabled) ({ onChange(!checked) }) else null,
    )
    }
}

// ---- Home ----------------------------------------------------------------------------------------

@Composable
fun SettingsHomeScreen(contentPadding: PaddingValues) {
    val app = LocalApp.current
    val colors = LocalWaveColors.current
    val account by (app.player.getApplication<com.ruskcoder.wavemusic.WaveApp>()).account.info.collectAsState()
    val a = account
    val context = androidx.compose.ui.platform.LocalContext.current
    val settings by app.player.settings.collectAsStateWithLifecycle()
    val newest = androidx.compose.runtime.remember { com.ruskcoder.wavemusic.data.WhatsNew.entries(context).firstOrNull()?.key }
    val unread = newest != null && settings.whatsNewSeen != newest
    // What's new and History sit in the page bar, at its right edge.
    val entry = LocalNavEntry.current
    androidx.compose.runtime.SideEffect {
        entry?.actions = {
            WhatsNewButton(unread) { app.open(Route.WhatsNew) }
            com.ruskcoder.wavemusic.ui.components.IconCircle(Icons.History, onClick = { app.open(Route.History) }, tint = colors.content)
        }
    }
    androidx.compose.runtime.DisposableEffect(entry) { onDispose { entry?.actions = null } }
    // The search button in the bar opens a field there; the page then lists what matches.
    val query = com.ruskcoder.wavemusic.ui.screens.rememberPageSearch()
    androidx.compose.runtime.SideEffect { entry?.searchHint = "Search settings" }
    val searching = entry?.query != null
    SettingsPage("Options", contentPadding) {
        androidx.compose.animation.AnimatedContent(
            targetState = searching,
            transitionSpec = {
                (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220, delayMillis = 60)) togetherWith
                    androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160)))
                    .using(androidx.compose.animation.SizeTransform(clip = false))
            },
            label = "settingsSearch",
        ) { open ->
            if (open) {
                Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    // A result opens its page; the search stays, so back comes back to it.
                    SettingsSearchResults(query) { e -> app.open(e.route) }
                }
            } else {
                Column(Modifier.fillMaxWidth()) { SettingsHomeContent(app, a, colors) }
            }
        }
    }
}

@Composable
private fun SettingsHomeContent(
    app: com.ruskcoder.wavemusic.ui.nav.AppController,
    a: com.ruskcoder.wavemusic.data.innertube.AccountInfo?,
    colors: com.ruskcoder.wavemusic.ui.theme.WaveColors,
) {
    run {
        // Profile: a big centred avatar and name, as in BlueSync.
        Column(
            Modifier
                .fillMaxWidth()
                .padding(top = 36.dp, bottom = 30.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .size(124.dp)
                    .clip(CircleShape)
                    .background(colors.accent.copy(alpha = 0.55f))
                    .clickable { app.open(Route.Accounts) },
                contentAlignment = Alignment.Center,
            ) {
                val initial = a?.name?.trim()?.firstOrNull()?.uppercaseChar()
                when {
                    a?.photo != null -> AsyncImage(a.photo, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    initial != null -> Text(initial.toString(), fontSize = 60.sp, fontWeight = FontWeight.Medium, color = Color.White)
                    else -> WaveIcon(Icons.User, size = 54.dp, tint = Color.White)
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                a?.name ?: "Not signed in",
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                color = colors.content,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            a?.email?.let {
                Spacer(Modifier.height(2.dp))
                Text(it, fontSize = 14.sp, color = colors.contentDim)
            }
        }
        Group("Account") {
            SettingsRow("YouTube Music", brand = com.ruskcoder.wavemusic.R.drawable.ytm_logo, chevron = true) { app.open(Route.Accounts) }
            SettingsRow("Spotify", brand = com.ruskcoder.wavemusic.R.drawable.spotify_logo, chevron = true) { app.open(Route.Spotify) }
        }
        Group("Listening") {
            SettingsRow("Appearance", Icons.Palette, chevron = true) { app.open(Route.Appearance) }
            SettingsRow("Playback", Icons.AudioLines, chevron = true) { app.open(Route.Playback) }
            SettingsRow("Downloads", Icons.Download, chevron = true) { app.open(Route.DownloadSettings) }
            SettingsRow("Lyrics", Icons.Lyrics, chevron = true) { app.open(Route.Lyrics) }
        }
        Group("Personalize") {
            SettingsRow("Recommended", Icons.Sparkles, chevron = true) { app.open(Route.Recommended) }
        }
        Group("Integrations") {
            SettingsRow("Scrobbling", Icons.TrendingUp, chevron = true) { app.open(Route.Scrobbling) }
            SettingsRow("Discord", brand = com.ruskcoder.wavemusic.R.drawable.discord_logo, chevron = true) { app.open(Route.Discord) }
        }
        Group("Your data") {
            SettingsRow("Backup and restore", Icons.DatabaseBackup, chevron = true) { app.open(Route.Backup) }
        }
        Group("Advanced") {
            SettingsRow("Developer", Icons.Code, chevron = true) { app.open(Route.Developer) }
        }
    }
}

// ---- Appearance ----------------------------------------------------------------------------------

@Composable
fun AppearanceScreen(contentPadding: PaddingValues) {
    val app = LocalApp.current
    val settings by app.player.settings.collectAsStateWithLifecycle()
    val ui by app.player.ui.collectAsStateWithLifecycle()
    SettingsPage("Appearance", contentPadding) {
        Text(
            "Accent color",
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = LocalWaveColors.current.accent,
            modifier = Modifier.padding(start = 28.dp, bottom = 8.dp),
        )
        AccentPicker(settings = settings, hasArt = ui.artSeed != null, onChange = app.player::updateSettings)
        Spacer(Modifier.height(22.dp))
        Group("Theme") {
            ToggleRow(
                "Dark theme",
                settings.darkTheme,
                icon = if (settings.darkTheme) Icons.Moon else Icons.Sun,
            ) { on -> app.player.updateSettings { it.copy(darkTheme = on) } }
        }
        BackgroundPicker(settings = settings, onChange = app.player::updateSettings)
        Spacer(Modifier.height(22.dp))
        Group("Player") {
            ToggleRow(
                "Animate play/pause icons",
                settings.animatePlayPause,
                icon = Icons.Play,
            ) { on -> app.player.updateSettings { it.copy(animatePlayPause = on) } }
            ToggleRow(
                "Animate skip icon",
                settings.animateSkip,
                // The skip icon in the style the player shows.
                icon = if (settings.classicSkipIcons) com.ruskcoder.wavemusic.R.drawable.classic_skip_next else com.ruskcoder.wavemusic.R.drawable.immersive_skip_next,
            ) { on -> app.player.updateSettings { it.copy(animateSkip = on) } }
            ToggleRow(
                "Classic skip icon",
                settings.classicSkipIcons,
                icon = Icons.SkipForward,
            ) { on -> app.player.updateSettings { it.copy(classicSkipIcons = on) } }
            Text(
                "Preview icons & animations",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = LocalWaveColors.current.contentDim,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 8.dp),
            )
            com.ruskcoder.wavemusic.ui.player.TransportIconsPreview()
            SettingsRow("Player", Icons.Disc, chevron = true) { app.open(Route.PlayerAppearance) }
            SettingsRow("Mini player", Icons.Music, chevron = true) { app.open(Route.MiniPlayerAppearance) }
            SettingsRow("Lyrics", Icons.Lyrics, chevron = true) { app.open(Route.LyricsAppearance) }
        }
        Group("Songs") {
            // With no accent there's nothing to match.
            val hasAccent = settings.accentMode != com.ruskcoder.wavemusic.data.AccentMode.None
            ToggleRow(
                "Match active song title with accent color",
                settings.accentSongTitles && hasAccent,
                icon = Icons.Music,
                enabled = hasAccent,
            ) { on -> app.player.updateSettings { it.copy(accentSongTitles = on) } }
        }
        Group("Playlists page") {
            // Grid or list, then how big.
            ChoiceButtons(
                listOf(Choice("Grid", Icons.LayoutGrid), Choice("List", Icons.LayoutList)),
                selected = if (settings.playlistGrid) 0 else 1,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
            ) { i -> app.player.updateSettings { it.copy(playlistGrid = i == 0) } }
            ChoiceButtons(
                listOf(Choice("Compact"), Choice("Large")),
                selected = if (settings.playlistLarge) 1 else 0,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 16.dp),
            ) { i -> app.player.updateSettings { it.copy(playlistLarge = i == 1) } }
        }
    }
}

private class Choice(
    val label: String,
    val icon: Int? = null,
    /** A service's own logo, drawn in its colours in place of [icon]. */
    val brand: Int? = null,
    val enabled: Boolean = true,
)

/** Buttons side by side, one of them picked. */
@Composable
private fun ChoiceButtons(choices: List<Choice>, selected: Int, modifier: Modifier = Modifier, onPick: (Int) -> Unit) {
    val colors = LocalWaveColors.current
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        choices.forEachIndexed { i, c ->
            val on = i == selected
            Row(
                Modifier
                    .weight(1f)
                    .alpha(if (c.enabled) 1f else 0.4f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (on) colors.accent else controlTint())
                    .clickable(enabled = c.enabled) { onPick(i) }
                    .padding(vertical = 14.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (c.brand != null) {
                    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(c.brand), null, Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                } else if (c.icon != null) {
                    WaveIcon(c.icon, size = 20.dp, tint = if (on) colors.onAccent else colors.content)
                    Spacer(Modifier.width(8.dp))
                }
                Text(c.label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = if (on) colors.onAccent else colors.content)
            }
        }
    }
}

// ---- Recommended ---------------------------------------------------------------------------------

@Composable
fun RecommendedScreen(contentPadding: PaddingValues) {
    val app = LocalApp.current
    val settings by app.player.settings.collectAsStateWithLifecycle()
    val spotify by app.wave.spotify.account.state.collectAsState()
    // Spotify can only be picked, and only shows as picked, while signed in to it.
    val useSpotify = settings.homeFeed == com.ruskcoder.wavemusic.data.HomeFeed.Spotify && spotify.signedIn
    SettingsPage("Recommended", contentPadding) {
        Group("Home feed") {
            ChoiceButtons(
                listOf(
                    Choice("YT Music", brand = com.ruskcoder.wavemusic.R.drawable.ytm_logo),
                    Choice("Spotify", brand = com.ruskcoder.wavemusic.R.drawable.spotify_logo, enabled = spotify.signedIn),
                ),
                selected = if (useSpotify) 1 else 0,
                modifier = Modifier.padding(16.dp),
            ) { i ->
                val feed = if (i == 1) com.ruskcoder.wavemusic.data.HomeFeed.Spotify else com.ruskcoder.wavemusic.data.HomeFeed.YouTube
                app.player.updateSettings { it.copy(homeFeed = feed) }
            }
        }
        Group("Explore") {
            ToggleRow(
                "Moods & genres and Charts",
                settings.showExplore,
                icon = Icons.TrendingUp,
            ) { on -> app.player.updateSettings { it.copy(showExplore = on) } }
        }
    }
}

// ---- Playback ------------------------------------------------------------------------------------

internal class SpeedOption(
    val title: String,
    val detail: String,
    val isOn: (SpeedSettings) -> Boolean,
    val set: (SpeedSettings, Boolean) -> SpeedSettings,
)

internal val qualityOptions = listOf(
    SpeedOption("Low-data audio", "~50 kbps Opus instead of ~160 kbps. About a third of the data.", { it.lowData }, { s, v -> s.copy(lowData = v) }),
    SpeedOption("Small artwork", "Smaller artwork everywhere, including the player.", { it.smallThumbnails }, { s, v -> s.copy(smallThumbnails = v) }),
)

internal val speedOptions = listOf(
    SpeedOption("Cache stream URLs", "Reuse a resolved URL until it expires and skip extraction on replays.", { it.cacheUrls }, { s, v -> s.copy(cacheUrls = v) }),
    SpeedOption("Fast start buffer", "Start after 250 ms of audio instead of 2.5 s.", { it.fastStart }, { s, v -> s.copy(fastStart = v) }),
    SpeedOption("Chunked range requests", "Download in 512 KB ranges to avoid throttling.", { it.chunkedRanges }, { s, v -> s.copy(chunkedRanges = v) }),
    SpeedOption("Audio disk cache", "Keep 200 MB of audio so replays don't touch the network.", { it.diskCache }, { s, v -> s.copy(diskCache = v) }),
    SpeedOption("Pre-warm connections", "Open connections to YouTube at launch.", { it.prewarm }, { s, v -> s.copy(prewarm = v) }),
    SpeedOption("Resolve on paste", "Start extracting as soon as a valid ID is entered in the test field.", { it.resolveOnPaste }, { s, v -> s.copy(resolveOnPaste = v) }),
)

@Composable
fun PlaybackScreen(contentPadding: PaddingValues) {
    val app = LocalApp.current
    val settings by app.player.settings.collectAsStateWithLifecycle()
    val ui by app.player.ui.collectAsStateWithLifecycle()
    SettingsPage("Playback", contentPadding) {
        Group("Sound") {
            ToggleRow(
                "Volume normalization",
                settings.normalizeVolume,
                description = "Evens out loud and quiet songs, using YouTube's loudness measurement of each one.",
            ) { on -> app.player.updateSettings { it.copy(normalizeVolume = on) } }
            ToggleRow(
                "Skip silence",
                settings.skipSilence,
                description = "Skips silent stretches, like long quiet intros and gaps inside a track.",
            ) { on -> app.player.updateSettings { it.copy(skipSilence = on) } }
            ToggleRow(
                "Crossfade",
                settings.crossfadeSec > 0,
                description = "Fades each song into the next. Off, songs follow each other with no gap.",
            ) { on -> app.player.updateSettings { it.copy(crossfadeSec = if (on) 6 else 0) } }
            if (settings.crossfadeSec > 0) CrossfadeLength(settings.crossfadeSec) { sec -> app.player.updateSettings { it.copy(crossfadeSec = sec) } }
        }
        Group("Quality") {
            qualityOptions.forEach { o -> ToggleRow(o.title, o.isOn(settings), description = o.detail) { on -> app.player.updateSettings { o.set(it, on) } } }
        }
        Group("Loading speed") {
            speedOptions.forEach { o -> ToggleRow(o.title, o.isOn(settings), description = o.detail) { on -> app.player.updateSettings { o.set(it, on) } } }
        }
        Group("Storage") {
            SettingsRow("Clear URL and audio caches", Icons.Trash, description = ui.notice, destructive = true) { app.player.clearCaches() }
        }
    }
}

/** How long the crossfade overlap is, 1 to 12 seconds. */
@Composable
private fun CrossfadeLength(seconds: Int, onChange: (Int) -> Unit) {
    val colors = LocalWaveColors.current
    var dragging by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<Int?>(null) }
    val shown = dragging ?: seconds
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Crossfade length", fontSize = 18.sp, fontWeight = FontWeight.Medium, color = colors.content, modifier = Modifier.weight(1f))
            Text("$shown s", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = colors.accent)
        }
        Spacer(Modifier.height(10.dp))
        com.ruskcoder.wavemusic.ui.components.PillSlider(
            value = (shown - 1) / 11f,
            onValueChange = { f -> dragging = (1 + (f * 11).roundToInt()).coerceIn(1, 12) },
            onValueChangeFinished = {
                dragging?.let(onChange)
                dragging = null
            },
            track = controlTint(),
            fill = colors.accent,
        )
    }
}

// ---- Downloads -----------------------------------------------------------------------------------

@Composable
fun DownloadSettingsScreen(contentPadding: PaddingValues) {
    val app = LocalApp.current
    val settings by app.player.settings.collectAsStateWithLifecycle()
    SettingsPage("Downloads", contentPadding) {
        Group("Auto-download songs on") {
            ToggleRow("Add to playlist", settings.downloadOnPlaylistAdd, icon = Icons.ListPlus) { on ->
                app.player.updateSettings { it.copy(downloadOnPlaylistAdd = on) }
            }
            ToggleRow("Like", settings.downloadOnLike, icon = Icons.Heart) { on ->
                app.player.updateSettings { it.copy(downloadOnLike = on) }
            }
        }
    }
}

// ---- Accounts ------------------------------------------------------------------------------------

@Composable
fun AccountsScreen(contentPadding: PaddingValues) {
    val app = LocalApp.current
    val colors = LocalWaveColors.current
    val wave = app.player.getApplication<com.ruskcoder.wavemusic.WaveApp>()
    val account by wave.account.info.collectAsState()
    val library by app.library.state.collectAsState()
    val scope = rememberCoroutineScope()
    val signedIn = wave.account.signedIn
    val settings by app.player.settings.collectAsStateWithLifecycle()
    SettingsPage("YouTube Music", contentPadding) {
        if (!signedIn) {
            Group {
                Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(com.ruskcoder.wavemusic.R.drawable.google_logo), null, Modifier.size(64.dp))
                    Spacer(Modifier.height(14.dp))
                    Text("Link your Google account", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = colors.content)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Sign in to YouTube Music to see your playlists here. Playlists you make while signed in are saved to your account, so they sync everywhere. Signed out, playlists stay on this phone.",
                        fontSize = 14.sp,
                        color = colors.contentDim,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(18.dp))
                    PillButton("Sign in with Google", Icons.LogIn, onClick = { app.open(Route.Login) }, primary = true)
                }
            }
        } else {
            Group("Google account") {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    val a = account
                    if (a?.photo != null) {
                        AsyncImage(a.photo, null, contentScale = ContentScale.Crop, modifier = Modifier.size(56.dp).clip(CircleShape))
                    } else {
                        Box(Modifier.size(56.dp).clip(CircleShape).background(controlTint()), contentAlignment = Alignment.Center) {
                            WaveIcon(Icons.User, size = 26.dp, tint = colors.content)
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(a?.name ?: "Signed in", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = colors.content)
                        a?.email?.let { Text(it, fontSize = 13.sp, color = colors.contentDim) }
                    }
                }
            }
            Group("YouTube Music") {
                ToggleRow("Liked songs auto playlist", settings.showLikedSongs, icon = Icons.Heart) { on ->
                    app.player.updateSettings { it.copy(showLikedSongs = on) }
                }
                ToggleRow("Sync watch history", settings.syncHistory, icon = Icons.History) { on ->
                    app.player.updateSettings { it.copy(syncHistory = on) }
                }
            }
            Group {
                SettingsRow("Sign out", Icons.LogOut, destructive = true) {
                    wave.account.signOut()
                    app.library.clearAccount()
                    app.toast("Signed out")
                    app.navigator.pop()
                }
            }
        }
    }
}

// ---- Developer -----------------------------------------------------------------------------------

@Composable
fun DeveloperScreen(contentPadding: PaddingValues) {
    val app = LocalApp.current
    val colors = LocalWaveColors.current
    val ui by app.player.ui.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    SettingsPage("Developer", contentPadding) {
        Group("Playback test") {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(controlTint())
                        .padding(start = 14.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f).padding(vertical = 14.dp)) {
                        if (ui.input.isEmpty()) Text("YouTube video ID or link", fontSize = 15.sp, color = colors.contentDim)
                        BasicTextField(
                            value = ui.input,
                            onValueChange = app.player::onInputChange,
                            singleLine = true,
                            textStyle = TextStyle(fontFamily = com.ruskcoder.wavemusic.ui.theme.Lexend, fontSize = 15.sp, color = colors.content),
                            cursorBrush = SolidColor(colors.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { app.player.play() }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Text(
                        "Paste",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.accent,
                        modifier = Modifier.clip(CircleShape).clickable { clipboard.getText()?.text?.let(app.player::onInputChange) }.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton("Play", Icons.PlayFilled, onClick = app.player::play, primary = VideoIds.parse(ui.input) != null)
                    PillButton(if (ui.isPlaying) "Pause" else "Resume", null, onClick = app.player::togglePause)
                }
                ui.error?.let { Text(it, fontSize = 13.sp, color = Color(0xFFFF5A5F)) }
            }
        }
        if (ui.status != Status.Idle) {
            Group("Stream stats") { Stats(ui) }
        }
    }
}

@Composable
private fun Stats(ui: UiState) {
    val colors = LocalWaveColors.current
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(ui.thumbnailUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)))
            Column(Modifier.weight(1f)) {
                Text(ui.title ?: "Looking up…", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.content, maxLines = 2, overflow = TextOverflow.Ellipsis)
                ui.streamLabel?.let { Text(it, fontSize = 12.sp, color = colors.contentDim) }
                Text(ui.status.label, fontSize = 12.sp, color = colors.content)
            }
        }
        if (ui.status == Status.Resolving || ui.status == Status.Buffering) {
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = colors.accent)
        }
        Stat("Wait for stream URL", ui.resolveWaitMs?.let(::formatMs), ui.resolveSource)
        Stat("Extraction time", ui.extractionMs?.let(::formatMs))
        Stat("Tap → first audio", ui.timeToAudioMs?.let(::formatMs))
        Stat("Downloaded", formatBytes(ui.networkBytes))
        Stat("Read from disk cache", formatBytes(ui.cacheBytes))
    }
}

@Composable
private fun Stat(label: String, value: String?, detail: String? = null) {
    val colors = LocalWaveColors.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, fontSize = 14.sp, color = colors.contentDim, modifier = Modifier.weight(1f))
        Text(listOfNotNull(value ?: "—", detail).joinToString(" · "), fontSize = 14.sp, color = colors.content, textAlign = TextAlign.End)
    }
}

private fun formatMs(ms: Long): String =
    if (ms < 1000) "$ms ms" else String.format(Locale.US, "%.2f s", ms / 1000.0)

private fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}

// ---- Discord -------------------------------------------------------------------------------------

@Composable
fun DiscordScreen(contentPadding: PaddingValues) {
    val app = LocalApp.current
    val discord = app.player.getApplication<com.ruskcoder.wavemusic.WaveApp>().discord
    val state by discord.state.collectAsState()
    SettingsPage("Discord", contentPadding) {
        Group("Rich Presence") {
            ToggleRow(
                "Show what you're listening to",
                state.enabled && state.signedIn,
                icon = Icons.Gamepad,
            ) { on ->
                if (on && !state.signedIn) app.open(Route.DiscordLogin) else discord.setEnabled(on)
            }
            SettingsRow(
                "Application ID",
                Icons.Code,
                chevron = true,
            ) {
                app.askText("Discord application ID", state.applicationId.orEmpty()) { discord.setApplicationId(it) }
            }
        }
        Group("Account") {
            if (state.signedIn) {
                SettingsRow(
                    state.username ?: "Signed in",
                    Icons.User,
                )
                SettingsRow("Sign out of Discord", Icons.LogOut, destructive = true) {
                    discord.signOut()
                    app.toast("Signed out of Discord")
                }
            } else {
                SettingsRow("Sign in to Discord", Icons.LogIn, chevron = true) {
                    app.open(Route.DiscordLogin)
                }
            }
        }
        Text(
            "Discord has no official status API for phones, so this signs in as you, the way other Android music apps do. Discord's terms don't allow this, so use it at your own risk.",
            fontSize = 13.sp,
            color = LocalWaveColors.current.contentDim,
            modifier = Modifier.padding(horizontal = 32.dp),
        )
    }
}
