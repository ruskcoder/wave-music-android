package dev.wave.music.ui.screens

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
import dev.wave.music.data.Song
import dev.wave.music.data.formatTotal
import dev.wave.music.data.innertube.PlaylistItem
import dev.wave.music.data.innertube.SongItem
import dev.wave.music.ui.components.EmptyState
import dev.wave.music.ui.components.ErrorState
import dev.wave.music.ui.components.FrostedPage
import dev.wave.music.ui.components.Icons
import dev.wave.music.ui.components.LoadingState
import dev.wave.music.ui.components.SkeletonList
import dev.wave.music.ui.components.SongRow
import dev.wave.music.ui.menus.ExtraAction
import dev.wave.music.ui.menus.showPlaylistMenu
import dev.wave.music.ui.menus.showSongMenu
import dev.wave.music.ui.nav.LocalApp
import dev.wave.music.ui.nav.Load
import dev.wave.music.ui.nav.Retry
import dev.wave.music.ui.nav.rememberLoad
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * "24 songs • 1h 12m 5s". The count comes from the header when it has one (long playlists load in
 * pages); the length is summed when every song is loaded, else read from the header.
 */
private fun playlistStats(page: dev.wave.music.data.innertube.PlaylistPage, songs: List<Song>, complete: Boolean): String {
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

/** Playlists opened this session, by id and params, so reopening one shows it straight away. */
private val PlaylistCache = java.util.concurrent.ConcurrentHashMap<String, dev.wave.music.data.innertube.PlaylistPage>()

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
    val cacheKey = "$id|$params"
    val load = rememberLoad(id to params, retry) { app.ytm.playlist(id, params).also { PlaylistCache[cacheKey] = it } }
    val page = (load as? Load.Ready)?.value ?: PlaylistCache[cacheKey]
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
                runCatching { app.ytm.playlistMore(token) }.onSuccess { more ->
                    val have = songs.map { it.videoId }.toHashSet()
                    songs += more.items.filterIsInstance<SongItem>().map { it.song }.filter { have.add(it.videoId) }
                    continuation = more.continuation.takeIf { more.items.isNotEmpty() }
                }.onFailure { continuation = null }
                loadingMore = false
            }
    }

    val title = titleOverride ?: page?.title ?: preview?.title.orEmpty()
    val thumbnail = page?.thumbnail ?: preview?.thumbnail
    // Opened from an artist ("Top songs"): reuse the artist banner, already in the image cache,
    // at the artist header's shape, so the hero shows at once instead of loading again.
    val art = heroArt ?: thumbnail
    val item = PlaylistItem(id, title, page?.author ?: preview?.subtitle.orEmpty(), thumbnail)
    BindBar(title, listState, onMore = { app.showPlaylistMenu(item, owned = page?.editable == true) })
    val loading = page == null && load is Load.Loading
    val query = rememberPageSearch()
    val search = rememberPageSearchScroll(listState)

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
                    )
                }
            }
            item(key = "actions") {
                HeaderActions(
                    onPlay = songs.takeIf { it.isNotEmpty() }?.let { { app.play(songs.toList(), 0, title) } },
                    onShuffle = songs.takeIf { it.isNotEmpty() }?.let { { app.shuffle(songs.toList(), title) } },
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
                    val shown = songs.withIndex().filter { it.value.matchesQuery(query) }
                    if (songs.isNotEmpty() && shown.isEmpty()) item(key = "nomatch") { EmptyState(modifier = Modifier.animateItem(), title = "No songs match \"$query\"") }
                    items(shown, key = { "p${it.index}-${it.value.videoId}" }) { (i, song) ->
                        SongRow(
                            song,
                            modifier = Modifier.animateItem(),
                            onClick = { app.play(songs.toList(), i, title) },
                            onMore = {
                                val extras = if (page?.editable == true && song.setVideoId != null) {
                                    listOf(
                                        ExtraAction(Icons.Trash, "Remove from playlist", destructive = true) {
                                            app.scope.launch {
                                                runCatching { app.ytm.removeFromPlaylist(id, song.videoId, song.setVideoId) }
                                                    .onSuccess { songs.remove(song); app.toast("Removed from $title") }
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
