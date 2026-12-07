package com.ruskcoder.wavemusic.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruskcoder.wavemusic.data.innertube.PlaylistItem
import com.ruskcoder.wavemusic.data.innertube.Section
import com.ruskcoder.wavemusic.ui.components.Collage
import com.ruskcoder.wavemusic.ui.components.EmptyState
import com.ruskcoder.wavemusic.ui.components.ErrorState
import com.ruskcoder.wavemusic.ui.components.Icons
import com.ruskcoder.wavemusic.ui.components.ItemRow
import com.ruskcoder.wavemusic.ui.components.LoadingState
import com.ruskcoder.wavemusic.ui.components.WaveIcon
import com.ruskcoder.wavemusic.ui.components.controlTint
import com.ruskcoder.wavemusic.ui.menus.askText
import com.ruskcoder.wavemusic.ui.menus.askNewPlaylist
import com.ruskcoder.wavemusic.ui.menus.newPlaylist
import com.ruskcoder.wavemusic.ui.menus.openItem
import com.ruskcoder.wavemusic.ui.menus.showAlbumMenu
import com.ruskcoder.wavemusic.ui.menus.showArtistMenu
import com.ruskcoder.wavemusic.ui.menus.showLocalPlaylistMenu
import com.ruskcoder.wavemusic.ui.menus.showPlaylistMenu
import com.ruskcoder.wavemusic.ui.nav.LocalApp
import com.ruskcoder.wavemusic.ui.nav.Load
import com.ruskcoder.wavemusic.ui.nav.Retry
import com.ruskcoder.wavemusic.ui.nav.Route
import com.ruskcoder.wavemusic.ui.nav.rememberLoad
import com.ruskcoder.wavemusic.ui.spotify.spotifyShelves
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** The home feed and its scroll position, kept across tab switches (the tab leaves composition). */
private object HomeCache {
    var key: Any? = null
    var page: com.ruskcoder.wavemusic.data.innertube.HomePage? = null
    var sections: List<Section> = emptyList()
    var continuation: String? = null
    val listState = androidx.compose.foundation.lazy.LazyListState()
}

/** How solid the top bar is over Home, 0–1, from its kept scroll position: right after switching back too. */
internal fun homeBarSolid(fadePx: Float): Float {
    val state = HomeCache.listState
    return if (state.firstVisibleItemIndex > 0) 1f else (state.firstVisibleItemScrollOffset / fadePx).coerceIn(0f, 1f)
}

