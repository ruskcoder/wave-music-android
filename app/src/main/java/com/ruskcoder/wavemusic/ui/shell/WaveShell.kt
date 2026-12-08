package com.ruskcoder.wavemusic.ui.shell

import androidx.compose.animation.togetherWith
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import com.ruskcoder.wavemusic.WaveApp
import com.ruskcoder.wavemusic.ui.PlayerViewModel
import com.ruskcoder.wavemusic.ui.components.FrostLayer
import com.ruskcoder.wavemusic.ui.components.IconCircle
import com.ruskcoder.wavemusic.ui.components.Icons
import com.ruskcoder.wavemusic.ui.components.LocalFrostLayer
import com.ruskcoder.wavemusic.ui.components.LocalNowPlaying
import com.ruskcoder.wavemusic.ui.components.NowPlaying
import com.ruskcoder.wavemusic.ui.components.WaveIcon
import com.ruskcoder.wavemusic.ui.components.controlTint
import com.ruskcoder.wavemusic.ui.components.glass
import com.ruskcoder.wavemusic.ui.components.rememberGlassStyle
import com.ruskcoder.wavemusic.ui.menus.DialogHost
import com.ruskcoder.wavemusic.ui.menus.MenuHost
import com.ruskcoder.wavemusic.ui.menus.MenuState
import com.ruskcoder.wavemusic.ui.nav.AppController
import com.ruskcoder.wavemusic.ui.nav.LocalApp
import com.ruskcoder.wavemusic.ui.nav.LocalNavEntry
import com.ruskcoder.wavemusic.ui.nav.NavEntry
import com.ruskcoder.wavemusic.ui.nav.Navigator
import com.ruskcoder.wavemusic.ui.nav.Route
import com.ruskcoder.wavemusic.ui.player.FullPlayer
import com.ruskcoder.wavemusic.ui.player.FullPlayerBackground
import com.ruskcoder.wavemusic.ui.player.MiniPlayer
import com.ruskcoder.wavemusic.ui.player.MiniPlayerHeight
import com.ruskcoder.wavemusic.ui.player.PlayerSheet
import com.ruskcoder.wavemusic.ui.player.QueueSheet
import com.ruskcoder.wavemusic.ui.player.QueueController
import com.ruskcoder.wavemusic.ui.player.LocalQueue
import com.ruskcoder.wavemusic.ui.player.rememberPlayerSheetState
import com.ruskcoder.wavemusic.ui.components.backdropColors
import com.ruskcoder.wavemusic.ui.screens.AlbumScreen
import com.ruskcoder.wavemusic.ui.screens.ArtistScreen
import com.ruskcoder.wavemusic.ui.screens.GridScreen
import com.ruskcoder.wavemusic.ui.screens.HomeScreen
import com.ruskcoder.wavemusic.ui.screens.LibraryScreen
import com.ruskcoder.wavemusic.ui.screens.LocalPlaylistScreen
import com.ruskcoder.wavemusic.ui.screens.OnlinePlaylistScreen
import com.ruskcoder.wavemusic.ui.screens.SpotifyPlaylistScreen
import com.ruskcoder.wavemusic.ui.screens.SearchBar
import com.ruskcoder.wavemusic.ui.screens.SearchController
import com.ruskcoder.wavemusic.ui.screens.SearchScreen
import com.ruskcoder.wavemusic.ui.settings.AccountsScreen
import com.ruskcoder.wavemusic.ui.settings.AppearanceScreen
import com.ruskcoder.wavemusic.ui.settings.DeveloperScreen
import com.ruskcoder.wavemusic.ui.settings.LoginScreen
import com.ruskcoder.wavemusic.ui.settings.PlaybackScreen
import com.ruskcoder.wavemusic.ui.settings.SettingsHomeScreen
import com.ruskcoder.wavemusic.ui.theme.Lexend
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private enum class Tab(val label: String, val icon: Int) {
    Home("Home", Icons.House),
    Search("Search", Icons.Search),
    Library("Library", Icons.Library),
}

