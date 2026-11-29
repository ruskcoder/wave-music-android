package com.ruskcoder.wavemusic.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ruskcoder.wavemusic.data.innertube.BrowseRef
import com.ruskcoder.wavemusic.data.innertube.YtItem
import com.ruskcoder.wavemusic.ui.components.EmptyState
import com.ruskcoder.wavemusic.ui.components.ErrorState
import com.ruskcoder.wavemusic.ui.components.FrostedPage
import com.ruskcoder.wavemusic.ui.components.ItemCard
import com.ruskcoder.wavemusic.ui.components.LoadingState
import com.ruskcoder.wavemusic.ui.menus.openItem
import com.ruskcoder.wavemusic.ui.menus.showItemMenu
import com.ruskcoder.wavemusic.ui.nav.LocalApp
import com.ruskcoder.wavemusic.ui.nav.Load
import com.ruskcoder.wavemusic.ui.nav.Retry
import com.ruskcoder.wavemusic.ui.nav.rememberLoad
import com.ruskcoder.wavemusic.ui.nav.rememberPageLoad
import kotlinx.coroutines.flow.distinctUntilChanged

/** "See all" for an artist's albums, singles and the like: a grid of cards that pages as you scroll. */
@Composable
fun GridScreen(ref: BrowseRef, title: String, contentPadding: PaddingValues) {
    val app = LocalApp.current
    val retry = remember { Retry() }
    val load = rememberPageLoad(ref, retry) { grid(ref) }
    val page = (load as? Load.Ready)?.value
    val state = rememberLazyGridState()
    val items = remember(page) { mutableStateListOf<YtItem>().apply { page?.items?.let(::addAll) } }
    var continuation by remember(page) { mutableStateOf(page?.continuation) }
    var busy by remember { mutableStateOf(false) }

    BindBar(title, null, onMore = null)

    LaunchedEffect(state, page) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .distinctUntilChanged()
            .collect { last ->
                val token = continuation ?: return@collect
                if (busy || last < state.layoutInfo.totalItemsCount - 6) return@collect
                busy = true
                runCatching { app.ytm.gridMore(token) }.onSuccess { more ->
                    val have = items.map { it.key }.toHashSet()
                    items += more.items.filter { have.add(it.key) }
                    continuation = more.continuation.takeIf { more.items.isNotEmpty() }
                }.onFailure { continuation = null }
                busy = false
            }
    }

    FrostedPage {
        LazyVerticalGrid(
            state = state,
            columns = GridCells.Adaptive(150.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 10.dp,
                end = 10.dp,
                top = contentPadding.calculateTopPadding() + 8.dp,
                bottom = contentPadding.calculateBottomPadding() + 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            when (load) {
                Load.Loading -> item(span = { GridItemSpan(maxLineSpan) }) { LoadingState() }
                is Load.Failed -> item(span = { GridItemSpan(maxLineSpan) }) { ErrorState(load.message, retry::retry) }
                is Load.Ready -> {
                    if (items.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { EmptyState("Nothing here yet") }
                    items(items, key = { it.key }) { item ->
                        ItemCard(item, onClick = { app.openItem(item) }, onLongClick = { app.showItemMenu(item) }, modifier = Modifier.padding(2.dp), width = 1000.dp)
                    }
                }
            }
        }
    }
}
