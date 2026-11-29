package com.ruskcoder.wavemusic.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ruskcoder.wavemusic.data.innertube.Section
import com.ruskcoder.wavemusic.data.innertube.SectionLayout
import com.ruskcoder.wavemusic.data.innertube.SongItem
import com.ruskcoder.wavemusic.data.innertube.YtItem
import com.ruskcoder.wavemusic.ui.components.ItemCard
import com.ruskcoder.wavemusic.ui.components.ItemRow
import com.ruskcoder.wavemusic.ui.components.SectionHeader
import com.ruskcoder.wavemusic.ui.components.SongRow
import com.ruskcoder.wavemusic.ui.menus.openItem
import com.ruskcoder.wavemusic.ui.menus.showItemMenu
import com.ruskcoder.wavemusic.ui.menus.showSongMenu
import com.ruskcoder.wavemusic.ui.nav.AppController

/**
 * One YouTube Music shelf in a LazyColumn: a list of rows, a carousel of cards, or a horizontal
 * grid of song rows (quick picks). [onMore] opens the shelf's "See all" page.
 */
fun LazyListScope.section(
    section: Section,
    app: AppController,
    keyPrefix: String,
    onMore: (() -> Unit)?,
    maxRows: Int = 5,
) {
    item(key = "$keyPrefix-header") {
        SectionHeader(section.title, strapline = section.strapline, onMore = onMore)
    }
    when (section.layout) {
        SectionLayout.List -> {
            val songs = section.items.filterIsInstance<SongItem>().map { it.song }
            items(section.items.distinctBy { it.key }.take(maxRows), key = { "$keyPrefix-${it.key}" }) { item ->
                ListItem(item, app, songs, section.title)
            }
        }
        SectionLayout.Carousel -> item(key = "$keyPrefix-row") {
            LazyRow(
                contentPadding = PaddingValues(horizontal = CarouselPadding),
                horizontalArrangement = Arrangement.spacedBy(CarouselGap),
            ) {
                items(section.items.distinctBy { it.key }, key = { it.key }) { item ->
                    ItemCard(item, onClick = { app.openItem(item) }, onLongClick = { app.showItemMenu(item) })
                }
            }
        }
        SectionLayout.Grid -> item(key = "$keyPrefix-grid") {
            val songs = section.items.filterIsInstance<SongItem>().map { it.song }
            LazyHorizontalGrid(
                rows = GridCells.Fixed(4),
                modifier = Modifier.fillMaxWidth().height(264.dp),
            ) {
                items(section.items.distinctBy { it.key }, key = { it.key }) { item ->
                    val song = (item as SongItem).song
                    SongRow(
                        song,
                        onClick = { app.play(songs, songs.indexOf(song).coerceAtLeast(0), section.title) },
                        onMore = { app.showSongMenu(song) },
                        modifier = Modifier.width(330.dp),
                        swipeActions = false,
                    )
                }
            }
        }
    }
}

/** A row for any item; songs play within [songs] so the rest of the list follows. */
@Composable
fun ListItem(item: YtItem, app: AppController, songs: List<com.ruskcoder.wavemusic.data.Song>, queueName: String) {
    if (item is SongItem) {
        SongRow(
            item.song,
            onClick = {
                val index = songs.indexOfFirst { it.videoId == item.song.videoId }
                if (index >= 0 && songs.size > 1) app.play(songs, index, queueName) else app.player.startRadio(item.song)
            },
            onMore = { app.showSongMenu(item.song) },
        )
    } else {
        ItemRow(item, onClick = { app.openItem(item) }, onMore = { app.showItemMenu(item) })
    }
}
