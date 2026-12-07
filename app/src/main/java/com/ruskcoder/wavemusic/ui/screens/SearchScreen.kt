package com.ruskcoder.wavemusic.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruskcoder.wavemusic.data.innertube.AlbumItem
import com.ruskcoder.wavemusic.data.innertube.ArtistItem
import com.ruskcoder.wavemusic.data.innertube.PlaylistItem
import com.ruskcoder.wavemusic.data.innertube.SearchFilter
import com.ruskcoder.wavemusic.data.innertube.SearchSuggestions
import com.ruskcoder.wavemusic.data.innertube.SongItem
import com.ruskcoder.wavemusic.data.innertube.TopResult
import com.ruskcoder.wavemusic.data.innertube.YtItem
import com.ruskcoder.wavemusic.ui.components.Artwork
import com.ruskcoder.wavemusic.ui.components.EmptyState
import com.ruskcoder.wavemusic.ui.components.ErrorState
import com.ruskcoder.wavemusic.ui.components.GlassPanel
import com.ruskcoder.wavemusic.ui.components.IconCircle
import com.ruskcoder.wavemusic.ui.components.Icons
import com.ruskcoder.wavemusic.ui.components.ItemRow
import com.ruskcoder.wavemusic.ui.components.artUrl
import com.ruskcoder.wavemusic.ui.components.LoadingState
import com.ruskcoder.wavemusic.ui.components.PillButton
import com.ruskcoder.wavemusic.ui.components.SectionHeader
import com.ruskcoder.wavemusic.ui.components.WaveIcon
import com.ruskcoder.wavemusic.ui.components.controlTint
import com.ruskcoder.wavemusic.ui.menus.openItem
import com.ruskcoder.wavemusic.ui.menus.showItemMenu
import com.ruskcoder.wavemusic.ui.nav.AppController
import com.ruskcoder.wavemusic.ui.nav.LocalApp
import com.ruskcoder.wavemusic.ui.nav.Load
import com.ruskcoder.wavemusic.ui.nav.Retry
import com.ruskcoder.wavemusic.ui.nav.rememberLoad
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Search state, held by the shell so the bar (drawn in the top bar's glass) and the page share it. */
@Stable
class SearchController {
    var field by mutableStateOf(TextFieldValue(""))
    /** The query whose results are shown; null while typing a new one. */
    var submitted by mutableStateOf<String?>(null)
    var filter by mutableStateOf<SearchFilter?>(null)
    var focused by mutableStateOf(false)
    /** Search Spotify instead of YouTube Music (only with a linked account). */
    var spotify by mutableStateOf(false)
    val focus = FocusRequester()

    /** Something was played from this search; leaving the tab then starts the next search fresh. */
    var played by mutableStateOf(false)

    /** Back to an empty bar. */
    fun clear() {
        field = TextFieldValue("")
        submitted = null
        filter = null
        played = false
    }

    fun submit(query: String, app: AppController) {
        val q = query.trim()
        if (q.isEmpty()) return
        field = TextFieldValue(q, TextRange(q.length))
        submitted = q
        filter = null
        app.library.addRecentSearch(q)
    }
}

/** The search field that sits in the top bar on the Search tab. */
@Composable
fun SearchBar(controller: SearchController, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val colors = LocalWaveColors.current
    val focusManager = LocalFocusManager.current
    Row(
        modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(CircleShape)
            .background(controlTint())
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WaveIcon(Icons.Search, size = 20.dp, tint = colors.contentDim)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (controller.field.text.isEmpty()) {
                Text("Songs, albums, artists, playlists", fontSize = 15.sp, color = colors.contentDim, maxLines = 1)
            }
            BasicTextField(
                value = controller.field,
                onValueChange = {
                    controller.field = it
                    if (it.text != controller.submitted) controller.submitted = null
                },
                singleLine = true,
                textStyle = TextStyle(fontFamily = com.ruskcoder.wavemusic.ui.theme.Lexend, fontSize = 16.sp, color = colors.content),
                cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    controller.submit(controller.field.text, app)
                    focusManager.clearFocus()
                }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(controller.focus)
                    .onFocusChanged { controller.focused = it.isFocused },
            )
        }
        if (controller.field.text.isNotEmpty()) {
            IconCircle(Icons.Close, onClick = {
                controller.field = TextFieldValue("")
                controller.submitted = null
                runCatching { controller.focus.requestFocus() }
            }, size = 38.dp, iconSize = 18.dp, tint = colors.contentDim)
        }
    }
}

@Composable
fun SearchScreen(controller: SearchController, contentPadding: PaddingValues) {
    val submitted = controller.submitted
    LaunchedEffect(Unit) {
        if (submitted == null) {
            delay(120)
            runCatching { controller.focus.requestFocus() }
        }
    }
    if (submitted == null || controller.focused && controller.field.text != submitted) {
        Suggestions(controller, contentPadding)
    } else if (controller.spotify && LocalApp.current.wave.spotify.account.state.collectAsState().value.signedIn) {
        SpotifyResults(controller, submitted, contentPadding)
    } else {
        Results(controller, submitted, contentPadding)
    }
}

