package com.ruskcoder.wavemusic.ui.screens

import androidx.compose.foundation.lazy.items
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.ruskcoder.wavemusic.data.PlaylistPageCache
import com.ruskcoder.wavemusic.data.Song
import com.ruskcoder.wavemusic.data.formatTotal
import com.ruskcoder.wavemusic.data.innertube.PlaylistItem
import com.ruskcoder.wavemusic.data.innertube.SongItem
import com.ruskcoder.wavemusic.ui.components.EmptyState
import com.ruskcoder.wavemusic.ui.components.ErrorState
import com.ruskcoder.wavemusic.ui.components.FrostedPage
import com.ruskcoder.wavemusic.ui.components.Icons
import com.ruskcoder.wavemusic.ui.components.LoadingState
import com.ruskcoder.wavemusic.ui.components.SkeletonList
import com.ruskcoder.wavemusic.ui.components.SongRow
import com.ruskcoder.wavemusic.ui.menus.ExtraAction
import com.ruskcoder.wavemusic.ui.menus.showPlaylistMenu
import com.ruskcoder.wavemusic.ui.menus.showSongMenu
import com.ruskcoder.wavemusic.ui.nav.LocalApp
import com.ruskcoder.wavemusic.ui.nav.Load
import com.ruskcoder.wavemusic.ui.nav.Retry
import com.ruskcoder.wavemusic.ui.nav.rememberLoad
import com.ruskcoder.wavemusic.ui.nav.rememberPageLoad
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * "24 songs • 1h 12m 5s". The count comes from the header when it has one (long playlists load in
 * pages); the length is summed when every song is loaded, else read from the header.
 */
private fun playlistStats(page: com.ruskcoder.wavemusic.data.innertube.PlaylistPage, songs: List<Song>, complete: Boolean): String {
    val stats = page.stats.orEmpty()
    val count = Regex("""([\d,]+)\s+(tracks?|songs?|videos?|episodes?)""", RegexOption.IGNORE_CASE)
        .find(stats)?.groupValues?.get(1)?.replace(",", "")?.toIntOrNull() ?: songs.size
    val summed = songs.sumOf { it.durationSec }
    val seconds = if (complete) summed else parseLength(stats) ?: summed
    val noun = if (count == 1) "song" else "songs"
    return if (seconds > 0) "$count $noun • ${formatTotal(seconds)}" else "$count $noun"
}

/** Reads "2 hours, 5 minutes" / "45 minutes" / "1 hour" from a playlist header, in seconds. */
private fun parseLength(stats: String): Int? {
    fun part(unit: String) = Regex("""(\d+)\+?\s+$unit""", RegexOption.IGNORE_CASE).find(stats)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    val total = part("hours?") * 3600 + part("minutes?") * 60 + part("seconds?")
    return total.takeIf { it > 0 }
}

/**
 * A YouTube Music playlist: community and editorial playlists, the user's own, and "See all"
 * lists like an artist's top songs. More songs load as you scroll.
 */
