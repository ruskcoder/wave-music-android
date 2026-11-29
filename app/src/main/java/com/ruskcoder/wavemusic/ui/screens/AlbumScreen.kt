package com.ruskcoder.wavemusic.ui.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruskcoder.wavemusic.data.innertube.AlbumItem
import com.ruskcoder.wavemusic.data.innertube.AlbumPage
import com.ruskcoder.wavemusic.ui.components.ErrorState
import com.ruskcoder.wavemusic.ui.components.FrostedPage
import com.ruskcoder.wavemusic.ui.components.Icons
import com.ruskcoder.wavemusic.ui.components.LoadingState
import com.ruskcoder.wavemusic.ui.components.SkeletonList
import com.ruskcoder.wavemusic.ui.components.SongRow
import com.ruskcoder.wavemusic.ui.menus.showAlbumMenu
import com.ruskcoder.wavemusic.ui.menus.showSongMenu
import com.ruskcoder.wavemusic.ui.nav.LocalApp
import com.ruskcoder.wavemusic.ui.nav.Load
import com.ruskcoder.wavemusic.ui.nav.Retry
import com.ruskcoder.wavemusic.ui.nav.rememberLoad
import com.ruskcoder.wavemusic.ui.nav.rememberPageLoad
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors

@Composable
fun AlbumScreen(id: String, preview: AlbumItem?, contentPadding: PaddingValues) {
    val app = LocalApp.current
    val colors = LocalWaveColors.current
    val retry = remember { Retry() }
    val load = rememberPageLoad(id, retry) { album(id) }
    val page = (load as? Load.Ready)?.value
    val listState = rememberLazyListState()
    val libraryState by app.library.state.collectAsState()

    val title = page?.title ?: preview?.title.orEmpty()
    val item = page?.toItem() ?: preview
    BindBar(title, listState, onMore = item?.let { { app.showAlbumMenu(it) } })

    FrostedPage(art = page?.thumbnail ?: preview?.thumbnail) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding()),
        ) {
            item(key = "header") {
                val artists = page?.artists ?: preview?.artists.orEmpty()
                ImmersiveHeader(
                    art = page?.thumbnail ?: preview?.thumbnail,
                    title = title,
                    subtitle = AnnotatedString(artists.joinToString(", ") { it.name }),
                    metadata = listOfNotNull(page?.type ?: preview?.type, page?.year ?: preview?.year, page?.stats).joinToString(" • "),
                    loading = load is Load.Loading,
                    refreshing = (load as? Load.Ready)?.refreshing == true,
                    onSubtitleClick = artists.firstOrNull { it.id != null }?.let { a -> { app.openArtist(a.id!!) } },
                )
            }
            item(key = "actions") {
                val saved = libraryState.albums.any { it.id == id }
                HeaderActions(
                    onPlay = page?.songs?.takeIf { it.isNotEmpty() }?.let { songs -> { app.play(songs, 0, page.title) } },
                    onShuffle = page?.songs?.takeIf { it.isNotEmpty() }?.let { songs -> { app.shuffle(songs, page.title) } },
                ) {
                    if (item != null) {
                        // Same height and icon size as the Play and Shuffle pills beside it.
                        RoundAction(
                            if (saved) Icons.BookmarkCheck else Icons.Bookmark,
                            onClick = {
                                app.library.setAlbumSaved(item, !saved)
                                app.toast(if (saved) "Removed from library" else "Saved to library")
                            },
                            size = 48.dp,
                            iconSize = 18.dp,
                        )
                    }
                }
            }
            when (load) {
                Load.Loading -> item(key = "loading") { SkeletonList(rows = 8, index = true) }
                is Load.Failed -> item(key = "error") { ErrorState(load.message, retry::retry) }
                is Load.Ready -> {
                    val songs = load.value.songs
                    itemsIndexed(songs, key = { i, s -> "t$i-${s.videoId}" }) { i, song ->
                        SongRow(
                            song,
                            index = i + 1,
                            subtitle = listOfNotNull(song.artist.ifBlank { null }, com.ruskcoder.wavemusic.data.formatDuration(song.durationSec).takeIf { song.durationSec > 0 }).joinToString(" • "),
                            onClick = { app.play(songs, i, load.value.title) },
                            onMore = { app.showSongMenu(song) },
                        )
                    }
                    load.value.description?.let { d ->
                        item(key = "desc") {
                            Text(d, fontSize = 13.sp, color = colors.contentDim, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
                        }
                    }
                    load.value.sections.forEachIndexed { i, s -> section(s, app, "s$i", onMore = null) }
                }
            }
            item(key = "end") { Spacer(Modifier.height(24.dp)) }
        }
    }
}

fun AlbumPage.toItem() = AlbumItem(
    id = id,
    title = title,
    artists = artists,
    year = year,
    type = type,
    thumbnail = thumbnail,
    playlistId = playlistId,
)