@Composable
private fun Suggestions(controller: SearchController, contentPadding: PaddingValues) {
    val app = LocalApp.current
    val colors = LocalWaveColors.current
    val focusManager = LocalFocusManager.current
    val query = controller.field.text.trim()
    val library by app.library.state.collectAsState()
    var suggestions by remember { mutableStateOf<SearchSuggestions?>(null) }
    LaunchedEffect(query) {
        if (query.isEmpty()) {
            suggestions = null
            return@LaunchedEffect
        }
        delay(180)
        suggestions = runCatching { app.ytm.suggestions(query) }.getOrNull()
        // Warm the likeliest song in the background, so tapping it starts at once.
        suggestions?.items?.filterIsInstance<SongItem>()?.firstOrNull()?.let { app.player.preloadSong(it.song.videoId) }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = contentPadding.calculateTopPadding() + 4.dp, bottom = contentPadding.calculateBottomPadding()),
    ) {
        if (query.isEmpty()) {
            if (library.recentSearches.isEmpty()) {
                item { EmptyState("Search YouTube Music", "Find songs, albums, artists and playlists.") }
            } else {
                item { SectionHeader("Recent searches") }
                items(library.recentSearches.distinct(), key = { "r-$it" }) { recent ->
                    QueryRow(recent, Icons.History, onClick = {
                        controller.submit(recent, app)
                        focusManager.clearFocus()
                    }, trailing = Icons.Close, onTrailing = { app.library.removeRecentSearch(recent) })
                }
            }
        } else {
            val s = suggestions
            val suggested = s?.items.orEmpty().distinctBy { it.key }
            // The first suggested song is most likely what's being typed: it goes above the
            // query suggestions; the other suggestions follow them.
            val lead = suggested.filterIsInstance<SongItem>().firstOrNull()
            val rest = if (lead != null) suggested - lead else suggested
            // Rows keep their keys while typing, so they glide to new places, fade in and out.
            if (lead != null) {
                item(key = "i-${lead.key}") {
                    Box(Modifier.animateItem()) { SuggestedItem(lead, app, focusManager) }
                }
            }
            items(s?.queries.orEmpty().distinct(), key = { "q-$it" }) { q ->
                Box(Modifier.animateItem()) {
                    QueryRow(q, Icons.Search, onClick = {
                        controller.submit(q, app)
                        focusManager.clearFocus()
                    }, trailing = Icons.ArrowUpLeft, onTrailing = {
                        controller.field = TextFieldValue("$q ", TextRange(q.length + 1))
                    })
                }
            }
            if (rest.isNotEmpty()) {
                item(key = "gap") { Spacer(Modifier.height(8.dp).animateItem()) }
                items(rest, key = { "i-${it.key}" }) { item ->
                    Box(Modifier.animateItem()) { SuggestedItem(item, app, focusManager) }
                }
            }
        }
    }
}

@Composable
private fun SuggestedItem(item: YtItem, app: AppController, focusManager: androidx.compose.ui.focus.FocusManager) {
    if (item is SongItem) {
        com.ruskcoder.wavemusic.ui.components.SongRow(
            item.song,
            onClick = {
                focusManager.clearFocus()
                app.openItem(item)
            },
            onMore = { app.showItemMenu(item) },
        )
    } else {
        ItemRow(item, onClick = {
            focusManager.clearFocus()
            app.openItem(item)
        }, onMore = { app.showItemMenu(item) })
    }
}