/** YouTube Music's home feed: quick picks, mixes, new releases. Personal when signed in. */
@Composable
fun HomeScreen(contentPadding: PaddingValues) {
    val app = LocalApp.current
    val retry = remember { Retry() }
    val library by app.library.state.collectAsState()
    val homeSettings by app.player.settings.collectAsState()
    val spotifyAccount by app.wave.spotify.account.state.collectAsState()
    // Spotify's recommendations only while signed in to it; YouTube Music's otherwise.
    val useSpotify = homeSettings.homeFeed == com.ruskcoder.wavemusic.data.HomeFeed.Spotify && spotifyAccount.signedIn
    // Reload when the account changes, so the feed turns personal after signing in.
    val key = app.ytm.signedIn to library.accountPlaylists.size.coerceAtMost(1)
    val cached = HomeCache.page.takeIf { HomeCache.key == key }
    // Only fetched when there's nothing for this account yet, or on retry.
    // Nothing from this session: the feed saved on the phone shows at once while it refreshes.
    val load = if (useSpotify) null else rememberLoad(key, retry, saved = { if (cached == null) app.ytm.saved { home() } else null }) {
        HomeCache.page.takeIf { HomeCache.key == key && retry.tick == 0 } ?: app.ytm.home().also {
            HomeCache.key = key
            HomeCache.page = it
            HomeCache.sections = it.sections
            HomeCache.continuation = it.continuation
        }
    }.let { if (it is Load.Loading && cached != null) Load.Ready(cached) else it }
    val page = (load as? Load.Ready)?.value
    val sections = remember(page) {
        mutableStateListOf<Section>().apply { addAll(if (page === HomeCache.page) HomeCache.sections else page?.sections.orEmpty()) }
    }
    var continuation by remember(page) { mutableStateOf(if (page === HomeCache.page) HomeCache.continuation else page?.continuation) }
    var busy by remember { mutableStateOf(false) }
    val listState = HomeCache.listState
    val spotifyHome = com.ruskcoder.wavemusic.ui.spotify.rememberSpotifyHome(useSpotify, retry.tick)
    // Pull to refresh: refetches the feed (the cached page stays up until the new one arrives).
    var refreshing by remember { mutableStateOf(false) }
    LaunchedEffect(page) { refreshing = false }
    LaunchedEffect(spotifyHome) { if ((spotifyHome as? Load.Ready)?.refreshing != true) refreshing = false }

    LaunchedEffect(listState, page) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .distinctUntilChanged()
            .collect { last ->
                val token = continuation ?: return@collect
                if (busy || last < listState.layoutInfo.totalItemsCount - 3) return@collect
                busy = true
                runCatching { app.ytm.homeMore(token) }.onSuccess { more ->
                    sections += more.sections
                    continuation = more.continuation.takeIf { more.sections.isNotEmpty() }
                    HomeCache.sections = sections.toList()
                    HomeCache.continuation = continuation
                }.onFailure { continuation = null }
                busy = false
            }
    }

    RefreshableList(
        refreshing = refreshing,
        onRefresh = {
            refreshing = true
            retry.retry()
        },
        topPadding = contentPadding.calculateTopPadding(),
    ) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding()),
    ) {
        if (homeSettings.showExplore) item(key = "explore") { ExploreButtons() }
        // Your own playlists first, as a quick row: the YouTube Music account's, then this phone's.
        val accountMine = library.accountPlaylists.filter { it.id != "LM" && it.id != "SE" }.take(8)
        val mine = library.playlists.take(8)
        if (accountMine.isNotEmpty() || mine.isNotEmpty()) {
            item(key = "mine-h") { com.ruskcoder.wavemusic.ui.components.SectionHeader("Your playlists", onMore = null) }
            item(key = "mine") {
                // The 6dp top matches the padding inside the shelf cards below, so this header
                // sits as far above its row as "Listen again" does.
                LazyRow(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(accountMine, key = { "a-${it.id}" }) { p ->
                        // Only the song count from YouTube's subtitle; the author is always you.
                        val count = p.subtitle.split(" • ").firstOrNull { part -> part.any { it.isDigit() } } ?: "YouTube Music"
                        PlaylistCard(p.title, count, onClick = { app.openPlaylist(p) }) {
                            com.ruskcoder.wavemusic.ui.components.Artwork(p.thumbnail, Modifier.size(140.dp), shape = RoundedCornerShape(12.dp))
                        }
                    }
                    items(mine, key = { "l-${it.id}" }) { p ->
                        PlaylistCard(p.name, "${p.songs.size} songs", onClick = { app.open(Route.LocalPlaylist(p.id)) }) {
                            Collage(p.songs, Modifier.size(140.dp).clip(RoundedCornerShape(12.dp)))
                        }
                    }
                }
            }
        }
        if (useSpotify) {
            when (spotifyHome) {
                Load.Loading -> item { LoadingState() }
                is Load.Failed -> item { ErrorState(spotifyHome.message, retry::retry) }
                is Load.Ready -> spotifyShelves(spotifyHome.value, app)
            }
        } else when (load) {
            null, Load.Loading -> item { LoadingState() }
            is Load.Failed -> item { ErrorState(load.message, retry::retry) }
            is Load.Ready -> {
                sections.forEachIndexed { i, s ->
                    section(s, app, "h$i-${s.title}", onMore = s.more?.let { ref -> { app.openMore(ref, s, "") } })
                }
                if (continuation != null) item(key = "more") { LoadingState() }
            }
        }
    }
    }
}

