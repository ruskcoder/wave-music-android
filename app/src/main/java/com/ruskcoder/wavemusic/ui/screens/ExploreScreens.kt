package com.ruskcoder.wavemusic.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruskcoder.wavemusic.data.innertube.BrowseRef
import com.ruskcoder.wavemusic.data.innertube.MoodItem
import com.ruskcoder.wavemusic.data.innertube.Section
import com.ruskcoder.wavemusic.ui.components.EmptyState
import com.ruskcoder.wavemusic.ui.components.ErrorState
import com.ruskcoder.wavemusic.ui.components.FrostedPage
import com.ruskcoder.wavemusic.ui.components.Icons
import com.ruskcoder.wavemusic.ui.components.LoadingState
import com.ruskcoder.wavemusic.ui.components.SectionHeader
import com.ruskcoder.wavemusic.ui.components.WaveIcon
import com.ruskcoder.wavemusic.ui.components.controlTint
import com.ruskcoder.wavemusic.ui.menus.MenuLabel
import com.ruskcoder.wavemusic.ui.menus.MenuRow
import com.ruskcoder.wavemusic.ui.nav.LocalApp
import com.ruskcoder.wavemusic.ui.nav.Load
import com.ruskcoder.wavemusic.ui.nav.Retry
import com.ruskcoder.wavemusic.ui.nav.Route
import com.ruskcoder.wavemusic.ui.nav.rememberLoad
import com.ruskcoder.wavemusic.ui.nav.rememberPageLoad
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors
import kotlinx.coroutines.flow.distinctUntilChanged
import java.util.Locale

/** The two ways into YouTube Music's explore pages, at the top of Home. */
@Composable
fun ExploreButtons(modifier: Modifier = Modifier) {
    val app = LocalApp.current
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ExploreButton(Icons.Smile, "Moods & genres", Modifier.weight(1f)) { app.open(Route.MoodsAndGenres) }
        ExploreButton(Icons.TrendingUp, "Charts", Modifier.weight(1f)) { app.open(Route.Charts) }
    }
}

