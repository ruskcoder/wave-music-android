package com.ruskcoder.wavemusic.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruskcoder.wavemusic.data.innertube.ArtistItem
import com.ruskcoder.wavemusic.data.innertube.BrowseRef
import com.ruskcoder.wavemusic.data.innertube.Section
import com.ruskcoder.wavemusic.data.innertube.Thumbs
import com.ruskcoder.wavemusic.ui.components.ErrorState
import com.ruskcoder.wavemusic.ui.components.FrostedPage
import com.ruskcoder.wavemusic.ui.components.Icons
import com.ruskcoder.wavemusic.ui.components.LoadingState
import com.ruskcoder.wavemusic.ui.components.SkeletonList
import com.ruskcoder.wavemusic.ui.components.PillButton
import com.ruskcoder.wavemusic.ui.components.SectionHeader
import com.ruskcoder.wavemusic.ui.menus.showArtistMenu
import com.ruskcoder.wavemusic.ui.nav.AppController
import com.ruskcoder.wavemusic.ui.nav.LocalApp
import com.ruskcoder.wavemusic.ui.nav.Load
import com.ruskcoder.wavemusic.ui.nav.Retry
import com.ruskcoder.wavemusic.ui.nav.Route
import com.ruskcoder.wavemusic.ui.nav.rememberLoad
import com.ruskcoder.wavemusic.ui.nav.rememberPageLoad
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors

@Composable
fun ArtistScreen(id: String, preview: ArtistItem?, contentPadding: PaddingValues) {
    val app = LocalApp.current
    val colors = LocalWaveColors.current
    val retry = remember { Retry() }
    val load = rememberPageLoad(id, retry) { artist(id) }
    val page = (load as? Load.Ready)?.value
    val listState = rememberLazyListState()
    val libraryState by app.library.state.collectAsState()

    val name = page?.name ?: preview?.title.orEmpty()
    val banner = (page?.banner ?: preview?.thumbnail)?.let { Thumbs.resize(it, 1200, 1000) }
    val item = ArtistItem(id, name, page?.audience ?: preview?.subtitle.orEmpty(), page?.banner?.let { Thumbs.square(it, 544) } ?: preview?.thumbnail)
    BindBar(name, listState, onMore = { app.showArtistMenu(item, page?.channelId) })

    FrostedPage(art = banner) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding()),
        ) {
            item(key = "header") {
                ImmersiveHeader(
                    art = banner,
                    title = name,
                    subtitle = (page?.audience ?: preview?.subtitle)?.let { AnnotatedString(it) },
                    metadata = page?.subscribers?.let { "$it subscribers" },
                    aspect = 0.86f,
                    loading = load is Load.Loading,
                )
            }
            item(key = "actions") {
                val following = libraryState.artists.any { it.id == id }
                HeaderActions(
                    onPlay = page?.shuffle?.let { w -> { app.player.playWatch(w.videoId, w.playlistId, w.params, name) } },
                    playLabel = "Shuffle",
                    playIcon = Icons.Shuffle,
                    onShuffle = null,
                    hasShuffle = false,
                ) {
                    val radio = page?.radio
                    if (page == null || radio != null) {
                        PillButton(
                            "Mix",
                            Icons.Radio,
                            onClick = { radio?.let { w -> app.player.playWatch(w.videoId, w.playlistId, w.params, "$name mix") } },
                            enabled = radio != null,
                        )
                    }
                    RoundAction(
                        if (following) Icons.UserCheck else Icons.UserPlus,
                        onClick = {
                            app.library.setFollowing(item, page?.channelId, !following)
                            app.toast(if (following) "Unfollowed $name" else "Following $name")
                        },
                        tint = if (following) colors.accent else colors.content,
                    )
                }
            }
            when (load) {
                Load.Loading -> item(key = "loading") { SkeletonList(rows = 5, header = true) }
                is Load.Failed -> item(key = "error") { ErrorState(load.message, retry::retry) }
                is Load.Ready -> {
                    load.value.sections.forEachIndexed { i, s ->
                        section(s, app, "s$i", onMore = s.more?.let { ref -> { app.openMore(ref, s, name, banner) } })
                    }
                    load.value.description?.let { about ->
                        item(key = "about") { About(about) }
                    }
                }
            }
            item(key = "end") { Spacer(Modifier.height(24.dp)) }
        }
    }
}

/** "See all": playlists (top songs, videos) open as a playlist page, discographies as a grid. */
fun AppController.openMore(ref: BrowseRef, section: Section, artistName: String, banner: String? = null) {
    if (ref.browseId.startsWith("VL")) {
        // "Top songs" over the artist's name on its own line, on the artist's banner.
        open(
            Route.OnlinePlaylist(
                ref.browseId.removePrefix("VL"),
                ref.params,
                preview = null,
                title = section.title,
                subtitle = artistName.ifBlank { null },
                heroArt = banner,
            ),
        )
    } else {
        open(Route.Grid(ref, if (artistName.isBlank()) section.title else "${section.title} · $artistName"))
    }
}

@Composable
private fun About(text: String) {
    val colors = LocalWaveColors.current
    var expanded by remember { mutableStateOf(false) }
    SectionHeader("About")
    Text(
        text,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = colors.contentDim,
        maxLines = if (expanded) Int.MAX_VALUE else 4,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
            .clickable { expanded = !expanded }
            .padding(horizontal = 20.dp, vertical = 4.dp),
    )
}