private val TopBarHeight = 64.dp
private val TabBarHeight = 50.dp

/** Space between the mini player and whatever is below it. */
private val MiniPlayerGap = 6.dp

/** The player is a haze source above every page, so sheets opened over it blur it too. */
private const val PlayerZ = 1000f

/**
 * App frame. The tabs are the bottom haze layer; every page opened over them is a further layer
 * whose frosted background blurs the layers beneath. The top bar, tab bar, sheets and dialogs are
 * glass over all of it. The player is a sheet (see [PlayerSheet]) above the tab bar.
 */
@Composable
fun WaveShell(viewModel: PlayerViewModel) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val hazeState = rememberHazeState()
    val wave = viewModel.getApplication<WaveApp>()
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current

    val navigator = remember { Navigator() }
    val menus = remember { MenuState() }
    val search = remember { SearchController() }
    var tab by rememberSaveable { mutableIntStateOf(Tab.Home.ordinal) }
    val queue = remember { QueueController(scope) }
    var toast by remember { mutableStateOf<String?>(null) }
    var toastId by remember { mutableIntStateOf(0) }
    val collapsePlayer = remember { mutableStateOf<() -> Unit>({}) }

    val app = remember {
        AppController(
            navigator = navigator,
            player = viewModel,
            library = wave.library,
            ytm = wave.ytm,
            scope = scope,
            menus = menus,
            onToast = {
                toast = it
                toastId++
            },
            onCollapsePlayer = { collapsePlayer.value() },
            onOpenQueue = { queue.open() },
        )
    }
    LaunchedEffect(toastId) {
        if (toast != null) {
            delay(2200)
            toast = null
        }
    }

    val downloadStates by wave.downloads.states.collectAsStateWithLifecycle()
    val slowLoading by viewModel.slowLoading.collectAsStateWithLifecycle()
    val hasMedia = ui.currentId != null
    val top = navigator.stack.lastOrNull { it.visibility.targetState }
    // The tab bar only shows on the root tabs; every pushed page hides it.
    val tabBarShown = top == null

    // A page with unapplied changes may ask before it's left.
    val requestBack: () -> Unit = {
        val current = navigator.stack.lastOrNull { it.visibility.targetState }
        // Multi-select ends before the page is left.
        val picking = current?.selection
        if (picking != null) picking.onExit()
        else if (current?.interceptBack?.invoke() != true) navigator.pop()
    }
    BackHandler(enabled = navigator.canPop) { requestBack() }
    // From the Search tab (nothing pushed), back goes Home first; from Home it leaves the app.
    BackHandler(enabled = !navigator.canPop && tab == Tab.Search.ordinal) {
        focusManager.clearFocus()
        tab = Tab.Home.ordinal
    }
    // On a finished search's results, back first returns to an empty, focused bar for the next
    // one. Registered after the handler above, so it wins while results are showing.
    BackHandler(enabled = !navigator.canPop && tab == Tab.Search.ordinal && search.submitted != null) {
        search.clear()
        scope.launch {
            delay(60)
            runCatching { search.focus.requestFocus() }
        }
    }

    // A song started from the Search tab: the search goes into history (the typed text, if it
    // wasn't submitted, which already saved it), and the bar clears once the tab is left.
    var lastPlayedId by remember { mutableStateOf(ui.currentId) }
    LaunchedEffect(ui.currentId) {
        val id = ui.currentId
        if (id == lastPlayedId) return@LaunchedEffect
        lastPlayedId = id
        if (id == null || tab != Tab.Search.ordinal || navigator.canPop) return@LaunchedEffect
        val typed = search.field.text.trim()
        if (typed.isEmpty()) return@LaunchedEffect
        search.played = true
        if (search.submitted == null) app.library.addRecentSearch(typed)
    }
    LaunchedEffect(tab) {
        if (tab != Tab.Search.ordinal && search.played) search.clear()
    }

    // The colours of the backdrop's blurred art, for swipe actions over the tabs.
    val backdropColors = com.ruskcoder.wavemusic.ui.components.rememberBackdropColors(
        art = if (hasMedia && settings.backgroundStyle == com.ruskcoder.wavemusic.data.BackgroundStyle.Artwork) ui.thumbnailUrl ?: ui.artworkUrl else null,
        zoom = 1.25f,
    )
    CompositionLocalProvider(
        com.ruskcoder.wavemusic.ui.components.LocalBackdropColors provides backdropColors,
        LocalApp provides app,
        com.ruskcoder.wavemusic.ui.player.LocalButtonMotion provides com.ruskcoder.wavemusic.ui.player.ButtonMotion(
            playPause = settings.animatePlayPause,
            skip = settings.animateSkip,
            classicSkip = settings.classicSkipIcons,
        ),
        LocalQueue provides queue,
        LocalNowPlaying provides NowPlaying(
            ui.currentId,
            ui.isPlaying,
            loading = slowLoading,
        ),
        com.ruskcoder.wavemusic.ui.components.LocalDownloads provides downloadStates,
        com.ruskcoder.wavemusic.ui.components.LocalPlayingArtColor provides ui.artDominant?.let { androidx.compose.ui.graphics.Color(it) },
    ) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            val tabBarTotal = navInset + TabBarHeight

            val collapsedBound = navInset + (if (tabBarShown) TabBarHeight else 0.dp) + MiniPlayerGap + MiniPlayerHeight
            val sheet = rememberPlayerSheetState(collapsedBound = collapsedBound, expandedBound = maxHeight)
            collapsePlayer.value = { if (!sheet.isCollapsed) sheet.collapseSoft() }

            // How far the open tab is scrolled, for the top bar's frost. Search and Library start
            // at the top when switched to (their scroll isn't kept), so it resets with the tab;
            // Home keeps its place, so its frost comes from its own list ([homeBarSolid]).
            val rootScroll = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
            LaunchedEffect(tab) { rootScroll.floatValue = 0f }
            val shownTab by androidx.compose.runtime.rememberUpdatedState(tab)
            // One per tab, counting only the tab that's open: a fling still running on the tab
            // being left mustn't frost the bar over the new one.
            fun tabScrollConnection(t: Int) = object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
                override fun onPostScroll(
                    consumed: androidx.compose.ui.geometry.Offset,
                    available: androidx.compose.ui.geometry.Offset,
                    source: androidx.compose.ui.input.nestedscroll.NestedScrollSource,
                ): androidx.compose.ui.geometry.Offset {
                    if (t == shownTab) rootScroll.floatValue = (rootScroll.floatValue - consumed.y).coerceAtLeast(0f)
                    return androidx.compose.ui.geometry.Offset.Zero
                }
            }
            val barFadePx = with(androidx.compose.ui.platform.LocalDensity.current) { 56.dp.toPx() }

            // 0 = tab bar showing, 1 = pushed off screen (settings pages).
            val tabBarHidden by animateFloatAsState(if (tabBarShown) 0f else 1f, tween(280), label = "tabBar")

            val bottomPadding = if (hasMedia) {
                collapsedBound + 8.dp
            } else {
                (if (tabBarShown) tabBarTotal else navInset) + 16.dp
            }
            val contentPadding = PaddingValues(top = statusBar + TopBarHeight, bottom = bottomPadding)

            // ---- Layer 0: the tabs ----
            Box(
                Modifier
                    .fillMaxSize()
                    .backdropColors(backdropColors)
                    .hazeSource(hazeState, zIndex = 0f),
            ) {
                // Part of layer 0, so the bars and pushed pages frost over it like the tabs.
                AppBackdrop(
                    style = settings.backgroundStyle,
                    artUrl = if (hasMedia) ui.thumbnailUrl ?: ui.artworkUrl else null,
                    seed = ui.artSeed,
                    dark = ui.artTintDark,
                    light = ui.artTintLight,
                    tint = settings.backgroundTint,
                    blur = settings.backgroundBlur,
                )
                CompositionLocalProvider(LocalFrostLayer provides FrostLayer(hazeState, 0f)) {
                    AnimatedContent(
                        targetState = tab,
                        // Slides the way the tabs sit in the bar: a tab to the right comes in from
                        // the right and pushes the old one out to the left, and the reverse.
                        transitionSpec = {
                            val dir = if (targetState > initialState) 1 else -1
                            val slide = tween<IntOffset>(320, easing = androidx.compose.animation.core.FastOutSlowInEasing)
                            (slideInHorizontally(slide) { it * dir } + fadeIn(tween(220))) togetherWith
                                (slideOutHorizontally(slide) { -it * dir / 3 } + fadeOut(tween(200)))
                        },
                        label = "tab",
                    ) { t ->
                        val connection = remember(t) { tabScrollConnection(t) }
                        Box(Modifier.fillMaxSize().nestedScroll(connection)) {
                            when (Tab.entries[t]) {
                                Tab.Home -> HomeScreen(contentPadding)
                                Tab.Search -> SearchScreen(search, contentPadding)
                                Tab.Library -> LibraryScreen(contentPadding)
                            }
                        }
                    }
                }
            }

            // A layer's bar is drawn with the layer, so a page opening or closing slides over or
            // off the bar under it, bar and all. A bar is only drawn while it can be seen: its
            // page is the top one, or a page above it is still animating.
            fun barVisible(index: Int): Boolean =
                navigator.stack.drop(index + 1).all { !it.visibility.targetState || !it.visibility.isIdle }

            // ---- Root top bar, part of layer 0 ----
            if (barVisible(-1)) {
                RootBar(
                    tab = Tab.entries[tab],
                    hazeState = hazeState,
                    search = search,
                    onSettings = { app.open(Route.Settings) },
                    solid = {
                        if (Tab.entries[tab] == Tab.Home) com.ruskcoder.wavemusic.ui.screens.homeBarSolid(barFadePx)
                        else (rootScroll.floatValue / barFadePx).coerceIn(0f, 1f)
                    },
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }

            // ---- Layers 1…n: pages opened over the tabs ----
            navigator.stack.forEachIndexed { i, entry ->
                key(entry.id) {
                    val z = i + 1f
                    LaunchedEffect(entry.visibility.currentState, entry.visibility.isIdle) { navigator.settle(entry) }
                    AnimatedVisibility(
                        visibleState = entry.visibility,
                        enter = slideInHorizontally(tween(300)) { it / 4 } + fadeIn(tween(260)),
                        exit = slideOutHorizontally(tween(240)) { it / 4 } + fadeOut(tween(220)),
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            // Pages without their own bar hookup (autoBar): the bar is clear at
                            // the top and frosts in over the first stretch of scrolling, as on
                            // the tabs and the settings pages.
                            val pageScroll = remember(entry) {
                                object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
                                    override fun onPostScroll(
                                        consumed: androidx.compose.ui.geometry.Offset,
                                        available: androidx.compose.ui.geometry.Offset,
                                        source: androidx.compose.ui.input.nestedscroll.NestedScrollSource,
                                    ): androidx.compose.ui.geometry.Offset {
                                        if (entry.autoBar) {
                                            entry.scrollPx = (entry.scrollPx - consumed.y).coerceAtLeast(0f)
                                            entry.barSolid = (entry.scrollPx / barFadePx).coerceIn(0f, 1f)
                                        }
                                        return androidx.compose.ui.geometry.Offset.Zero
                                    }
                                }
                            }
                            LaunchedEffect(entry.autoBar) {
                                if (entry.autoBar) entry.barSolid = (entry.scrollPx / barFadePx).coerceIn(0f, 1f)
                            }
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .nestedScroll(pageScroll)
                                    // The sign-in WebView flickers when recorded into a haze
                                    // layer, so that page isn't a blur source.
                                    .then(if (entry.route.isWebView) Modifier else Modifier.hazeSource(hazeState, zIndex = z)),
                            ) {
                                // A settings page over other settings pages frosts only what's
                                // under the lowest of them, so their scrims don't stack up.
                                val skip = if (entry.route.fullScreen) {
                                    navigator.stack.take(i).mapIndexedNotNull { j, e -> if (e.route.fullScreen) j + 1f else null }.toSet()
                                } else {
                                    emptySet()
                                }
                                CompositionLocalProvider(
                                    LocalFrostLayer provides FrostLayer(hazeState, z, skip),
                                    LocalNavEntry provides entry,
                                ) {
                                    Page(entry, contentPadding)
                                }
                            }
                            if (barVisible(i)) {
                                PageBar(
                                    entry = entry,
                                    hazeState = hazeState,
                                    z = z,
                                    onBack = requestBack,
                                    modifier = Modifier.align(Alignment.TopCenter),
                                )
                            }
                        }
                    }
                }
            }

            // ---- Player ----
            AnimatedVisibility(
                // The player and mini player settings show their own preview instead.
                visible = hasMedia && top?.route?.hidesPlayer != true,
                enter = slideInVertically(tween(320)) { it / 4 } + fadeIn(tween(320)),
                exit = slideOutVertically(tween(240)) { it / 4 } + fadeOut(tween(240)),
            ) {
                // Keeps showing the last song while the player animates away after being dismissed.
                var shown by remember { mutableStateOf(ui) }
                if (ui.currentId != null) shown = ui
                // Shared by the artwork swipe and the backdrop, which crossfades along with it.
                val artSwipe = remember { com.ruskcoder.wavemusic.ui.player.ArtSwipe() }
                Box(Modifier.fillMaxSize().hazeSource(hazeState, zIndex = PlayerZ)) {
                    CompositionLocalProvider(com.ruskcoder.wavemusic.ui.player.LocalArtSwipe provides artSwipe) {
                    PlayerSheet(
                        state = sheet,
                        onDismiss = viewModel::stop,
                        onDismissProgress = { viewModel.setVolume(1f - it) },
                        collapsedRadius = com.ruskcoder.wavemusic.ui.player.miniCornerRadius(settings.miniRounding),
                        background = { FullPlayerBackground(shown, settings) },
                        collapsedContent = {
                            MiniPlayer(ui = shown, onTogglePlay = viewModel::togglePause, onNext = viewModel::skipNext)
                        },
                        content = { FullPlayer(ui = shown, viewModel = viewModel, onCollapse = sheet::collapseSoft) },
                    )
                    }
                }
            }

            // Slides down as the player expands (InnerTune's offset), and away on any pushed page.
            TabBar(
                selected = Tab.entries[tab],
                hazeState = hazeState,
                onSelect = {
                    focusManager.clearFocus()
                    navigator.clear()
                    if (it == Tab.Search && tab == Tab.Search.ordinal) {
                        search.submitted = null
                        runCatching { search.focus.requestFocus() }
                    }
                    tab = it.ordinal
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .offset {
                        val hidden = max(sheet.progress, tabBarHidden)
                        IntOffset(0, (tabBarTotal.toPx() * hidden).roundToInt())
                    },
            )

            // ---- Toast, sheets and dialogs on top of everything ----
            AnimatedVisibility(
                visible = toast != null,
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = bottomPadding + 8.dp),
            ) {
                var last by remember { mutableStateOf("") }
                toast?.let { last = it }
                Text(
                    last,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = LocalWaveColors.current.content,
                    modifier = Modifier
                        .clip(CircleShape)
                        .glass(hazeState, rememberGlassStyle())
                        .padding(horizontal = 18.dp, vertical = 11.dp),
                )
            }
            QueueSheet(controller = queue, hazeState = hazeState)
            MenuHost(menus, hazeState)
            DialogHost(menus, hazeState)
            com.ruskcoder.wavemusic.ui.menus.PopupHost(menus, hazeState)
        }
    }
}

