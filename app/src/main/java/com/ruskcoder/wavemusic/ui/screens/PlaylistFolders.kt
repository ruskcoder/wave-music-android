package com.ruskcoder.wavemusic.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import com.ruskcoder.wavemusic.ui.spotify.spotifyTask
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.ReorderableLazyListState
import com.ruskcoder.wavemusic.data.PlaylistFolder
import com.ruskcoder.wavemusic.ui.components.IconCircle
import com.ruskcoder.wavemusic.ui.components.Icons
import com.ruskcoder.wavemusic.ui.components.RowInset
import com.ruskcoder.wavemusic.ui.components.RowOuterInset
import com.ruskcoder.wavemusic.ui.components.RowRadius
import com.ruskcoder.wavemusic.ui.components.WaveIcon
import com.ruskcoder.wavemusic.ui.components.controlTint
import com.ruskcoder.wavemusic.ui.menus.MenuHeader
import com.ruskcoder.wavemusic.ui.menus.MenuLabel
import com.ruskcoder.wavemusic.ui.menus.MenuRow
import com.ruskcoder.wavemusic.ui.menus.PickRow
import com.ruskcoder.wavemusic.ui.menus.askText
import com.ruskcoder.wavemusic.ui.menus.confirm
import com.ruskcoder.wavemusic.ui.nav.AppController
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors

/**
 * A playlist in a Library section: what it shows, what tapping it and its ⋮ do. [artwork] draws
 * its picture when that isn't just [art] (a phone playlist's collage).
 */
class FolderEntry(
    val id: String,
    val title: String,
    val subtitle: String,
    val art: String?,
    val open: () -> Unit,
    val more: () -> Unit,
    val artwork: (@Composable (Modifier) -> Unit)? = null,
)

@Composable
private fun EntryArt(e: FolderEntry, modifier: Modifier) {
    val draw = e.artwork
    if (draw != null) draw(modifier) else com.ruskcoder.wavemusic.ui.components.Artwork(e.art, modifier, RoundedCornerShape(0.dp))
}

/** A section's heading, with buttons at the right end to make a folder or a playlist in it. */
@Composable
fun FolderSectionLabel(text: String, loading: Boolean, onNewFolder: () -> Unit, onNewPlaylist: (() -> Unit)? = null) {
    val color = LocalWaveColors.current.contentDim
    Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = color)
        AnimatedVisibility(visible = loading, enter = fadeIn(), exit = fadeOut(androidx.compose.animation.core.tween(400))) {
            androidx.compose.material3.CircularProgressIndicator(Modifier.padding(start = 8.dp).size(12.dp), color = color, strokeWidth = 1.5.dp)
        }
        Spacer(Modifier.weight(1f))
        IconCircle(Icons.FolderPlus, onClick = onNewFolder, tint = color, size = 40.dp, iconSize = 18.dp)
        if (onNewPlaylist != null) IconCircle(Icons.ListPlus, onClick = onNewPlaylist, tint = color, size = 40.dp, iconSize = 18.dp)
    }
}

/** One row of a section: a folder, or a playlist ([folderId] set when it's inside an open one). */
sealed class ShelfRow(val key: String) {
    class Folder(prefix: String, val folder: PlaylistFolder) : ShelfRow("$prefix-f-${folder.id}")
    class Playlist(val prefix: String, val entry: FolderEntry, val folderId: String?) : ShelfRow("$prefix-p-${entry.id}") {
        fun into(folder: String?) = Playlist(prefix, entry, folder)
    }
}

/**
 * One provider's playlists and folders, in the user's order. Held while the Library is open: while
 * a row is held and dragged, [working] is the list being rearranged; on letting go it's saved.
 */
class PlaylistShelf(val provider: String, private val prefix: String) {
    private var working by mutableStateOf<androidx.compose.runtime.snapshots.SnapshotStateList<ShelfRow>?>(null)
    private var laidOut: List<ShelfRow> = emptyList()
    private var folders: List<PlaylistFolder> = emptyList()
    private var reopen: String? = null
    private var entryIds: Set<String> = emptySet()

