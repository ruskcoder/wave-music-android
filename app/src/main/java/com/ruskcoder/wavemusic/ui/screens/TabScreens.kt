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

/** YouTube Music's home feed: quick picks, mixes, new releases. Personal when signed in. */
@Composable
fun HomeScreen(contentPadding: PaddingValues) {
    val app = LocalApp.current
    val retry = remember { Retry() }
    val library by app.library.state.collectAsState()
    val homeSettings by app.player.settings.collectAsState()
    // Reload when the account changes, so the feed turns personal after signing in.
    val key = app.ytm.signedIn to library.accountPlaylists.size.coerceAtMost(1)
    val cached = HomeCache.page.takeIf { HomeCache.key == key }
    // Only fetched when there's nothing for this account yet, or on retry.
    // Nothing from this session: the feed saved on the phone shows at once while it refreshes.
    val load = rememberLoad(key, retry, saved = { if (cached == null) app.ytm.saved { home() } else null }) {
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
    // Pull to refresh: refetches the feed (the cached page stays up until the new one arrives).
    var refreshing by remember { mutableStateOf(false) }
    LaunchedEffect(page) { refreshing = false }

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
        when (load) {
            Load.Loading -> item { LoadingState() }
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
    val downloads = rememberDownloadsView()
    // Pull to refresh: reloads the YouTube Music account's playlists (this phone's are always current).
    var refreshing by remember { mutableStateOf(false) }
    val refreshScope = androidx.compose.runtime.rememberCoroutineScope()

    RefreshableList(
        refreshing = refreshing,
        onRefresh = {
            refreshing = true
            refreshScope.launch {
                app.library.refreshAccount()
                app.wave.likes.refresh()
                refreshing = false
            }
        },
        topPadding = contentPadding.calculateTopPadding(),
    ) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding()),
    ) {
        item(key = "chips") {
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
        when (tab) {
            LibraryTab.Playlists -> {
                item(key = "new") {
                    ActionRow(Icons.Plus, "New playlist", if (signedIn) "On YouTube Music or this phone" else "Saved on this phone") {
                        app.askNewPlaylist { name, toAccount ->
                            app.scope.launch {
                                val target = app.library.createPlaylist(name, toAccount = toAccount)
                                app.toast("Created ${target.name}")
                            }
                        }
                    }
                }
                if (librarySettings.showLikedSongs) {
                    item(key = "liked") {
                        val count = likes.songs.size
                        ActionRow(Icons.Heart, "Liked songs", "$count ${if (count == 1) "song" else "songs"}") {
                            app.open(Route.LikedSongs)
                        }
                    }
                }
                if (signedIn) {
                    val account = library.accountPlaylists.filter { it.id != "LM" && it.id != "SE" }
                    if (account.isNotEmpty() || library.syncing) {
                        item(key = "acc-h") { GroupLabel("YouTube Music", loading = library.syncing) }
                    }
                    items(account, key = { "a-${it.id}" }) { p ->
                        // Your own playlists: no author line, just the song count where YouTube gives one.
                        val counts = p.subtitle.split(" • ").filter { part -> part.any { it.isDigit() } }
                        ItemRow(p.copy(subtitle = counts.joinToString(" • ").ifBlank { "Playlist" }), onClick = { app.openPlaylist(p) }, onMore = { app.showPlaylistMenu(p, owned = true) })
                    }
                }
                if (library.playlists.isNotEmpty()) {
                    item(key = "local-h") { GroupLabel("On this phone") }
                }
                items(library.playlists, key = { "l-${it.id}" }) { p ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = com.ruskcoder.wavemusic.ui.components.RowOuterInset)
                            .clip(RoundedCornerShape(com.ruskcoder.wavemusic.ui.components.RowRadius))
                            .clickable { app.open(Route.LocalPlaylist(p.id)) }
                            .padding(start = com.ruskcoder.wavemusic.ui.components.RowInset, top = com.ruskcoder.wavemusic.ui.components.RowInset, bottom = com.ruskcoder.wavemusic.ui.components.RowInset),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Collage(p.songs, Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)))
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Playlist • ${p.songs.size} songs", fontSize = 13.sp, color = colors.contentDim)
                        }
                        com.ruskcoder.wavemusic.ui.components.IconCircle(Icons.More, onClick = { app.showLocalPlaylistMenu(p, signedIn) }, tint = colors.contentDim)
                    }
                }
            }
            LibraryTab.Albums -> {
                if (library.albums.isEmpty()) item { EmptyState("No saved albums", "Tap the bookmark on an album to save it here.") }
                items(library.albums, key = { "al-${it.id}" }) { a ->
                    ItemRow(a, onClick = { app.openItem(a) }, onMore = { app.showAlbumMenu(a) })
                }
            }
            LibraryTab.Artists -> {
                if (library.artists.isEmpty()) item { EmptyState("No followed artists", "Follow an artist from their page to see them here.") }
                items(library.artists, key = { "ar-${it.id}" }) { a ->
                    ItemRow(a, onClick = { app.openItem(a) }, onMore = { app.showArtistMenu(a) })
                }
            }
            LibraryTab.Downloads -> downloadsTab(downloads, app)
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
