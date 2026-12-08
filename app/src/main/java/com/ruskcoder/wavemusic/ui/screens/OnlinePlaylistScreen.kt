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
import androidx.compose.runtime.collectAsState
import com.ruskcoder.wavemusic.data.spotify.LIKED_URI
import com.ruskcoder.wavemusic.data.spotify.SpotifyTrack
import com.ruskcoder.wavemusic.ui.components.LocalNowPlaying
import com.ruskcoder.wavemusic.ui.spotify.playSpotify
import com.ruskcoder.wavemusic.ui.spotify.showSpotifyMenu
import com.ruskcoder.wavemusic.ui.spotify.showSpotifyTrackMenu
import com.ruskcoder.wavemusic.ui.spotify.spotifyRadio
import com.ruskcoder.wavemusic.ui.spotify.spotifyPlayNext
import com.ruskcoder.wavemusic.ui.spotify.spotifyAddToQueue
import com.ruskcoder.wavemusic.ui.spotify.spotifyTask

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
        app.showPlaylistMenu(item, owned = page?.editable == true, saved = page?.editable != true && app.library.state.value.accountPlaylists.any { it.id == id || it.id == "VL$id" || "VL" + it.id == id }, songs = if (page != null && continuation == null) songs.toList() else null)
    })
    val loading = page == null && load is Load.Loading
    val radioName = "$title radio"
    val radioBusy = app.player.radioStarting.collectAsStateWithLifecycle().value == radioName

    SongListPage(
        listState = listState,
        contentPadding = contentPadding,
        title = title,
        art = art,
        // From an artist the hero is just two lines: "Top songs" and the artist.
        subtitle = subtitleOverride ?: page?.let { playlistStats(it, songs, continuation == null) },
        subtitleDim = subtitleOverride == null,
        // Your own playlist names its people only once others have joined it.
        byline = page?.byline?.takeIf { (!page.editable || it.photos.size > 1) && subtitleOverride == null },
        heroAspect = if (heroArt != null) 0.86f else 1f,
        loading = loading,
        // The saved (or this session's) copy is up and the fresh one is still on its way.
        refreshing = page != null && (load is Load.Loading || (load as? Load.Ready)?.refreshing == true),
        error = (load as? Load.Failed)?.message,
        onRetry = retry::retry,
        songs = if (page == null) null else songs,
        song = { it },
        key = { i, s -> "p$i-${s.videoId}" },
        // YouTube's Liked songs list newest first; other playlists in the order songs were added.
        sortKey = "playlist:$id",
        newestFirst = id == "LM",
        onPlay = { list, index, _ -> app.play(list, index, title) },
        onShuffle = { app.shuffle(it, title) },
        onSongMore = { song ->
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
        selectionExtras = { picked ->
            val removable = picked.filter { it.setVideoId != null }
            if (page?.editable != true || removable.isEmpty()) emptyList()
            else listOf(
                ExtraAction(Icons.Trash, "Remove from playlist", destructive = true) {
                    app.scope.launch {
                        var failed = 0
                        removable.forEach { song ->
                            val setId = song.setVideoId ?: return@forEach
                            runCatching { app.ytm.removeFromPlaylist(id, song.videoId, setId) }
                                .onSuccess {
                                    songs.remove(song)
                                    PlaylistPageCache.removed(id, song.videoId, setId)
                                }
                                .onFailure { failed++ }
                        }
                        app.toast(if (failed == 0) "Removed ${removable.size} from $title" else "Couldn't remove $failed of them")
                    }
                },
            )
        },
        radio = PageRadio(enabled = !loading, busy = radioBusy) { app.player.playWatch(null, "RDAMPL$id", null, radioName) },
        more = if (continuation != null) MoreSongs.Loading else MoreSongs.Done,
    )
}

/**
 * A Spotify playlist, album or Liked Songs: the same page as a YouTube Music one. Its songs play
 * from YouTube.
 */