    fun owns(key: Any?) = key is String && key.startsWith("$prefix-")

    /**
     * Lays the section out: folders and the playlists in none, in the saved order (new ones first),
     * each open folder followed by its playlists.
     */
    fun rows(allFolders: List<PlaylistFolder>, entries: List<FolderEntry>, order: List<String>?, open: List<String>): List<ShelfRow> {
        working?.let { return it }
        val byId = entries.associateBy { it.id }
        entryIds = byId.keys
        folders = allFolders.filter { it.provider == provider }
        val foldered = folders.flatMap { it.items }.toSet()
        val place = order.orEmpty().withIndex().associate { (i, id) -> id to i }
        val top: List<Any> = (folders + entries.filter { it.id !in foldered }).sortedBy { place[if (it is PlaylistFolder) it.id else (it as FolderEntry).id] ?: -1 }
        laidOut = buildList {
            top.forEach { t ->
                if (t is PlaylistFolder) {
                    add(ShelfRow.Folder(prefix, t))
                    if (t.id in open) t.items.mapNotNull(byId::get).forEach { add(ShelfRow.Playlist(prefix, it, t.id)) }
                } else {
                    add(ShelfRow.Playlist(prefix, t as FolderEntry, null))
                }
            }
        }
        return laidOut
    }

    /** A row was picked up. A folder closes while it moves, so its playlists go with it. */
    fun start(key: String, open: MutableList<String>) {
        val list = laidOut.toMutableStateList()
        val folder = (list.firstOrNull { it.key == key } as? ShelfRow.Folder)?.folder
        if (folder != null && folder.id in open) {
            list.removeAll { it is ShelfRow.Playlist && it.folderId == folder.id }
            open.remove(folder.id)
            reopen = folder.id
        }
        working = list
    }

    /**
     * The held row passed another. A playlist joins the folder it lands in: the one whose open
     * heading or playlist is just above it.
     */
    fun move(from: Any, to: Any, open: List<String>): Boolean {
        val list = working ?: return false
        val i = list.indexOfFirst { it.key == from }
        val j = list.indexOfFirst { it.key == to }
        if (i < 0 || j < 0) return false
        var row = list.removeAt(i)
        if (row is ShelfRow.Playlist) {
            val above = list.getOrNull(j - 1)
            row = row.into(
                when (above) {
                    is ShelfRow.Folder -> above.folder.id.takeIf { it in open }
                    is ShelfRow.Playlist -> above.folderId
                    null -> null
                },
            )
        }
        list.add(j, row)
        return true
    }

    /** Let go: saves the order, and on Spotify moves the playlist there too. */
    fun stop(app: AppController, key: String, open: MutableList<String>) {
        val list = working ?: return
        val inside = folders.associate { f ->
            // An open folder holds what's under it now (and any playlist it lists that isn't
            // loaded); a closed one isn't in the list, so it keeps what it had.
            f.id to if (f.id in open) {
                list.filterIsInstance<ShelfRow.Playlist>().filter { it.folderId == f.id }.map { it.entry.id } + f.items.filter { it !in entryIds }
            } else {
                f.items
            }
        }
        val top = list.mapNotNull {
            when (it) {
                is ShelfRow.Folder -> it.folder.id
                is ShelfRow.Playlist -> it.entry.id.takeIf { _ -> it.folderId == null }
            }
        }
        val before = flatten(laidOut.mapNotNull { if (it is ShelfRow.Folder) it.folder.id else (it as ShelfRow.Playlist).entry.id.takeIf { _ -> it.folderId == null } }, folders.associate { it.id to it.items })
        val after = flatten(top, inside)
        app.library.arrange(provider, top, inside)
        reopen?.let { if (it !in open) open.add(it) }
        reopen = null
        working = null

        val moved = (laidOut.firstOrNull { it.key == key } as? ShelfRow.Playlist)?.entry?.id ?: return
        if (provider != "spotify" || before == after) return
        val at = after.indexOf(moved)
        if (at < 0 || before.indexOf(moved) == at && before.getOrNull(at - 1) == after.getOrNull(at - 1)) return
        app.spotifyTask("Couldn't move it on Spotify") { app.wave.spotify.api.moveInLibrary(moved, after.getOrNull(at - 1)) }
    }