@Composable
private fun QueryRow(text: String, icon: Int, onClick: () -> Unit, trailing: Int, onTrailing: () -> Unit) {
    val colors = LocalWaveColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WaveIcon(icon, size = 20.dp, tint = colors.contentDim)
        Spacer(Modifier.width(18.dp))
        Text(text, fontSize = 16.sp, color = colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        IconCircle(trailing, onClick = onTrailing, tint = colors.contentDim, size = 42.dp, iconSize = 18.dp)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Results(controller: SearchController, query: String, contentPadding: PaddingValues) {
    val app = LocalApp.current
    val retry = remember { Retry() }
    val filter = controller.filter
    // The unfiltered page also tells us which filter chips exist.
    val allLoad = rememberLoad(query, retry) { app.ytm.search(query) }
    LaunchedEffect(allLoad) {
        val page = (allLoad as? Load.Ready)?.value ?: return@LaunchedEffect
        val top = (page.top?.item as? SongItem) ?: page.top?.songs?.firstOrNull() ?: page.items.filterIsInstance<SongItem>().firstOrNull()
        top?.let { app.player.preloadSong(it.song.videoId) }
    }
    val filtered = if (filter != null) rememberLoad(query to filter, retry) { app.ytm.search(query, filter.params) } else null
    val filters = (allLoad as? Load.Ready)?.value?.filters.orEmpty()
        .filter { it.label in setOf("Songs", "Videos", "Albums", "Artists", "Community playlists", "Featured playlists", "Profiles") }

    val listState = remember(query, filter) { androidx.compose.foundation.lazy.LazyListState() }
    val extra = remember(query, filter) { mutableStateListOf<YtItem>() }
    var continuation by remember(query, filter, filtered) { mutableStateOf((filtered as? Load.Ready)?.value?.continuation) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(listState, filtered) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .distinctUntilChanged()
            .collect { last ->
                val token = continuation ?: return@collect
                if (busy || last < listState.layoutInfo.totalItemsCount - 6) return@collect
                busy = true
                runCatching { app.ytm.searchMore(token) }.onSuccess { more ->
                    extra += more.items
                    continuation = more.continuation.takeIf { more.items.isNotEmpty() }
                }.onFailure { continuation = null }
                busy = false
            }
    }

    val load = filtered ?: allLoad
    // Fetch result art in list order up front, so rows below the fold already have it.
    val context = androidx.compose.ui.platform.LocalContext.current
    val readyPage = (load as? Load.Ready)?.value
    LaunchedEffect(readyPage, extra.size) {
        val page = readyPage ?: return@LaunchedEffect
        com.ruskcoder.wavemusic.ui.components.prefetchItemArt(context, page.top?.songs.orEmpty() + page.items + extra.toList())
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding()),
    ) {
        stickyHeader(key = "chips") { Column {
            if (app.wave.spotify.account.state.collectAsState().value.signedIn) SourceChips(controller)
            LazyRow(
                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item { Chip("All", filter == null) { controller.filter = null } }
                items(filters, key = { it.label }) { f ->
                    Chip(f.label.replace("Community playlists", "Playlists").replace("Featured playlists", "Featured"), filter?.label == f.label) {
                        controller.filter = f
                    }
                }
            }
        } }
        when (load) {
            Load.Loading -> item { LoadingState() }
            is Load.Failed -> item { ErrorState(load.message, retry::retry) }
            is Load.Ready -> {
                val page = load.value
                val all = (page.items + extra).distinctBy { it.key }
                if (filter == null) page.top?.let { top -> item(key = "top") { TopResultCard(top) } }
                if (all.isEmpty() && page.top == null) item { EmptyState("No results for \"$query\"") }
                val songs = all.filterIsInstance<SongItem>().map { it.song }
                items(all, key = { "r-${it.key}" }) { item -> ListItem(item, app, songs, "Search: $query") }
                if (continuation != null) item(key = "more") { LoadingState() }
            }
        }
    }
}

/** YouTube Music or Spotify: which one is searched. */
@Composable
private fun SourceChips(controller: SearchController) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip("YouTube Music", !controller.spotify) { controller.spotify = false }
        Chip("Spotify", controller.spotify) { controller.spotify = true }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SpotifyResults(controller: SearchController, query: String, contentPadding: PaddingValues) {
    val results = com.ruskcoder.wavemusic.ui.spotify.rememberSpotifySearch(query)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding()),
    ) {
        stickyHeader(key = "sources") { Box(Modifier.padding(bottom = 8.dp)) { SourceChips(controller) } }
        results()
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalWaveColors.current
    Text(
        label,
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        color = if (selected) colors.onAccent else colors.content,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) colors.accent else controlTint())
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
    )
}

/** The big card at the top of "All" results, as in ArchiveTune: art, name, buttons, then its songs. */
@Composable
private fun TopResultCard(top: TopResult) {
    val app = LocalApp.current
    val colors = LocalWaveColors.current
    val item = top.item
    Column(Modifier.padding(top = 4.dp, bottom = 8.dp)) {
        GlassPanel {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { app.openItem(item) }
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(item.artUrl(288), Modifier.size(84.dp), if (item is ArtistItem) CircleShape else RoundedCornerShape(12.dp))
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = colors.content, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(top.subtitle.ifBlank { kindOf(item) }, fontSize = 13.sp, color = colors.contentDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (item) {
                    is SongItem -> PillButton("Play", Icons.PlayFilled, onClick = { app.player.startRadio(item.song) }, primary = true)
                    is ArtistItem -> {
                        PillButton("Shuffle", Icons.Shuffle, onClick = {
                            app.scope.launch {
                                runCatching { app.ytm.artist(item.id) }.onSuccess { p -> p.shuffle?.let { w -> app.player.playWatch(w.videoId, w.playlistId, w.params, p.name) } }
                            }
                        }, primary = true)
                        PillButton("Mix", Icons.Radio, onClick = {
                            app.scope.launch {
                                runCatching { app.ytm.artist(item.id) }.onSuccess { p -> p.radio?.let { w -> app.player.playWatch(w.videoId, w.playlistId, w.params, "${p.name} mix") } }
                            }
                        })
                    }
                    is AlbumItem, is PlaylistItem -> PillButton("Open", Icons.ChevronRight, onClick = { app.openItem(item) }, primary = true)
                }
                Spacer(Modifier.weight(1f))
                IconCircle(Icons.More, onClick = { app.showItemMenu(item) }, background = controlTint())
            }
        }
        if (top.songs.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            val songs = top.songs.map { it.song }
            top.songs.forEach { s -> ListItem(s, app, songs, top.item.title) }
        }
    }
}

private fun kindOf(item: YtItem) = when (item) {
    is SongItem -> "Song"
    is AlbumItem -> item.type ?: "Album"
    is ArtistItem -> "Artist"
    is PlaylistItem -> "Playlist"
}