@Composable
fun OnlinePlaylistScreen(
    id: String,
    params: String?,
    preview: PlaylistItem?,
    titleOverride: String?,
    contentPadding: PaddingValues,
    subtitleOverride: String? = null,
    heroArt: String? = null,
) {
    val app = LocalApp.current
    val retry = remember { Retry() }
    // Shown from the cache at once when opened before, then refreshed in the background.
    // This session's copy wins over the one saved on the phone: adding or removing songs edits it
    // (see PlaylistPageCache), so the change shows at once while the fresh page loads.
    val load = rememberPageLoad(id to params, retry) { playlist(id, params).also { PlaylistPageCache[id, params] = it } }
    val page = remember(load) { PlaylistPageCache[id, params] ?: (load as? Load.Ready)?.value }
    val listState = rememberLazyListState()

    val songs = remember(page) { mutableStateListOf<Song>().apply { page?.songs?.let(::addAll) } }
    var continuation by remember(page) { mutableStateOf(page?.continuation) }
    var loadingMore by remember { mutableStateOf(false) }

    // Load the next batch when the last few rows come into view.
    LaunchedEffect(listState, page) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .distinctUntilChanged()
            .collect { last ->
                val token = continuation ?: return@collect
                if (loadingMore || last < listState.layoutInfo.totalItemsCount - 6) return@collect
                loadingMore = true
                runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { app.ytm.playlistMore(token) } }.onSuccess { more ->
                    val have = songs.map { it.videoId }.toHashSet()
                    songs += more.items.filterIsInstance<SongItem>().map { it.song }.filter { have.add(it.videoId) }
                    continuation = more.continuation.takeIf { more.items.isNotEmpty() }
                }.onFailure { continuation = null }
                loadingMore = false
            }
    }

    // Row art fetched ahead of the scroll, so a fast fling doesn't land on grey squares. Runs
    // again as more songs load; art already on the phone is skipped by the cache.
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(page, songs.size) {
        if (songs.isNotEmpty()) com.ruskcoder.wavemusic.ui.components.prefetchRowArt(context, songs.toList())
    }

    val title = titleOverride ?: page?.title ?: preview?.title.orEmpty()
    val thumbnail = page?.thumbnail ?: preview?.thumbnail
    // Opened from an artist ("Top songs"): reuse the artist banner, already in the image cache,
    // at the artist header's shape, so the hero shows at once instead of loading again.
    val art = heroArt ?: thumbnail
    val item = PlaylistItem(id, title, page?.author ?: preview?.subtitle.orEmpty(), thumbnail)
    BindBar(title, listState, onMore = {
        // Every song already here: the menu needn't load them again.
        app.showPlaylistMenu(item, owned = page?.editable == true, songs = if (page != null && continuation == null) songs.toList() else null)
    })
    val loading = page == null && load is Load.Loading
    // The saved (or this session's) copy is up and the fresh one is still on its way.
    val refreshing = page != null && (load is Load.Loading || (load as? Load.Ready)?.refreshing == true)
    val query = rememberPageSearch()
    val search = rememberPageSearchScroll(listState)
    // YouTube's Liked songs list newest first; other playlists in the order songs were added.
    val newestFirst = id == "LM"
    var sort by rememberSort("playlist:$id", com.ruskcoder.wavemusic.data.SortOrder(com.ruskcoder.wavemusic.data.SongSort.DateAdded, descending = newestFirst))
    // Re-sorted only when the songs or the sort change, not on every recomposition.
    val sorted by remember(songs, sort) {
        androidx.compose.runtime.derivedStateOf { com.ruskcoder.wavemusic.data.sortSongs(songs.withIndex().toList(), sort, newestFirst) { it.value } }
    }
    // Keyed like [sorted]: a new page brings a new song list, and this must follow it (keyed on
    // nothing, it kept reading the first, empty list and taps played nothing).
    val sortedSongs by remember(songs, sort) { androidx.compose.runtime.derivedStateOf { sorted.map { it.value } } }

    FrostedPage(art = art) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().pageSearchScroll(search),
            contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding()),
        ) {
            item(key = "header") {
                if (subtitleOverride != null) {
                    // From an artist the hero is just two lines: "Top songs" and the artist.
                    ImmersiveHeader(
                        art = art,
                        title = title,
                        subtitle = AnnotatedString(subtitleOverride),
                        metadata = null,
                        aspect = if (heroArt != null) 0.86f else 1f,
                        loading = loading,
                        showMetadata = false,
                        onTitleTop = { search.titleTop = it },
                        refreshing = refreshing,
                    )
                } else {
                    // The same two lines loading and loaded: title, then song count and length.
                    ImmersiveHeader(
                        art = art,
                        title = title,
                        subtitle = page?.let { AnnotatedString(playlistStats(it, songs, continuation == null)) },
                        metadata = null,
                        aspect = if (heroArt != null) 0.86f else 1f,
                        loading = loading,
                        showMetadata = false,
                        subtitleDim = true,
                        onTitleTop = { search.titleTop = it },
                        trailing = if (songs.size > 1) ({ SortButton(sort) { sort = it } }) else null,
                        refreshing = refreshing,
                    )
                }
            }
            item(key = "actions") {
                HeaderActions(
                    onPlay = sortedSongs.takeIf { it.isNotEmpty() }?.let { { app.play(sortedSongs, 0, title) } },
                    onShuffle = sortedSongs.takeIf { it.isNotEmpty() }?.let { { app.shuffle(sortedSongs, title) } },
                ) {
                    RoundAction(
                        Icons.Radio,
                        onClick = { app.player.playWatch(null, "RDAMPL$id", null, "$title radio") },
                        enabled = !loading,
                        busy = app.player.radioStarting.collectAsStateWithLifecycle().value == "$title radio",
                    )
                }
            }
            when {
                page == null && load is Load.Failed -> item(key = "error") { ErrorState(load.message, retry::retry) }
                page == null -> item(key = "loading") { SkeletonList() }
                else -> {
                    if (songs.isEmpty()) item(key = "empty") { EmptyState("This playlist is empty") }
                    val shown = sorted.filter { it.value.matchesQuery(query) }
                    if (songs.isNotEmpty() && shown.isEmpty()) item(key = "nomatch") { EmptyState(modifier = Modifier.animateItem(), title = "No songs match \"$query\"") }
                    items(shown, key = { "p${it.index}-${it.value.videoId}" }) { entry ->
                        val song = entry.value
                        SongRow(
                            song,
                            modifier = Modifier.animateItem(),
                            onClick = { app.play(sortedSongs, sorted.indexOf(entry).coerceAtLeast(0), title) },
                            onMore = {
                                val extras = if (page?.editable == true && song.setVideoId != null) {
                                    listOf(
                                        ExtraAction(Icons.Trash, "Remove from playlist", destructive = true) {
                                            app.scope.launch {
                                                runCatching { app.ytm.removeFromPlaylist(id, song.videoId, song.setVideoId) }
                                                    .onSuccess {
                                                        songs.remove(song)
                                                        PlaylistPageCache.removed(id, song.videoId, song.setVideoId)
                                                        app.toast("Removed from $title")
                                                    }
                                                    .onFailure { app.toast("Couldn't remove it") }
                                            }
                                        },
                                    )
                                } else {
                                    emptyList()
                                }
                                app.showSongMenu(song, extras)
                            },
                        )
                    }
                    if (continuation != null) item(key = "more") { LoadingState() }
                }
            }
            item(key = "end") { Spacer(Modifier.height(24.dp)) }
            searchFill(search)
        }
    }
}