@Composable
fun SpotifyPlaylistScreen(uri: String, previewTitle: String, previewArt: String?, contentPadding: PaddingValues) {
    val app = LocalApp.current
    val spotify = app.wave.spotify
    val retry = remember { Retry() }
    val load = rememberLoad(uri, retry, saved = { spotify.api.savedPage(uri) }) { spotify.api.page(uri) }
    val page = (load as? Load.Ready)?.value
    val tracks = remember(page) { mutableStateListOf<SpotifyTrack>().apply { page?.tracks?.let(::addAll) } }
    var next by remember(page) { mutableStateOf(page?.nextOffset) }
    var failed by remember(page) { mutableStateOf(false) }
    val listState = rememberLazyListState()

    // The rest loads straight away rather than on scroll, so sorting and the length cover every song.
    LaunchedEffect(page, failed) {
        // Only the fresh page: the saved one is about to be replaced.
        if (failed || page == null || (load as? Load.Ready)?.refreshing == true) return@LaunchedEffect
        while (true) {
            val from = next ?: break
            try {
                val more = spotify.api.page(uri, from)
                tracks += more.tracks
                next = more.nextOffset
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true
                break
            }
        }
    }

    val library by spotify.state.collectAsState()
    val title = library.playlists.firstOrNull { it.uri == uri }?.name ?: page?.title ?: previewTitle
    val art = page?.art ?: previewArt
    val complete = page != null && next == null
    val stats = page?.let {
        val count = maxOf(it.total, tracks.size)
        val seconds = if (complete) tracks.sumOf { t -> t.durationMs } / 1000 else 0
        "$count ${if (count == 1) "song" else "songs"}" + if (seconds > 0) " • ${formatTotal(seconds.toInt())}" else ""
    }
    BindBar(title, listState, onMore = { app.showSpotifyMenu(uri, title, stats ?: "Spotify", art) })
    val matched by spotify.matched.collectAsState()
    val now = LocalNowPlaying.current

    SongListPage(
        listState = listState,
        contentPadding = contentPadding,
        title = title,
        art = art,
        subtitle = stats,
        byline = page?.byline,
        loading = page == null && load is Load.Loading,
        refreshing = page != null && ((load as? Load.Ready)?.refreshing == true || (next != null && !failed)),
        error = (load as? Load.Failed)?.message,
        onRetry = retry::retry,
        songs = if (page == null) null else tracks,
        song = { it.asRow() },
        key = { i, t -> t.uid ?: "$i-${t.id}" },
        sortKey = "spotify:$uri",
        newestFirst = uri == LIKED_URI,
        // In the playlist's own order the queue can carry on past the songs loaded so far.
        onPlay = { list, index, inOrder -> app.playSpotify(list, index, title, uri.takeIf { inOrder }, next.takeIf { inOrder }) },
        onShuffle = { app.playSpotify(it.shuffled(), 0, title) },
        onSongMore = { track ->
            val uid = track.uid
            val extras = if (page?.editable == true && uid != null) {
                listOf(
                    ExtraAction(Icons.Trash, "Remove from playlist", destructive = true) {
                        app.spotifyTask("Couldn't remove it") {
                            spotify.api.removeFromPlaylist(uri, listOf(uid))
                            tracks.remove(track)
                            // The songs after it have all moved up one.
                            next = next?.let { (it - 1).coerceAtLeast(0) }
                            app.toast("Removed from $title")
                        }
                    },
                )
            } else {
                emptyList()
            }
            app.showSpotifyTrackMenu(track, extras)
        },
        radio = null,
        more = when {
            failed -> MoreSongs.Failed { failed = false }
            next != null -> MoreSongs.Loading
            else -> MoreSongs.Done
        },
        // Swipes queue the song's YouTube match, not the Spotify row itself.
        onPlayNext = { app.spotifyPlayNext(it) },
        onAddToQueue = { app.spotifyAddToQueue(it) },
        isCurrent = { now.videoId != null && (matched[it.id] == now.videoId || now.videoId == it.uri) },
    )
}