@Composable
private fun Page(entry: NavEntry, contentPadding: PaddingValues) {
    when (val r = entry.route) {
        is Route.Album -> AlbumScreen(r.id, r.preview, contentPadding)
        is Route.Artist -> ArtistScreen(r.id, r.preview, contentPadding)
        is Route.OnlinePlaylist -> OnlinePlaylistScreen(r.id, r.params, r.preview, r.title, contentPadding, r.subtitle, r.heroArt)
        is Route.LocalPlaylist -> LocalPlaylistScreen(r.id, contentPadding)
        is Route.Grid -> GridScreen(r.ref, r.title, contentPadding)
        is Route.Browse -> com.ruskcoder.wavemusic.ui.screens.BrowseSectionsScreen(r.ref, r.title, contentPadding)
        Route.LikedSongs -> com.ruskcoder.wavemusic.ui.screens.LikedSongsScreen(contentPadding)
        Route.History -> com.ruskcoder.wavemusic.ui.screens.HistoryScreen(contentPadding)
        Route.MoodsAndGenres -> com.ruskcoder.wavemusic.ui.screens.MoodsScreen(contentPadding)
        Route.Charts -> com.ruskcoder.wavemusic.ui.screens.ChartsScreen(contentPadding)
        Route.Lyrics -> com.ruskcoder.wavemusic.ui.settings.LyricsSettingsScreen(contentPadding)
        Route.WhatsNew -> com.ruskcoder.wavemusic.ui.settings.WhatsNewScreen(contentPadding)
        is Route.WhatsNewEntry -> com.ruskcoder.wavemusic.ui.settings.WhatsNewDetailScreen(r.key, contentPadding)
        Route.Backup -> com.ruskcoder.wavemusic.ui.settings.BackupScreen(contentPadding)
        Route.Settings -> SettingsHomeScreen(contentPadding)
        Route.Appearance -> AppearanceScreen(contentPadding)
        Route.Recommended -> com.ruskcoder.wavemusic.ui.settings.RecommendedScreen(contentPadding)
        Route.PlayerAppearance -> com.ruskcoder.wavemusic.ui.settings.PlayerAppearanceScreen(contentPadding)
        Route.MiniPlayerAppearance -> com.ruskcoder.wavemusic.ui.settings.MiniPlayerAppearanceScreen(contentPadding)
        Route.LyricsAppearance -> com.ruskcoder.wavemusic.ui.settings.LyricsAppearanceScreen(contentPadding)
        Route.DownloadSettings -> com.ruskcoder.wavemusic.ui.settings.DownloadSettingsScreen(contentPadding)
        Route.Playback -> PlaybackScreen(contentPadding)
        Route.Accounts -> AccountsScreen(contentPadding)
        Route.Developer -> DeveloperScreen(contentPadding)
        Route.Login -> LoginScreen(contentPadding)
        Route.Discord -> com.ruskcoder.wavemusic.ui.settings.DiscordScreen(contentPadding)
        is Route.SpotifyPlaylist -> SpotifyPlaylistScreen(r.uri, r.title, r.art, contentPadding)
        Route.Spotify -> com.ruskcoder.wavemusic.ui.spotify.SpotifySettingsScreen(contentPadding)
        Route.SpotifyLogin -> com.ruskcoder.wavemusic.ui.spotify.SpotifyLoginScreen(contentPadding)
        Route.Scrobbling -> com.ruskcoder.wavemusic.ui.spotify.ScrobblingScreen(contentPadding)
        Route.DiscordLogin -> com.ruskcoder.wavemusic.ui.settings.DiscordLoginScreen(contentPadding)
    }
}

