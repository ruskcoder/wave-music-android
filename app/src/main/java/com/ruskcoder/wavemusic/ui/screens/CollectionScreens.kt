package com.ruskcoder.wavemusic.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import com.ruskcoder.wavemusic.ui.components.dragSelect
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruskcoder.wavemusic.data.DownloadState
import com.ruskcoder.wavemusic.data.Song
import com.ruskcoder.wavemusic.data.SongSort
import com.ruskcoder.wavemusic.data.SortOrder
import com.ruskcoder.wavemusic.data.formatTotal
import com.ruskcoder.wavemusic.data.innertube.Thumbs
import com.ruskcoder.wavemusic.data.sortSongs
import com.ruskcoder.wavemusic.ui.components.EmptyState
import com.ruskcoder.wavemusic.ui.components.ErrorState
import com.ruskcoder.wavemusic.ui.components.FrostedPage
import com.ruskcoder.wavemusic.ui.components.Icons
import com.ruskcoder.wavemusic.ui.components.LoadingState
import com.ruskcoder.wavemusic.ui.components.SongRow
import com.ruskcoder.wavemusic.ui.menus.showSongsMenu
import com.ruskcoder.wavemusic.ui.components.artUrl
import com.ruskcoder.wavemusic.ui.components.controlTint
import com.ruskcoder.wavemusic.ui.menus.ExtraAction
import com.ruskcoder.wavemusic.ui.menus.MenuLabel
import com.ruskcoder.wavemusic.ui.menus.MenuRow
import com.ruskcoder.wavemusic.ui.menus.confirm
import com.ruskcoder.wavemusic.ui.menus.showSongMenu
import com.ruskcoder.wavemusic.ui.nav.AppController
import com.ruskcoder.wavemusic.ui.nav.LocalApp
import com.ruskcoder.wavemusic.ui.nav.Load
import com.ruskcoder.wavemusic.ui.nav.Retry
import com.ruskcoder.wavemusic.ui.nav.rememberLoad
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// ---- Liked songs -----------------------------------------------------------------------------------

/** Songs liked in Wave, kept in step with the account's "Liked songs" when signed in. */
@Composable
fun LikedSongsScreen(contentPadding: PaddingValues) {
    val app = LocalApp.current
    val likes by app.wave.likes.state.collectAsState()
    val signedIn = app.ytm.signedIn
    val listState = rememberLazyListState()
    BindBar("Liked songs", listState, onMore = null)
    val query = rememberPageSearch()
    val search = rememberPageSearchScroll(listState)
    var sort by rememberSort("liked", SortOrder(SongSort.DateAdded, descending = true))
    val songs = remember(likes.songs, sort) { sortSongs(likes.songs, sort, newestFirst = true) { it.song }.map { it.song } }
    val art = songs.firstOrNull()?.let { s -> s.thumbnailUrl?.let { Thumbs.square(it, 1080) } ?: s.artUrl() }
    val total = songs.sumOf { it.durationSec }
    BarSort(sort, show = songs.size > 1) { sort = it }
    // Hold a song to pick several.
    val selection = com.ruskcoder.wavemusic.ui.components.rememberSelection()
    val shown = songs.withIndex().filter { it.value.matchesQuery(query) }
    val shownKeys = remember(shown) { shown.map { "lk-${it.value.videoId}" } }
    BindSelectionBar(selection, shownKeys) {
        app.showSongsMenu(shown.filter { "lk-${it.value.videoId}" in selection }.map { it.value }, onDone = selection::exit)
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
                    title = "Liked songs",
                    subtitle = AnnotatedString("${songs.size} ${if (songs.size == 1) "song" else "songs"}" + if (total > 0) " • ${formatTotal(total)}" else ""),
                    metadata = null,
                    showMetadata = false,
                    subtitleDim = true,
                    onTitleTop = { search.titleTop = it },
                )
            }
            item(key = "actions") {
                HeaderActions(
                    onPlay = songs.takeIf { it.isNotEmpty() }?.let { { app.play(songs, 0, "Liked songs") } },
                    onShuffle = songs.takeIf { it.isNotEmpty() }?.let { { app.shuffle(songs, "Liked songs") } },
                ) {
                    if (signedIn) {
                        RoundAction(Icons.Refresh, onClick = { app.scope.launch { app.wave.likes.refresh() } }, busy = likes.syncing)
                    }
                }
            }
            likes.syncError?.let { message -> item(key = "error") { Text(message, fontSize = 13.sp, color = LocalWaveColors.current.contentDim, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) } }
            if (songs.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        if (likes.syncing) "Loading your likes…" else "No liked songs yet",
                        "Tap Like in any song's menu to keep it here.",
                    )
                }
            }
            if (songs.isNotEmpty() && shown.isEmpty()) item(key = "nomatch") { EmptyState(modifier = Modifier.animateItem(), title = "No songs match \"$query\"") }
            items(shown, key = { "lk-${it.value.videoId}" }) { (i, song) ->
                val key = "lk-${song.videoId}"
                SongRow(
                    song,
                    modifier = Modifier.animateItem(),
                    onClick = { if (selection.active) selection.toggle(key) else app.play(songs, i, "Liked songs") },
                    onMore = { app.showSongMenu(song) },
                    selected = if (selection.active) key in selection else null,
                    onLongClick = { selection.hold(key) },
                )
            }
            item(key = "end") { Spacer(Modifier.height(24.dp)) }
            searchFill(search)
        }
    }
}