    /** Every playlist in order, each folder's in its place. */
    private fun flatten(top: List<String>, inside: Map<String, List<String>>) = top.flatMap { inside[it] ?: listOf(it) }
}

/**
 * Where the Playlists tab puts things: a list of rows, or a grid of cards (where headings and
 * folders take the full width). Either way, holding a playlist or folder picks it up to move.
 */
interface PlaylistsScope {
    fun full(key: String, content: @Composable () -> Unit)
    fun shelf(app: AppController, shelf: PlaylistShelf, rows: List<ShelfRow>, providerName: String, entries: List<FolderEntry>, open: SnapshotStateList<String>)
}

/** Row picture size: compact or large. */
fun playlistRowArt(large: Boolean) = if (large) 64.dp else 52.dp

class ListPlaylists(
    private val scope: LazyListScope,
    private val reorder: ReorderableLazyListState,
    private val haptics: HapticFeedback,
    private val art: androidx.compose.ui.unit.Dp,
) : PlaylistsScope {
    override fun full(key: String, content: @Composable () -> Unit) = scope.item(key = key) { content() }

    override fun shelf(app: AppController, shelf: PlaylistShelf, rows: List<ShelfRow>, providerName: String, entries: List<FolderEntry>, open: SnapshotStateList<String>) {
        scope.itemsIndexed(rows, key = { _, row -> row.key }) { index, row ->
            ReorderableItem(reorder, key = row.key) { dragging ->
                val handle = dragHandle(this, haptics, shelf, app, row.key, open)
                Held(dragging) { held ->
                    when (row) {
                        is ShelfRow.Folder -> FolderRow(app, row.folder, providerName, entries, open, handle, art, held)
                        is ShelfRow.Playlist -> {
                            val last = (rows.getOrNull(index + 1) as? ShelfRow.Playlist)?.folderId != row.folderId
                            InFolder(row.folderId != null, last, art) { PlaylistRow(row.entry, handle, art, held) }
                        }
                    }
                }
            }
        }
    }
}

class GridPlaylists(
    private val scope: androidx.compose.foundation.lazy.grid.LazyGridScope,
    private val reorder: sh.calvin.reorderable.ReorderableLazyGridState,
    private val haptics: HapticFeedback,
) : PlaylistsScope {
    override fun full(key: String, content: @Composable () -> Unit) =
        scope.item(key = key, span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { content() }

    override fun shelf(app: AppController, shelf: PlaylistShelf, rows: List<ShelfRow>, providerName: String, entries: List<FolderEntry>, open: SnapshotStateList<String>) {
        // An open folder's cards end with a full-width gap, so the next card starts a new line.
        val cells: List<Any> = buildList {
            rows.forEachIndexed { i, row ->
                add(row)
                val folder = (row as? ShelfRow.Playlist)?.folderId
                if (folder != null && (rows.getOrNull(i + 1) as? ShelfRow.Playlist)?.folderId != folder) add("${row.key}-end")
            }
        }
        scope.gridItems(
            cells,
            key = { if (it is ShelfRow) it.key else it as String },
            span = { if (it is ShelfRow.Playlist) androidx.compose.foundation.lazy.grid.GridItemSpan(1) else androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) },
        ) { cell ->
            if (cell !is ShelfRow) {
                Spacer(Modifier.height(6.dp))
                return@gridItems
            }
            ReorderableItem(reorder, key = cell.key) { dragging ->
                val handle = dragHandle(this, haptics, shelf, app, cell.key, open)
                Held(dragging) { held ->
                    when (cell) {
                        is ShelfRow.Folder -> FolderRow(app, cell.folder, providerName, entries, open, handle, playlistRowArt(false), held)
                        is ShelfRow.Playlist -> PlaylistCard(cell.entry, handle, inFolder = cell.folderId != null, held)
                    }
                }
            }
        }
    }
}