@Composable
private fun RootBar(
    tab: Tab,
    hazeState: HazeState,
    search: SearchController,
    onSettings: () -> Unit,
    solid: () -> Float,
    modifier: Modifier = Modifier,
) {
    val colors = LocalWaveColors.current
    Box(modifier.fillMaxWidth()) {
    // Clear at the top of the tab; the glass frosts in as the tab scrolls, as on pushed pages.
    val s = solid()
    Box(
        Modifier
            .matchParentSize()
            .graphicsLayer { alpha = (solid() * 4f).coerceAtMost(1f) }
            .then(if (s > 0f) Modifier.glass(hazeState, rememberGlassStyle(progress = s), maxZ = 0f) else Modifier),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(TopBarHeight)
            .padding(start = if (tab == Tab.Search) 12.dp else 20.dp, end = if (tab == Tab.Search) 12.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (tab == Tab.Search) {
            SearchBar(search)
            return@Row
        }
        if (tab == Tab.Home) {
            // The Wave mark, white (dark text colour on a light theme), at its own wide shape.
            androidx.compose.material3.Icon(
                androidx.compose.ui.res.painterResource(com.ruskcoder.wavemusic.R.drawable.wave_logo),
                contentDescription = null,
                modifier = Modifier.size(width = 29.4.dp, height = 26.dp),
                tint = if (colors.isDark) androidx.compose.ui.graphics.Color.White else colors.content,
            )
            Spacer(Modifier.width(10.dp))
            Text("Wave", fontFamily = Lexend, fontWeight = FontWeight.Bold, fontSize = 28.sp, color = colors.content)
        } else Text(
            text = tab.label,
            fontFamily = Lexend,
            fontWeight = FontWeight.Bold,
            fontSize = 28.sp,
            color = colors.content,
        )
        Spacer(Modifier.weight(1f))
        if (tab == Tab.Home) {
            IconCircle(Icons.More, onClick = onSettings, tint = colors.content, iconSize = 24.dp)
        }
    }
    }
}

/**
 * The bar over a pushed page: back, title, more. Clear over a header image and glass once the page
 * scrolls (the page sets [NavEntry.barSolid]). The buttons are bare icons.
 */
@Composable
private fun PageBar(entry: NavEntry, hazeState: HazeState, z: Float, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalWaveColors.current
    val searching = entry.query != null
    val selection = entry.selection
    // A search field, or the multi-select bar, needs the full glass behind it; it fades in with it.
    val searchGlass by androidx.compose.animation.core.animateFloatAsState(if (searching || selection != null) 1f else 0f, label = "searchGlass")
    val solid = maxOf(searchGlass, entry.barSolid)
    // Registered when the search opens, so back closes it before leaving the page.
    if (searching) androidx.activity.compose.BackHandler { entry.query = null }
    Box(modifier.fillMaxWidth()) {
        Box(
            Modifier
                .matchParentSize()
                // The blur itself grows with the scroll (not a fade of the finished glass, which
                // reads as a tint first and only then a blur); the alpha only softens the start.
                .graphicsLayer { alpha = if (entry.route.isWebView) solid else (solid * 4f).coerceAtMost(1f) }
                .then(
                    // The sign-in page isn't a blur source, so its bar is solid.
                    if (entry.route.isWebView) Modifier.background(colors.background)
                    else Modifier.glass(hazeState, rememberGlassStyle(progress = solid), maxZ = z),
                ),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(TopBarHeight)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconCircle(
                Icons.ArrowLeft,
                onClick = {
                    when {
                        selection != null -> selection.onExit()
                        searching -> entry.query = null
                        else -> onBack()
                    }
                },
                tint = colors.content,
            )
            Spacer(Modifier.width(8.dp))
            // Opening the search drops the field in from the top while the title and buttons
            // slide down out of the way; closing sends it back up and they rise into place.
            androidx.compose.animation.AnimatedContent(
                // 0 the title, 1 the search field, 2 multi-select.
                targetState = when {
                    selection != null -> 2
                    searching -> 1
                    else -> 0
                },
                transitionSpec = {
                    val spec = androidx.compose.animation.core.spring<androidx.compose.ui.unit.IntOffset>(
                        dampingRatio = 0.9f,
                        stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow,
                    )
                    val fade = androidx.compose.animation.core.tween<Float>(180)
                    if (targetState > initialState) {
                        (androidx.compose.animation.slideInVertically(spec) { -it } + androidx.compose.animation.fadeIn(fade)) togetherWith
                            (androidx.compose.animation.slideOutVertically(spec) { it / 2 } + androidx.compose.animation.fadeOut(fade))
                    } else {
                        (androidx.compose.animation.slideInVertically(spec) { it / 2 } + androidx.compose.animation.fadeIn(fade)) togetherWith
                            (androidx.compose.animation.slideOutVertically(spec) { -it } + androidx.compose.animation.fadeOut(fade))
                    }
                },
                contentAlignment = Alignment.CenterStart,
                label = "pageBar",
                modifier = Modifier.weight(1f),
            ) { mode ->
                val picking = entry.selection
                if (mode == 2 && picking != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${picking.count} selected",
                            fontSize = 19.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.content,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                        com.ruskcoder.wavemusic.ui.components.SelectCheckbox(picking.allPicked, picking.onToggleAll)
                        IconCircle(Icons.More, onClick = picking.onMore, tint = colors.content)
                    }
                } else if (mode == 1) {
                    PageSearchField(entry, Modifier.fillMaxWidth())
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            entry.title,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.content,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .graphicsLayer { alpha = if (entry.route.fullScreen || entry.autoBar) 1f else entry.barSolid },
                        )
                        entry.actions?.invoke()
                        entry.sort?.invoke()
                        if (entry.searchable) IconCircle(Icons.Search, onClick = { entry.query = "" }, tint = colors.content)
                        entry.onMore?.let { more -> IconCircle(Icons.More, onClick = more, tint = colors.content) }
                    }
                }
            }
        }
    }
}