/** Pull down at the top of the list to refresh; the spinner shows below the top bar. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun RefreshableList(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    topPadding: androidx.compose.ui.unit.Dp,
    content: @Composable () -> Unit,
) {
    val state = androidx.compose.material3.pulltorefresh.rememberPullToRefreshState()
    androidx.compose.material3.pulltorefresh.PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = onRefresh,
        state = state,
        modifier = Modifier.fillMaxSize(),
        indicator = {
            androidx.compose.material3.pulltorefresh.PullToRefreshDefaults.Indicator(
                state = state,
                isRefreshing = refreshing,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = topPadding),
            )
        },
    ) {
        content()
    }
}

private enum class LibraryTab(val label: String) { Playlists("Playlists"), Albums("Albums"), Artists("Artists"), Downloads("Downloads") }

/** Playlists (phone and YouTube Music), saved albums and followed artists. */
@Composable
fun LibraryScreen(contentPadding: PaddingValues) {
    val app = LocalApp.current
    val colors = LocalWaveColors.current
    val library by app.library.state.collectAsState()
    var tab by rememberSaveable { mutableStateOf(LibraryTab.Playlists) }
    val signedIn = app.ytm.signedIn
    val likes by app.wave.likes.state.collectAsState()
    val librarySettings by app.player.settings.collectAsState()
    val spotify by app.wave.spotify.state.collectAsState()
    val spotifyAccount by app.wave.spotify.account.state.collectAsState()
    val downloads = rememberDownloadsView()
    // Which folders are open; kept while the app is open.
    val openFolders = rememberSaveable(saver = androidx.compose.runtime.saveable.listSaver<androidx.compose.runtime.snapshots.SnapshotStateList<String>, String>({ it.toList() }, { androidx.compose.runtime.mutableStateListOf(*it.toTypedArray()) })) { androidx.compose.runtime.mutableStateListOf<String>() }
    // Each section's playlists and folders, held so a drag can rearrange them.
    val shelves = remember { listOf(PlaylistShelf("youtube", "a"), PlaylistShelf("spotify", "sp"), PlaylistShelf("local", "l")) }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val edges = PaddingValues(top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding())
    // Only within one section: other rows, and other services' playlists, stay put.
    fun moved(from: Any, to: Any) {
        val shelf = shelves.firstOrNull { it.owns(from) } ?: return
        if (shelf.owns(to) && shelf.move(from, to, openFolders)) {
            haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.SegmentFrequentTick)
        }
    }
    val listState = rememberLazyListState()
    val reorder = sh.calvin.reorderable.rememberReorderableLazyListState(listState, scrollThresholdPadding = edges) { from, to -> moved(from.key, to.key) }
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val reorderGrid = sh.calvin.reorderable.rememberReorderableLazyGridState(gridState, scrollThresholdPadding = edges) { from, to -> moved(from.key, to.key) }
    val accountName = app.wave.account.info.collectAsState().value?.name
    val grid = tab == LibraryTab.Playlists && librarySettings.playlistGrid

    // Pull to refresh: reloads the YouTube Music account's playlists (this phone's are always current).
    var refreshing by remember { mutableStateOf(false) }
    val refreshScope = androidx.compose.runtime.rememberCoroutineScope()

    val chips: @Composable () -> Unit = {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LibraryTab.entries.forEach { t ->
                val selected = t == tab
                Text(
                    t.label,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (selected) colors.onAccent else colors.content,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (selected) colors.accent else controlTint())
                        .clickable { tab = t }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                )
            }
        }
    }

    /** The Playlists tab, into a list or a grid. */
    fun PlaylistsScope.playlists() {
        full("chips", chips)
        full("new") {
            ActionRow(Icons.Plus, "New playlist", if (signedIn || spotifyAccount.signedIn) "Choose a service" else "Saved on this phone") {
                app.askNewPlaylist { name, home -> app.newPlaylist(name, home) }
            }
        }
        // Signed in, it sits with the YouTube Music playlists instead.
        if (librarySettings.showLikedSongs && !signedIn) {
            full("liked") {
                val count = likes.songs.size
                ActionRow(Icons.Heart, "Liked songs", "$count ${if (count == 1) "song" else "songs"}") { app.open(Route.LikedSongs) }
            }
        }
        if (signedIn) {
            val account = library.accountPlaylists.filter { it.id != "LM" && it.id != "SE" }
            full("acc-h") {
                FolderSectionLabel("YouTube Music", library.syncing, onNewFolder = { app.askNewFolder("youtube") }) {
                    app.askNewPlaylist(com.ruskcoder.wavemusic.ui.menus.PlaylistHome.YouTube) { name, home -> app.newPlaylist(name, home) }
                }
            }
            if (librarySettings.showLikedSongs) {
                full("liked") {
                    val count = likes.songs.size
                    ActionRow(Icons.Heart, "Liked songs", "$count ${if (count == 1) "song" else "songs"}") { app.open(Route.LikedSongs) }
                }
            }
            val entries = account.map { p ->
                // Saved from someone else: its menu takes it out of the library instead of deleting it.
                val own = app.library.isOwn(p, accountName)
                // Your own: just the song count. Someone else's: who made it, then the count.
                val parts = p.subtitle.split(" • ").map { it.trim() }.filter { it.isNotEmpty() && it != "Playlist" && it != "Private" && it != "Unlisted" && it != "Public" }
                val counts = (if (own) parts.filter { part -> part.any { it.isDigit() } } else parts).joinToString(" • ").ifBlank { "Playlist" }
                FolderEntry(p.id, p.title, counts, p.thumbnail, open = { app.openPlaylist(p) }, more = { app.showPlaylistMenu(p, owned = own, saved = !own) })
            }
            val shelf = shelves[0]
            shelf(app, shelf, shelf.rows(library.folders, entries, library.order["youtube"], openFolders), "YouTube Music", entries, openFolders)
        }
        if (spotifyAccount.signedIn) {
            full("sp-h") {
                FolderSectionLabel("Spotify", spotify.syncing, onNewFolder = { app.askNewFolder("spotify") }) {
                    app.askNewPlaylist(com.ruskcoder.wavemusic.ui.menus.PlaylistHome.Spotify) { name, home -> app.newPlaylist(name, home) }
                }
            }
            if (spotifyAccount.expired) {
                full("sp-expired") { ActionRow(Icons.LogIn, "Sign in again", "Your Spotify session ended") { app.open(Route.SpotifyLogin) } }
            }
            spotify.error?.takeIf { !spotifyAccount.expired }?.let { e -> full("sp-error") { GroupLabel(e) } }
            if (librarySettings.showSpotifyLiked) {
                full("sp-liked") {
                    ActionRow(Icons.Heart, "Liked Songs", "On Spotify") {
                        app.open(Route.SpotifyPlaylist(com.ruskcoder.wavemusic.data.spotify.LIKED_URI, "Liked Songs", null))
                    }
                }
            }
            val entries = spotify.playlists.map { p ->
                val item = p.asItem()
                FolderEntry(p.uri, p.name, item.subtitle, p.art, open = { app.openPlaylist(item) }, more = { app.showPlaylistMenu(item) })
            }
            val shelf = shelves[1]
            shelf(app, shelf, shelf.rows(library.folders, entries, library.order["spotify"], openFolders), "Spotify", entries, openFolders)
        }
        if (library.playlists.isNotEmpty()) {
            full("local-h") {
                FolderSectionLabel("On this phone", false, onNewFolder = { app.askNewFolder("local") }) {
                    app.askNewPlaylist(com.ruskcoder.wavemusic.ui.menus.PlaylistHome.Local) { name, home -> app.newPlaylist(name, home) }
                }
            }
        }
        val localEntries = library.playlists.map { p ->
            FolderEntry(
                p.id, p.name, "${p.songs.size} ${if (p.songs.size == 1) "song" else "songs"}", p.songs.firstOrNull()?.thumbnailUrl,
                open = { app.open(Route.LocalPlaylist(p.id)) },
                more = { app.showLocalPlaylistMenu(p, signedIn) },
                artwork = { m -> Collage(p.songs, m) },
            )
        }
        val localShelf = shelves[2]
        shelf(app, localShelf, localShelf.rows(library.folders, localEntries, library.order["local"], openFolders), "Phone", localEntries, openFolders)
    }

    RefreshableList(
        refreshing = refreshing,
        onRefresh = {
            refreshing = true
            refreshScope.launch {
                app.library.refreshAccount()
                app.wave.likes.refresh()
                app.wave.spotify.refresh()
                refreshing = false
            }
        },
        topPadding = contentPadding.calculateTopPadding(),
    ) {
    if (grid) {
        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
            columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(if (librarySettings.playlistLarge) 2 else 3),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = edges,
        ) {
            GridPlaylists(this, reorderGrid, haptics).playlists()
        }
    } else {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = edges,
    ) {
        when (tab) {
            LibraryTab.Playlists -> ListPlaylists(this, reorder, haptics, playlistRowArt(librarySettings.playlistLarge)).playlists()
            LibraryTab.Albums -> {
                item(key = "chips") { chips() }
                if (library.albums.isEmpty()) item { EmptyState("No saved albums", "Tap the bookmark on an album to save it here.") }
                items(library.albums, key = { "al-${it.id}" }) { a ->
                    ItemRow(a, onClick = { app.openItem(a) }, onMore = { app.showAlbumMenu(a) })
                }
            }
            LibraryTab.Artists -> {
                item(key = "chips") { chips() }
                if (library.artists.isEmpty()) item { EmptyState("No followed artists", "Follow an artist from their page to see them here.") }
                items(library.artists, key = { "ar-${it.id}" }) { a ->
                    ItemRow(a, onClick = { app.openItem(a) }, onMore = { app.showArtistMenu(a) })
                }
            }
            LibraryTab.Downloads -> {
                item(key = "chips") { chips() }
                downloadsTab(downloads, app)
            }
        }
    }
    }
    }
}