/** Holding the row or card picks it up; letting go saves where it went. */
private fun dragHandle(
    scope: sh.calvin.reorderable.ReorderableCollectionItemScope,
    haptics: HapticFeedback,
    shelf: PlaylistShelf,
    app: AppController,
    key: String,
    open: SnapshotStateList<String>,
): Modifier = with(scope) {
    Modifier.longPressDraggableHandle(
        onDragStarted = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            shelf.start(key, open)
        },
        onDragStopped = { shelf.stop(app, key, open) },
    )
}

/**
 * The picked-up row or card grows a little; [content] gets the tint to fill its own tappable
 * shape with, so the highlight covers exactly where the ripple does.
 */
@Composable
private fun Held(dragging: Boolean, content: @Composable (held: Color) -> Unit) {
    val lift by animateFloatAsState(if (dragging) 1.03f else 1f, label = "lift")
    val held by androidx.compose.animation.animateColorAsState(if (dragging) controlTint() else Color.Transparent, label = "held")
    Box(Modifier.graphicsLayer { scaleX = lift; scaleY = lift }) { content(held) }
}

/** A playlist as a row: picture, name, subtitle and ⋮. */
@Composable
private fun PlaylistRow(e: FolderEntry, handle: Modifier, art: androidx.compose.ui.unit.Dp, held: Color) {
    val colors = LocalWaveColors.current
    Row(
        handle
            .fillMaxWidth()
            .padding(horizontal = RowOuterInset)
            .clip(RoundedCornerShape(RowRadius))
            .background(held)
            .clickable(onClick = e.open)
            .padding(start = RowInset, top = RowInset, bottom = RowInset),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EntryArt(e, Modifier.size(art).clip(RoundedCornerShape(10.dp)))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(e.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(e.subtitle, fontSize = 13.sp, color = colors.contentDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconCircle(Icons.More, onClick = e.more, tint = colors.contentDim)
    }
}

/** A playlist as a card, like Home's "Your playlists": square picture, name and subtitle under it. */
@Composable
private fun PlaylistCard(e: FolderEntry, handle: Modifier, inFolder: Boolean, held: Color) {
    val colors = LocalWaveColors.current
    val tint = controlTint()
    Column(
        handle
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            // A folder's playlists sit on a light panel so they read as its own.
            .then(if (inFolder) Modifier.background(tint) else Modifier)
            .background(held)
            .clickable(onClick = e.open)
            .padding(6.dp),
    ) {
        EntryArt(e, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp)))
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(e.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(e.subtitle, fontSize = 13.sp, color = colors.contentDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconCircle(Icons.More, onClick = e.more, tint = colors.contentDim, size = 28.dp, iconSize = 16.dp)
        }
    }
}

/** A playlist, indented along the folder's line when it's inside one. */
@Composable
private fun InFolder(inside: Boolean, last: Boolean, art: androidx.compose.ui.unit.Dp, content: @Composable () -> Unit) {
    val colors = LocalWaveColors.current
    val indent by animateDpAsState(if (inside) 44.dp else 0.dp, label = "indent")
    val line = colors.contentDim.copy(alpha = 0.35f * (indent / 44.dp))
    Box(
        Modifier
            .fillMaxWidth()
            // Lined up under the middle of the folder's icon, ending at the folder's last playlist.
            .drawBehind {
                if (indent > 0.dp) {
                    val x = (RowOuterInset + RowInset + art / 2).toPx()
                    val end = if (last) size.height - 6.dp.toPx() else size.height
                    drawLine(line, Offset(x, 0f), Offset(x, end), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                }
            }
            .padding(start = indent),
    ) { content() }
}

@Composable
private fun FolderRow(
    app: AppController,
    folder: PlaylistFolder,
    providerName: String,
    entries: List<FolderEntry>,
    open: SnapshotStateList<String>,
    handle: Modifier,
    art: androidx.compose.ui.unit.Dp,
    held: Color,
) {
    val colors = LocalWaveColors.current
    val expanded = folder.id in open
    val count = folder.items.count { id -> entries.any { it.id == id } }
    val turn by animateFloatAsState(if (expanded) 90f else 0f, label = "folderChevron")
    Row(
        handle
            .fillMaxWidth()
            .padding(horizontal = RowOuterInset)
            .clip(RoundedCornerShape(RowRadius))
            .background(held)
            .clickable { if (expanded) open.remove(folder.id) else open.add(folder.id) }
            .padding(start = RowInset, top = RowInset, bottom = RowInset),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(art).clip(RoundedCornerShape(10.dp)).background(controlTint()), contentAlignment = Alignment.Center) {
            WaveIcon(if (expanded) Icons.FolderOpen else Icons.Folder, size = 22.dp, tint = colors.content)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(folder.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Folder • $count ${if (count == 1) "playlist" else "playlists"}", fontSize = 13.sp, color = colors.contentDim)
        }
        WaveIcon(Icons.ChevronRight, size = 20.dp, tint = colors.contentDim, modifier = Modifier.rotate(turn))
        IconCircle(Icons.More, onClick = { app.showFolderMenu(folder, providerName, entries) }, tint = colors.contentDim)
    }
}

fun AppController.askNewFolder(provider: String) {
    askText("New folder", confirm = "Create") { library.createFolder(it, provider) }
}

internal fun AppController.showFolderMenu(folder: PlaylistFolder, providerName: String, entries: List<FolderEntry>) {
    menus.show {
        MenuHeader(null, folder.name, "Folder • $providerName")
        MenuRow(Icons.ListPlus, "Add playlists") { pickFolderPlaylists(folder, providerName, entries) }
        MenuRow(Icons.SquarePen, "Rename") {
            menus.dismiss()
            askText("Rename folder", folder.name) { library.renameFolder(folder.id, it) }
        }
        MenuRow(Icons.Trash, "Delete folder", destructive = true) {
            menus.dismiss()
            confirm("Delete folder?", "\"${folder.name}\" will be removed. Its playlists stay in your library.", "Delete") { library.deleteFolder(folder.id) }
        }
    }
}

/** Ticks which of the provider's playlists are in the folder. */
private fun AppController.pickFolderPlaylists(folder: PlaylistFolder, providerName: String, entries: List<FolderEntry>) {
    val chosen = androidx.compose.runtime.mutableStateListOf<String>().apply { addAll(folder.items.filter { id -> entries.any { it.id == id } }) }
    menus.show(
        footer = {
            val colors = LocalWaveColors.current
            Text(
                "Save",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                color = colors.onAccent,
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .padding(top = 10.dp)
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .background(colors.accent)
                    .clickable {
                        menus.dismiss()
                        library.setFolderItems(folder.id, chosen.toList())
                    }
                    .padding(vertical = 14.dp),
            )
        },
    ) {
        val state by library.state.collectAsState()
        // Playlists already in another folder say so; ticking one moves it here.
        val elsewhere = state.folders.filter { it.id != folder.id }.flatMap { f -> f.items.map { it to f.name } }.toMap()
        MenuLabel("$providerName playlists in \"${folder.name}\"")
        entries.forEach { e ->
            val sub = elsewhere[e.id]?.let { "In $it" } ?: e.subtitle
            PickRow(e.art, e.title, sub, checked = e.id in chosen) { if (e.id in chosen) chosen.remove(e.id) else chosen.add(e.id) }
        }
    }
}