@Composable
private fun ExploreButton(icon: Int, label: String, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalWaveColors.current
    Row(
        modifier
            .height(48.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(controlTint())
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WaveIcon(icon, size = 20.dp, tint = colors.content)
        Spacer(Modifier.width(10.dp))
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ---- Moods & genres ----------------------------------------------------------------------------

@Composable
fun MoodsScreen(contentPadding: PaddingValues) {
    val app = LocalApp.current
    val retry = remember { Retry() }
    val load = rememberPageLoad("moods", retry) { moodsAndGenres() }
    BindBar("Moods & genres", null, onMore = null)
    FrostedPage {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding() + 16.dp),
        ) {
            when (load) {
                Load.Loading -> item { LoadingState() }
                is Load.Failed -> item { ErrorState(load.message, retry::retry) }
                is Load.Ready -> {
                    if (load.value.isEmpty()) item { EmptyState("Nothing here right now") }
                    load.value.forEachIndexed { g, group ->
                        item(key = "g$g") { SectionHeader(group.title) }
                        items(group.items.chunked(2), key = { row -> "g$g-${row.first().title}" }) { row ->
                            Row(
                                // Both tiles in a row take the taller one's height.
                                Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min).padding(horizontal = 16.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                row.forEach { mood -> MoodTile(mood, Modifier.weight(1f)) { app.open(Route.Browse(mood.ref, mood.title)) } }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A mood or genre: its YouTube colour as a soft wash over the tile, the name on top. */
@Composable
private fun MoodTile(mood: MoodItem, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalWaveColors.current
    val wash = mood.color?.let { Color(it).copy(alpha = if (colors.isDark) 0.42f else 0.3f) }
    Box(
        modifier
            .fillMaxHeight()
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(controlTint())
            .then(if (wash != null) Modifier.background(wash) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        // Long names wrap onto more lines rather than being cut off.
        Text(
            mood.title,
            fontSize = 15.sp,
            lineHeight = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.content,
            style = androidx.compose.ui.text.TextStyle(
                fontFamily = com.ruskcoder.wavemusic.ui.theme.Lexend,
                lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
                    androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
                    androidx.compose.ui.text.style.LineHeightStyle.Trim.Both,
                ),
            ),
        )
    }
}

// ---- A page of shelves (one mood or genre) --------------------------------------------------------

@Composable
fun BrowseSectionsScreen(ref: BrowseRef, title: String, contentPadding: PaddingValues) {
    val app = LocalApp.current
    val retry = remember { Retry() }
    val load = rememberPageLoad(ref, retry) { sections(ref) }
    val page = (load as? Load.Ready)?.value
    val sections = remember(page) { mutableStateListOf<Section>().apply { page?.sections?.let(::addAll) } }
    var continuation by remember(page) { mutableStateOf(page?.continuation) }
    var busy by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    BindBar(title, null, onMore = null)

    LaunchedEffect(listState, page) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .distinctUntilChanged()
            .collect { last ->
                val token = continuation ?: return@collect
                if (busy || last < listState.layoutInfo.totalItemsCount - 3) return@collect
                busy = true
                runCatching { app.ytm.homeMore(token) }.onSuccess { more ->
                    sections += more.sections
                    continuation = more.continuation.takeIf { more.sections.isNotEmpty() }
                }.onFailure { continuation = null }
                busy = false
            }
    }

    FrostedPage {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding() + 16.dp),
        ) {
            when (load) {
                Load.Loading -> item { LoadingState() }
                is Load.Failed -> item { ErrorState(load.message, retry::retry) }
                is Load.Ready -> {
                    if (sections.isEmpty()) item { EmptyState("Nothing here right now") }
                    sections.forEachIndexed { i, s ->
                        section(s, app, "b$i-${s.title}", onMore = s.more?.let { more -> { app.openMore(more, s, "") } })
                    }
                    if (continuation != null) item(key = "more") { LoadingState() }
                }
            }
        }
    }
}

// ---- Charts --------------------------------------------------------------------------------------

/** YouTube Music's charts: top songs, videos, artists and trending, for a chosen region. */
@Composable
fun ChartsScreen(contentPadding: PaddingValues) {
    val app = LocalApp.current
    val colors = LocalWaveColors.current
    val retry = remember { Retry() }
    // Null is the phone's own region, which is what YouTube Music shows first.
    var country by rememberSaveable { mutableStateOf<String?>(null) }
    val load = rememberPageLoad(country, retry) { charts(country) }
    val page = (load as? Load.Ready)?.value
    var countries by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(page) { page?.countries?.takeIf { it.isNotEmpty() }?.let { countries = it } }
    BindBar("Charts", null, onMore = null)

    FrostedPage {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding() + 16.dp),
        ) {
            item(key = "region") {
                val label = page?.selected ?: country?.let(::countryName) ?: Locale.getDefault().displayCountry.ifBlank { "Global" }
                Row(
                    Modifier
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .clip(CircleShape)
                        .background(controlTint())
                        .clickable(enabled = countries.isNotEmpty()) {
                            app.menus.show {
                                MenuLabel("Show charts for")
                                countries.sortedWith(compareBy({ it != "ZZ" }, { countryName(it) })).forEach { code ->
                                    MenuRow(if (code == "ZZ") Icons.Globe else Icons.TrendingUp, countryName(code)) {
                                        app.menus.dismiss()
                                        country = code
                                    }
                                }
                            }
                        }
                        .padding(start = 14.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WaveIcon(Icons.Globe, size = 18.dp, tint = colors.content)
                    Spacer(Modifier.width(8.dp))
                    Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = colors.content)
                    if (countries.isNotEmpty()) {
                        Spacer(Modifier.width(4.dp))
                        WaveIcon(Icons.ChevronDown, size = 18.dp, tint = colors.contentDim)
                    }
                }
            }
            when (load) {
                Load.Loading -> item { LoadingState() }
                is Load.Failed -> item { ErrorState(load.message, retry::retry) }
                is Load.Ready -> {
                    if (load.value.sections.isEmpty()) item { EmptyState("No charts for this region") }
                    load.value.sections.forEachIndexed { i, s ->
                        section(s, app, "c$i-${s.title}", onMore = s.more?.let { more -> { app.openMore(more, s, "") } }, maxRows = 10)
                    }
                }
            }
        }
    }
}

/** A region's name in the phone's language; "ZZ" is YouTube's code for the whole world. */
private fun countryName(code: String): String =
    if (code.equals("ZZ", ignoreCase = true)) "Global" else Locale("", code).displayCountry.ifBlank { code }