// ---- History -----------------------------------------------------------------------------------------

private enum class HistorySource(val label: String) { Phone("On this phone"), Account("YouTube Music") }

/** Wrapped, the year in numbers, and recently played songs: those played in Wave, and (signed in) the YouTube Music account's. */
@Composable
fun StatsScreen(contentPadding: PaddingValues) {
    val app = LocalApp.current
    val colors = LocalWaveColors.current
    val entries by app.wave.history.entries.collectAsState()
    val signedIn = app.ytm.signedIn
    var source by rememberSaveable { mutableStateOf(HistorySource.Phone) }
    BindBar("Stats", null, onMore = {
        app.menus.show {
            MenuLabel("History")
            MenuRow(Icons.Trash, "Clear history on this phone", destructive = true) {
                app.menus.dismiss()
                app.confirm("Clear history?", "Songs played in Wave will be removed from this list. Your YouTube Music history isn't changed.", "Clear") {
                    app.wave.history.clear()
                    app.toast("History cleared")
                }
            }
        }
    })
    val listening by rememberListening()
    val retry = remember { Retry() }
    val account = if (signedIn && source == HistorySource.Account) rememberLoad(source, retry) { app.ytm.history() } else null

    FrostedPage {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = contentPadding.calculateTopPadding() + 4.dp, bottom = contentPadding.calculateBottomPadding() + 16.dp),
        ) {
            // Held back until the top is known, so the list doesn't jump down under a finger.
            val top = listening ?: return@LazyColumn
            listening(top, app)
            item(key = "history") { StatsTitle("History") }
            if (signedIn) {
                item(key = "chips") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HistorySource.entries.forEach { s -> FilterChip(s.label, s == source) { source = s } }
                    }
                }
            }
            when (source) {
                HistorySource.Phone -> {
                    if (entries.isEmpty()) item(key = "empty") { EmptyState("Nothing played yet", "Songs you play in Wave show up here.") }
                    val songs = entries.map { it.song }
                    entries.withIndex().groupBy { dayLabel(it.value.playedAtMs) }.forEach { (day, group) ->
                        item(key = "day-$day") {
                            Text(day, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.contentDim, modifier = Modifier.padding(start = 22.dp, top = 16.dp, bottom = 4.dp))
                        }
                        items(group, key = { "h-${it.value.song.videoId}" }) { (i, entry) ->
                            SongRow(
                                entry.song,
                                modifier = Modifier.animateItem(),
                                onClick = { app.play(songs, i, "History") },
                                onMore = {
                                    app.showSongMenu(
                                        entry.song,
                                        listOf(ExtraAction(Icons.Trash, "Remove from history", destructive = true) { app.wave.history.remove(entry.song.videoId) }),
                                    )
                                },
                            )
                        }
                    }
                }
                HistorySource.Account -> when (account) {
                    null, Load.Loading -> item(key = "loading") { LoadingState() }
                    is Load.Failed -> item(key = "error") { ErrorState(account.message, retry::retry) }
                    is Load.Ready -> {
                        if (account.value.isEmpty()) item(key = "empty") { EmptyState("No history on YouTube Music") }
                        account.value.forEachIndexed { i, s -> section(s, app, "ah$i-${s.title}", onMore = null, maxRows = Int.MAX_VALUE) }
                    }
                }
            }
        }
    }
}

/** "Today", "Yesterday", the weekday within the last week, else the date. */
private fun dayLabel(ms: Long): String {
    val day = Calendar.getInstance().apply { timeInMillis = ms }
    val today = Calendar.getInstance()
    fun Calendar.dayNumber() = get(Calendar.YEAR) * 400 + get(Calendar.DAY_OF_YEAR)
    val diff = today.dayNumber() - day.dayNumber()
    return when {
        diff <= 0 -> "Today"
        diff == 1 -> "Yesterday"
        diff < 7 -> SimpleDateFormat("EEEE", Locale.getDefault()).format(Date(ms))
        day.get(Calendar.YEAR) == today.get(Calendar.YEAR) -> SimpleDateFormat("d MMMM", Locale.getDefault()).format(Date(ms))
        else -> SimpleDateFormat("d MMMM yyyy", Locale.getDefault()).format(Date(ms))
    }
}

@Composable
internal fun FilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalWaveColors.current
    Text(
        label,
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        color = if (selected) colors.onAccent else colors.content,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) colors.accent else controlTint())
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
    )
}

// ---- Downloads (a Library tab) ------------------------------------------------------------------

