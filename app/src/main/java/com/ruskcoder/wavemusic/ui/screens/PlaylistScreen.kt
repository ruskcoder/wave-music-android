package com.ruskcoder.wavemusic.ui.screens

import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import com.ruskcoder.wavemusic.ui.components.dragSelect
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.ruskcoder.wavemusic.data.formatTotal
import com.ruskcoder.wavemusic.data.innertube.Thumbs
import com.ruskcoder.wavemusic.ui.components.EmptyState
import com.ruskcoder.wavemusic.ui.components.FrostedPage
import com.ruskcoder.wavemusic.ui.components.Icons
import com.ruskcoder.wavemusic.ui.components.SongRow
import com.ruskcoder.wavemusic.ui.menus.showSongsMenu
import com.ruskcoder.wavemusic.ui.components.artUrl
import com.ruskcoder.wavemusic.ui.menus.ExtraAction
import com.ruskcoder.wavemusic.ui.menus.showLocalPlaylistMenu
import com.ruskcoder.wavemusic.ui.menus.showSongMenu
import com.ruskcoder.wavemusic.ui.nav.LocalApp

/** A playlist stored on this phone. */
@Composable
fun LocalPlaylistScreen(id: String, contentPadding: PaddingValues) {
    val app = LocalApp.current
    val library by app.library.state.collectAsState()
    val playlist = library.playlists.firstOrNull { it.id == id }
    val listState = rememberLazyListState()
    val signedIn = app.ytm.signedIn
    BindBar(playlist?.name.orEmpty(), listState, onMore = playlist?.let { p -> { app.showLocalPlaylistMenu(p, signedIn) } })
    if (playlist == null) {
        FrostedPage { EmptyState("This playlist was deleted") }
        return
    }
    val query = rememberPageSearch()
    val search = rememberPageSearchScroll(listState)
    // A phone playlist keeps songs in the order they were added, oldest first.
    var sort by rememberSort("local:$id", com.ruskcoder.wavemusic.data.SortOrder(com.ruskcoder.wavemusic.data.SongSort.DateAdded, descending = false))
    val sorted = androidx.compose.runtime.remember(playlist.songs, sort) {
        com.ruskcoder.wavemusic.data.sortSongs(playlist.songs.withIndex().toList(), sort, newestFirst = false) { it.value }
    }
    val sortedSongs = sorted.map { it.value }
    BarSort(sort, show = playlist.songs.size > 1) { sort = it }
    // Hold a song to pick several. Keys are the rows' own (position in the playlist + song).
    fun rowKey(e: IndexedValue<com.ruskcoder.wavemusic.data.Song>) = "l${e.index}-${e.value.videoId}"
    val selection = com.ruskcoder.wavemusic.ui.components.rememberSelection()
    val shown = sorted.filter { it.value.matchesQuery(query) }
    val shownKeys = androidx.compose.runtime.remember(shown) { shown.map(::rowKey) }
    BindSelectionBar(selection, shownKeys) {
        val picked = shown.filter { rowKey(it) in selection }
        app.showSongsMenu(
            picked.map { it.value },
            listOf(ExtraAction(Icons.Trash, "Remove from playlist", destructive = true) { app.library.removeManyFromLocal(playlist.id, picked.map { it.index }.toSet()) }),
            onDone = selection::exit,
        )
    }
    val art = playlist.songs.firstOrNull()?.let { s -> s.thumbnailUrl?.let { Thumbs.square(it, 1080) } ?: s.artUrl() }
    // Row art fetched ahead of the scroll, in sorted order, so a fast fling doesn't land on grey.
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(sorted) { com.ruskcoder.wavemusic.ui.components.prefetchRowArt(context, sortedSongs) }

    FrostedPage(art = art) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().pageSearchScroll(search)
                .then(Modifier.dragSelect(listState, selection, shownKeys)),
            contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding()),
        ) {
            item(key = "header") {
                ImmersiveHeader(
                    art = art,
                    title = playlist.name,
                    subtitle = AnnotatedString(
                        "${playlist.songs.size} ${if (playlist.songs.size == 1) "song" else "songs"}" +
                            if (playlist.totalSec > 0) " • ${formatTotal(playlist.totalSec)}" else "",
                    ),
                    metadata = "On this phone",
                    subtitleDim = true,
                    onTitleTop = { search.titleTop = it },
                )
            }
            item(key = "actions") {
                HeaderActions(
                    onPlay = sortedSongs.takeIf { it.isNotEmpty() }?.let { { app.play(sortedSongs, 0, playlist.name) } },
                    onShuffle = sortedSongs.takeIf { it.isNotEmpty() }?.let { { app.shuffle(sortedSongs, playlist.name) } },
                ) {
                    RoundAction(
                        Icons.Radio,
                        onClick = { playlist.songs.firstOrNull()?.let(app.player::startRadio) },
                        enabled = playlist.songs.isNotEmpty(),
                        busy = playlist.songs.firstOrNull()?.let { "${it.title} radio" }?.let { it == app.player.radioStarting.collectAsStateWithLifecycle().value } == true,
                    )
                }
            }
            if (playlist.songs.isEmpty()) {
                item(key = "empty") { EmptyState("No songs yet", "Add songs from any song's menu.") }
            }
            if (playlist.songs.isNotEmpty() && shown.isEmpty()) item(key = "nomatch") { EmptyState(modifier = Modifier.animateItem(), title = "No songs match \"$query\"") }
            items(shown, key = ::rowKey) { entry ->
                val (i, song) = entry
                val key = rowKey(entry)
                SongRow(
                    song,
                    modifier = Modifier.animateItem(),
                    selected = if (selection.active) key in selection else null,
                    onLongClick = { selection.hold(key) },
                    onClick = {
                        if (selection.active) selection.toggle(key)
                        else app.play(sortedSongs, sorted.indexOf(entry).coerceAtLeast(0), playlist.name)
                    },
                    onMore = {
                        app.showSongMenu(
                            song,
                            listOf(ExtraAction(Icons.Trash, "Remove from playlist", destructive = true) { app.library.removeFromLocal(playlist.id, i) }),
                        )
                    },
                )
            }
            item(key = "end") { Spacer(Modifier.height(24.dp)) }
            searchFill(search)
        }
    }
}
