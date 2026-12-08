package com.ruskcoder.wavemusic.ui.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyColumn
import com.ruskcoder.wavemusic.ui.components.dragSelect
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.ruskcoder.wavemusic.data.Song
import com.ruskcoder.wavemusic.data.SongSort
import com.ruskcoder.wavemusic.data.SortOrder
import com.ruskcoder.wavemusic.data.innertube.Byline
import com.ruskcoder.wavemusic.data.sortSongs
import com.ruskcoder.wavemusic.ui.components.EmptyState
import com.ruskcoder.wavemusic.ui.components.ErrorState
import com.ruskcoder.wavemusic.ui.components.FrostedPage
import com.ruskcoder.wavemusic.ui.components.Icons
import com.ruskcoder.wavemusic.ui.components.LoadingState
import com.ruskcoder.wavemusic.ui.components.SkeletonList
import com.ruskcoder.wavemusic.ui.components.SongRow
import com.ruskcoder.wavemusic.ui.menus.showSongsMenu

/** How the songs past the first page are coming along. */
sealed interface MoreSongs {
    data object Done : MoreSongs
    data object Loading : MoreSongs
    class Failed(val retry: () -> Unit) : MoreSongs
}

/** The radio button under the header. */
class PageRadio(val enabled: Boolean, val busy: Boolean, val start: () -> Unit)

/**
 * The page every online song list uses, whichever service it comes from: the hero header (title,
 * who made it, song count and length), play, shuffle and radio, sort in the top bar, search, and
 * the songs. [T] is the service's own song; [song] draws it.
 */
@Composable
fun <T> SongListPage(
    listState: LazyListState,
    contentPadding: PaddingValues,
    title: String,
    art: String?,
    subtitle: String?,
    byline: Byline?,
    /** Nothing to show yet: the header draws skeleton lines. */
    loading: Boolean,
    /** A saved copy is up while the fresh one loads, or the rest is still loading. */
    refreshing: Boolean,
    /** Set when there's no page and it failed to load. */
    error: String?,
    onRetry: () -> Unit,
    songs: List<T>?,
    song: (T) -> Song,
    key: (index: Int, T) -> Any,
    sortKey: String,
    newestFirst: Boolean,
    /** Plays [list] from [index]; [inOrder] is true when it's the playlist's own order. */
    onPlay: (list: List<T>, index: Int, inOrder: Boolean) -> Unit,
    onShuffle: (List<T>) -> Unit,
    onSongMore: (T) -> Unit,
    radio: PageRadio?,
    more: MoreSongs,
    heroAspect: Float = 1f,
    subtitleDim: Boolean = true,
    swipeActions: Boolean = true,
    isCurrent: ((T) -> Boolean)? = null,
    /** The swipes, for songs that aren't YouTube songs as they are; null queues [song] itself. */
    onPlayNext: ((T) -> Unit)? = null,
    onAddToQueue: ((T) -> Unit)? = null,
    /** Extra actions for songs picked in multi-select, e.g. removing them from the playlist. */
    selectionExtras: ((List<T>) -> List<com.ruskcoder.wavemusic.ui.menus.ExtraAction>)? = null,
) {
    val query = rememberPageSearch()
    val search = rememberPageSearchScroll(listState)
    val all = songs.orEmpty()
    val default = SortOrder(SongSort.DateAdded, descending = newestFirst)
    var sort by rememberSort(sortKey, default)
    // Re-sorted only when the songs or the sort change, not on every recomposition.
    val sorted by remember(all, sort) { derivedStateOf { sortSongs(all.withIndex().toList(), sort, newestFirst) { song(it.value) } } }
    val sortedItems by remember(all, sort) { derivedStateOf { sorted.map { it.value } } }
    BarSort(sort, show = all.size > 1) { sort = it }
    // Hold a song to pick several.
    val app = com.ruskcoder.wavemusic.ui.nav.LocalApp.current
    val selection = com.ruskcoder.wavemusic.ui.components.rememberSelection()
    val shown by remember(sorted, query) { derivedStateOf { sorted.filter { song(it.value).matchesQuery(query) } } }
    val shownKeys = remember(shown) { shown.map { key(it.index, it.value) } }
    BindSelectionBar(selection, shownKeys) {
        val picked = shown.filter { key(it.index, it.value) in selection }.map { it.value }
        app.showSongsMenu(picked.map(song), selectionExtras?.invoke(picked).orEmpty(), onDone = selection::exit)
    }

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
                    title = title,
                    subtitle = subtitle?.let { AnnotatedString(it) },
                    metadata = null,
                    aspect = heroAspect,
                    loading = loading,
                    showMetadata = false,
                    subtitleDim = subtitleDim,
                    onTitleTop = { search.titleTop = it },
                    refreshing = refreshing,
                    byline = byline,
                )
            }
            item(key = "actions") {
                val ready = sortedItems.isNotEmpty()
                HeaderActions(
                    onPlay = if (ready) ({ onPlay(sortedItems, 0, sort == default) }) else null,
                    onShuffle = if (ready) ({ onShuffle(sortedItems) }) else null,
                ) {
                    if (radio != null) RoundAction(Icons.Radio, onClick = radio.start, enabled = radio.enabled, busy = radio.busy)
                }
            }
            when {
                songs == null && error != null -> item(key = "error") { ErrorState(error, onRetry) }
                songs == null -> item(key = "loading") { SkeletonList() }
                else -> {
                    if (all.isEmpty()) item(key = "empty") { EmptyState("This playlist is empty") }
                    if (all.isNotEmpty() && shown.isEmpty()) item(key = "nomatch") { EmptyState(modifier = Modifier.animateItem(), title = "No songs match \"$query\"") }
                    items(shown, key = { key(it.index, it.value) }) { entry ->
                        val rowKey = key(entry.index, entry.value)
                        SongRow(
                            remember(entry.value) { song(entry.value) },
                            modifier = Modifier.animateItem(),
                            selected = if (selection.active) rowKey in selection else null,
                            onLongClick = { selection.hold(rowKey) },
                            onClick = {
                                if (selection.active) selection.toggle(rowKey)
                                else onPlay(sortedItems, sorted.indexOf(entry).coerceAtLeast(0), sort == default)
                            },
                            onMore = { onSongMore(entry.value) },
                            swipeActions = swipeActions,
                            current = isCurrent?.invoke(entry.value),
                            onPlayNext = onPlayNext?.let { f -> { f(entry.value) } },
                            onAddToQueue = onAddToQueue?.let { f -> { f(entry.value) } },
                        )
                    }
                    when (more) {
                        is MoreSongs.Failed -> item(key = "more") { ErrorState("The rest of the songs didn't load", more.retry) }
                        MoreSongs.Loading -> item(key = "more") { LoadingState() }
                        MoreSongs.Done -> Unit
                    }
                }
            }
            item(key = "end") { Spacer(Modifier.height(24.dp)) }
            searchFill(search)
        }
    }
}