/** The bar's search field on a playlist page: focused when it opens, filters as you type. */
@Composable
private fun PageSearchField(entry: NavEntry, modifier: Modifier = Modifier) {
    val colors = LocalWaveColors.current
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val text = entry.query.orEmpty()
    Row(
        modifier
            .height(42.dp)
            .clip(CircleShape)
            .background(com.ruskcoder.wavemusic.ui.components.controlTint())
            .padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WaveIcon(Icons.Search, size = 18.dp, tint = colors.contentDim)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (text.isEmpty()) Text(entry.searchHint, fontSize = 16.sp, color = colors.contentDim, maxLines = 1)
            androidx.compose.foundation.text.BasicTextField(
                value = text,
                onValueChange = { entry.query = it },
                singleLine = true,
                textStyle = TextStyle(fontFamily = com.ruskcoder.wavemusic.ui.theme.Lexend, fontSize = 16.sp, color = colors.content),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(colors.accent),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
        if (text.isNotEmpty()) IconCircle(Icons.Close, onClick = { entry.query = "" }, tint = colors.contentDim, size = 36.dp, iconSize = 18.dp)
    }
}

/** YouTube Music–style bar: flush to the bottom edge, icon over label, active tab in the accent. */
@Composable
private fun TabBar(selected: Tab, hazeState: HazeState, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalWaveColors.current
    Row(
        modifier
            .fillMaxWidth()
            .glass(hazeState, rememberGlassStyle(tint = 0.65f))
            .navigationBarsPadding()
            .height(TabBarHeight),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tab.entries.forEach { item ->
            val active = item == selected
            val tint = if (active) colors.accent else colors.contentDim
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .clickable { onSelect(item) }
                    // Inside the ripple: nudges the icon and label down a touch.
                    .padding(top = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                WaveIcon(item.icon, size = 22.dp, tint = tint)
                Spacer(Modifier.height(3.dp))
                // The default 24sp line height left extra space under the label. Trimmed to the
                // glyphs, the space above the icon and below the label come out equal.
                Text(
                    item.label,
                    fontSize = 11.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = tint,
                    style = TextStyle(fontFamily = com.ruskcoder.wavemusic.ui.theme.Lexend, 
                        lineHeight = 11.sp,
                        lineHeightStyle = LineHeightStyle(
                            alignment = LineHeightStyle.Alignment.Center,
                            trim = LineHeightStyle.Trim.Both,
                        ),
                    ),
                )
            }
        }
    }
}