/** A small heading over a group of rows; [loading] puts a spinner beside it. */
@Composable
private fun GroupLabel(text: String, loading: Boolean = false) {
    val color = LocalWaveColors.current.contentDim
    Row(Modifier.padding(start = 22.dp, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = color)
        // Fades in and out rather than popping.
        androidx.compose.animation.AnimatedVisibility(
            visible = loading,
            enter = androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(400)),
        ) {
            androidx.compose.material3.CircularProgressIndicator(Modifier.padding(start = 8.dp).size(12.dp), color = color, strokeWidth = 1.5.dp)
        }
    }
}

@Composable
private fun ActionRow(icon: Int, title: String, subtitle: String, onClick: () -> Unit) {
    val colors = LocalWaveColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = com.ruskcoder.wavemusic.ui.components.RowOuterInset)
            .clip(RoundedCornerShape(com.ruskcoder.wavemusic.ui.components.RowRadius))
            .clickable(onClick = onClick)
            .padding(start = com.ruskcoder.wavemusic.ui.components.RowInset, end = 10.dp, top = com.ruskcoder.wavemusic.ui.components.RowInset, bottom = com.ruskcoder.wavemusic.ui.components.RowInset),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)).background(controlTint()), contentAlignment = Alignment.Center) {
            WaveIcon(icon, size = 22.dp, tint = colors.content)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = colors.content)
            Text(subtitle, fontSize = 13.sp, color = colors.contentDim)
        }
    }
}

/** A card in the home screen's "Your playlists" row. */
@Composable
private fun PlaylistCard(title: String, subtitle: String, onClick: () -> Unit, art: @Composable () -> Unit) {
    Column(
        Modifier
            .width(140.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
    ) {
        art()
        Spacer(Modifier.height(8.dp))
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = LocalWaveColors.current.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
        // Pulled up under the title so the two read as one block.
        Text(
            subtitle,
            fontSize = 13.5.sp,
            color = LocalWaveColors.current.contentDim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.layout { measurable, constraints ->
                val pull = 3.dp.roundToPx()
                val p = measurable.measure(constraints)
                layout(p.width, (p.height - pull).coerceAtLeast(0)) { p.place(0, -pull) }
            },
        )
    }
}