/** What the Downloads tab lists: finished songs (sorted) and the ones still on their way. */
class DownloadsView(
    val done: List<Song>,
    val active: List<Pair<Song, DownloadState>>,
    val usedBytes: Long,
    val freeBytes: Long,
    val sort: SortOrder,
    val onSort: (SortOrder) -> Unit,
)

@Composable
fun rememberDownloadsView(): DownloadsView {
    val app = LocalApp.current
    val wave = app.wave
    val states by wave.downloads.states.collectAsState()
    val meta by wave.downloads.songs.collectAsState()
    val likes by wave.likes.state.collectAsState()
    val library by app.library.state.collectAsState()
    var sort by rememberSort("downloads", SortOrder(SongSort.DateAdded, descending = true))
    androidx.compose.runtime.LaunchedEffect(Unit) { wave.downloads.backfillMissing() }
    // Songs downloaded before details were saved with them: found in the library if possible.
    val lookup = remember(likes, library) {
        (likes.songs.map { it.song } + library.playlists.flatMap { it.songs } + wave.history.entries.value.map { it.song })
            .associateBy { it.videoId }
    }
    fun songFor(id: String) = meta[id]?.song?.let { s -> if (lookup[id]?.explicit == true) s.copy(explicit = true) else s } ?: lookup[id] ?: Song(id, "Unknown song", "", 0)
    val doneIds = states.filterValues { it is DownloadState.Done }.keys
    // Newest first by the time each was asked for; older ones without a time go last.
    val byDate = doneIds.sortedByDescending { meta[it]?.addedAtMs ?: 0L }.map(::songFor)
    val done = sortSongs(byDate, sort, newestFirst = true) { it }
    val active = states.filterValues { it !is DownloadState.Done }.map { (id, st) -> songFor(id) to st }
    val free = remember(states.size) { runCatching { wave.filesDir.usableSpace }.getOrDefault(0L) }
    return DownloadsView(done, active, wave.downloads.usedBytes(), free, sort) { sort = it }
}

fun LazyListScope.downloadsTab(view: DownloadsView, app: AppController) {
    item(key = "dl-summary") {
        val colors = LocalWaveColors.current
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${view.done.size} ${if (view.done.size == 1) "song" else "songs"} · ${formatBytes(view.usedBytes)} used",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.content,
                )
                if (view.freeBytes > 0) Text("${formatBytes(view.freeBytes)} free on this phone", fontSize = 13.sp, color = colors.contentDim)
            }
            if (view.done.size > 1) SortButton(view.sort, onChange = view.onSort)
        }
    }
    if (view.done.isNotEmpty()) {
        item(key = "dl-actions") {
            HeaderActions(
                onPlay = { app.play(view.done, 0, "Downloads") },
                onShuffle = { app.shuffle(view.done, "Downloads") },
                modifier = Modifier,
            ) {
                RoundAction(Icons.Trash, onClick = {
                    app.confirm("Remove all downloads?", "All ${view.done.size} songs will be deleted from this phone and stream again instead.", "Remove all") {
                        view.done.forEach { app.wave.downloads.remove(it.videoId) }
                        app.toast("Downloads removed")
                    }
                })
            }
        }
    }
    if (view.active.isNotEmpty()) {
        item(key = "dl-active-h") { DownloadsLabel("Downloading") }
        items(view.active, key = { "dla-${it.first.videoId}" }) { (song, st) ->
            SongRow(
                song,
                subtitle = when (st) {
                    is DownloadState.Running -> if (st.total > 0) "Downloading · ${(st.done * 100 / st.total)}%" else "Downloading · ${formatBytes(st.done)}"
                    else -> "Waiting to download"
                },
                swipeActions = false,
                onClick = {},
                onMore = {
                    app.showSongMenu(song, listOf(ExtraAction(Icons.CircleX, "Cancel download", destructive = true) { app.wave.downloads.remove(song.videoId) }))
                },
            )
        }
    }
    if (view.done.isEmpty() && view.active.isEmpty()) {
        item(key = "dl-empty") { EmptyState("No downloads yet", "Tap Download in a song, album or playlist menu to keep it on your phone for offline listening.") }
    }
    if (view.done.isNotEmpty() && view.active.isNotEmpty()) item(key = "dl-done-h") { DownloadsLabel("On this phone") }
    items(view.done, key = { "dl-${it.videoId}" }) { song ->
        SongRow(
            song,
            modifier = Modifier.animateItem(),
            onClick = { app.play(view.done, view.done.indexOf(song).coerceAtLeast(0), "Downloads") },
            onMore = { app.showSongMenu(song) },
        )
    }
}

@Composable
private fun DownloadsLabel(text: String) {
    Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = LocalWaveColors.current.contentDim, modifier = Modifier.padding(start = 22.dp, top = 16.dp, bottom = 4.dp))
}

internal fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024 * 1024))
    bytes >= 1L shl 20 -> String.format(Locale.US, "%.0f MB", bytes / (1024.0 * 1024))
    bytes >= 1L shl 10 -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    else -> "$bytes B"
}
