package com.ruskcoder.wavemusic.ui.menus

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeSourceSelection
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import com.ruskcoder.wavemusic.data.Playlist
import com.ruskcoder.wavemusic.data.PlaylistTarget
import com.ruskcoder.wavemusic.data.Song
import com.ruskcoder.wavemusic.data.innertube.AlbumItem
import com.ruskcoder.wavemusic.data.innertube.ArtistItem
import com.ruskcoder.wavemusic.data.innertube.PlaylistItem
import com.ruskcoder.wavemusic.data.innertube.SongItem
import com.ruskcoder.wavemusic.data.innertube.YtItem
import com.ruskcoder.wavemusic.ui.components.Artwork
import com.ruskcoder.wavemusic.ui.components.Icons
import com.ruskcoder.wavemusic.ui.components.WaveIcon
import com.ruskcoder.wavemusic.ui.components.artUrl
import com.ruskcoder.wavemusic.ui.components.controlTint
import com.ruskcoder.wavemusic.ui.components.rememberSheetDragState
import com.ruskcoder.wavemusic.ui.components.sheetDragAll
import com.ruskcoder.wavemusic.ui.components.itemSubtitle
import com.ruskcoder.wavemusic.ui.nav.AppController
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** The one sheet and the one dialog the app can show at a time. */
@Stable
class MenuState {
    var sheet: (@Composable ColumnScope.() -> Unit)? by mutableStateOf(null)
        private set
    /** Pinned under the sheet's scrolling content, e.g. the playlist picker's Add button. */
    var footer: (@Composable () -> Unit)? by mutableStateOf(null)
        private set
    var dialog: (@Composable () -> Unit)? by mutableStateOf(null)
        private set

    fun show(footer: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
        sheet = content
        this.footer = footer
    }

    fun dismiss() {
        sheet = null
    }

    fun showDialog(content: @Composable () -> Unit) {
        dialog = content
    }

    fun dismissDialog() {
        dialog = null
    }

    /** A small glass menu under a button; [anchor] is the button's bounds in the window. */
    var popup: PopupSpec? by mutableStateOf(null)
        private set

    fun showPopup(anchor: androidx.compose.ui.geometry.Rect, content: @Composable ColumnScope.() -> Unit) {
        popup = PopupSpec(anchor, content)
    }

    fun dismissPopup() {
        popup = null
    }
}

class PopupSpec(val anchor: androidx.compose.ui.geometry.Rect, val content: @Composable ColumnScope.() -> Unit)

// ---- Hosts -------------------------------------------------------------------------------------

/** Draws the open sheet as a glass panel at the bottom, over a dimmed screen. */
@Composable
fun MenuHost(state: MenuState, hazeState: HazeState) {
    val colors = LocalWaveColors.current
    var last by remember { mutableStateOf(state.sheet) }
    var lastFooter by remember { mutableStateOf(state.footer) }
    if (state.sheet != null) {
        last = state.sheet
        lastFooter = state.footer
    }
    val open = state.sheet != null
    // Registered when it opens, so the newest sheet is the one back closes.
    if (open) BackHandler(onBack = state::dismiss)

    AnimatedVisibility(visible = open, enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.4f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = state::dismiss),
        )
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            visible = open,
            enter = slideInVertically(com.ruskcoder.wavemusic.ui.components.WaveMotion.sheet()) { it } + fadeIn(tween(200)),
            exit = slideOutVertically(com.ruskcoder.wavemusic.ui.components.WaveMotion.sheet(380)) { it } + fadeOut(tween(260, delayMillis = 120)),
        ) {
            // Swipe down anywhere on the sheet to close it, including overscrolling its content.
            val drag = rememberSheetDragState(onDismiss = state::dismiss)
            val style = remember(colors) {
                HazeBlurStyle {
                    blurRadius(36.dp)
                    noiseFactor(0f)
                    backgroundColor(colors.background)
                }
            }
            Column(
                Modifier
                    .offset { IntOffset(0, drag.offset.roundToInt()) }
                    .fillMaxWidth()
                    .heightIn(max = 640.dp)
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .hazeBlur(HazeInput.Sources(hazeState, HazeSourceSelection.All), style = style, performanceMode = HazePerformanceMode.Balanced)
                    .background(colors.background.copy(alpha = if (colors.isDark) 0.55f else 0.7f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .sheetDragAll(drag)
                    .navigationBarsPadding()
                    .padding(bottom = 12.dp),
            ) {
                Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(width = 36.dp, height = 4.dp).clip(CircleShape).background(colors.contentDim.copy(alpha = 0.5f)))
                }
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    last?.invoke(this)
                }
                lastFooter?.invoke()
            }
        }
    }
}

/** Draws the open dialog as a glass card in the middle of the screen. */
@Composable
fun DialogHost(state: MenuState, hazeState: HazeState) {
    val colors = LocalWaveColors.current
    var last by remember { mutableStateOf(state.dialog) }
    if (state.dialog != null) last = state.dialog
    val open = state.dialog != null
    if (open) BackHandler(onBack = state::dismissDialog)
    AnimatedVisibility(visible = open, enter = fadeIn(tween(160)), exit = fadeOut(tween(160))) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = state::dismissDialog)
                .imePadding(),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedVisibility(visible = open, enter = scaleIn(initialScale = 0.92f) + fadeIn(), exit = scaleOut(targetScale = 0.95f) + fadeOut()) {
                val style = remember(colors) {
                    HazeBlurStyle {
                        blurRadius(36.dp)
                        noiseFactor(0f)
                        backgroundColor(colors.background)
                    }
                }
                Column(
                    Modifier
                        .padding(horizontal = 28.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(28.dp))
                        .hazeBlur(HazeInput.Sources(hazeState, HazeSourceSelection.All), style = style)
                        .background(colors.background.copy(alpha = if (colors.isDark) 0.6f else 0.75f))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                        .padding(22.dp),
                ) {
                    last?.invoke()
                }
            }
        }
    }
}

// ---- Building blocks ---------------------------------------------------------------------------

@Composable
fun MenuHeader(art: String?, title: String, subtitle: String, round: Boolean = false) {
    val colors = LocalWaveColors.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Artwork(art, Modifier.size(56.dp), if (round) CircleShape else RoundedCornerShape(10.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = colors.content, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, fontSize = 13.sp, color = colors.contentDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A row of big rounded tiles for the most common actions. */
@Composable
fun MenuTiles(vararg tiles: Triple<Int, String, () -> Unit>) {
    val colors = LocalWaveColors.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        tiles.forEach { (icon, label, onClick) ->
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(controlTint())
                    .clickable(onClick = onClick)
                    .padding(vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                WaveIcon(icon, size = 22.dp, tint = colors.content)
                Spacer(Modifier.height(8.dp))
                // Trimmed line height and centred text, so the icon and label sit in the middle
                // of the tile rather than riding high with extra space under the label.
                Text(
                    label,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    style = TextStyle(fontFamily = com.ruskcoder.wavemusic.ui.theme.Lexend, 
                        lineHeight = 12.sp,
                        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
                    ),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                )
            }
        }
    }
}

/** The red of a liked song's filled heart. */
val LikeRed = Color(0xFFFF4D67)

/** The song sheet's tiles: like, download (with its progress) and add to playlist. */
@Composable
private fun AppController.SongMenuTiles(song: Song) {
    val colors = LocalWaveColors.current
    val downloads = player.getApplication<com.ruskcoder.wavemusic.WaveApp>().downloads
    val states by downloads.states.collectAsState()
    val state = states[song.videoId]
    val likes by wave.likes.state.collectAsState()
    val liked = song.videoId in likes.ids
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Tile(label = if (liked) "Liked" else "Like", onClick = { toggleLike(song) }) {
            WaveIcon(if (liked) Icons.HeartFilled else Icons.Heart, size = 22.dp, tint = if (liked) LikeRed else colors.content)
        }
        val label = when (state) {
            null -> "Download"
            is com.ruskcoder.wavemusic.data.DownloadState.Done -> "Downloaded"
            else -> "Downloading…"
        }
        val detail = when (state) {
            null -> null
            com.ruskcoder.wavemusic.data.DownloadState.Queued -> "Waiting"
            is com.ruskcoder.wavemusic.data.DownloadState.Running ->
                if (state.total > 0) "${mb(state.done)} of ${mb(state.total)}" else mb(state.done)
            is com.ruskcoder.wavemusic.data.DownloadState.Done -> mb(state.bytes)
        }
        Tile(
            label = label,
            detail = detail,
            onClick = {
                when (state) {
                    null -> downloads.download(listOf(song))
                    is com.ruskcoder.wavemusic.data.DownloadState.Done -> {
                        menus.dismiss()
                        confirm("Remove download?", "\"${song.title}\" will stream again instead of playing from your phone.", "Remove") {
                            downloads.remove(song.videoId)
                            toast("Download removed")
                        }
                    }
                    else -> Unit
                }
            },
        ) {
            when (state) {
                null -> WaveIcon(Icons.Download, size = 22.dp, tint = colors.content)
                is com.ruskcoder.wavemusic.data.DownloadState.Done -> WaveIcon(Icons.CircleCheck, size = 22.dp, tint = colors.content)
                is com.ruskcoder.wavemusic.data.DownloadState.Running -> if (state.total > 0) {
                    androidx.compose.material3.CircularProgressIndicator(
                        progress = { (state.done.toFloat() / state.total).coerceIn(0f, 1f) },
                        modifier = Modifier.size(22.dp),
                        color = colors.content,
                        trackColor = colors.content.copy(alpha = 0.15f),
                        strokeWidth = 2.dp,
                    )
                } else {
                    androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), color = colors.content, strokeWidth = 2.dp)
                }
                else -> androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), color = colors.content, strokeWidth = 2.dp)
            }
        }
        Tile(label = "Add to\nplaylist", onClick = { showAddToPlaylist(listOf(song)) }) {
            WaveIcon(Icons.ListPlus, size = 22.dp, tint = colors.content)
        }
    }
}

/**
 * A playlist sheet's tiles, the same three as a song's: radio, download (every song, with how
 * many are saved so far) and add to playlist. [preloaded] is the playlist's songs, fetched before
 * the sheet opened so the download count is there from the first frame; when that fetch failed,
 * [loadSongs] tries again in the background.
 */
@Composable
private fun AppController.CollectionMenuTiles(
    title: String,
    onRadio: () -> Unit,
    preloaded: List<Song>?,
    loadSongs: suspend () -> List<Song>,
) {
    val colors = LocalWaveColors.current
    val downloads = player.getApplication<com.ruskcoder.wavemusic.WaveApp>().downloads
    val states by downloads.states.collectAsState()
    var songs by remember { mutableStateOf(preloaded) }
    // The sheet opens at once; while the songs load the download tile shows a spinner.
    var loading by remember { mutableStateOf(preloaded == null) }
    LaunchedEffect(Unit) {
        if (songs == null) songs = runCatching { loadSongs() }.getOrNull()
        loading = false
    }
    val ids = songs?.map { it.videoId }?.distinct().orEmpty()
    val done = ids.count { states[it] is com.ruskcoder.wavemusic.data.DownloadState.Done }
    // Songs not on the phone and not queued. A song shared with another playlist that's still
    // downloading is already queued, so it doesn't block queuing the rest of this one.
    val missing = ids.count { states[it] == null }
    val all = ids.isNotEmpty() && done == ids.size
    val active = !all && ids.isNotEmpty() && missing == 0
    fun withSongs(action: (List<Song>) -> Unit) {
        songs?.takeIf { it.isNotEmpty() }?.let(action) ?: scope.launch {
            runCatching { loadSongs() }
                .onSuccess { songs = it; if (it.isNotEmpty()) action(it) else toast("$title is empty") }
                .onFailure { toast("Couldn't load $title") }
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Tile(label = "Start\nradio", onClick = { menus.dismiss(); onRadio() }) {
            WaveIcon(Icons.Radio, size = 22.dp, tint = colors.content)
        }
        val noun = if (ids.size == 1) "song" else "songs"
        Tile(
            label = when {
                all -> "Downloaded"
                active -> "Downloading…"
                else -> "Download"
            },
            // How much of the playlist is on the phone; nothing until at least one song is.
            detail = if (done > 0) "$done of ${ids.size}" else null,
            onClick = {
                when {
                    all -> {
                        menus.dismiss()
                        confirm("Remove downloads?", "The ${ids.size} $noun in \"$title\" will stream again instead of playing from your phone.", "Remove") {
                            ids.forEach(downloads::remove)
                            toast("Downloads removed")
                        }
                    }
                    active -> Unit
                    else -> withSongs { list ->
                        val unique = list.distinctBy { it.videoId }
                        val left = unique.count { downloads.states.value[it.videoId] == null }
                        downloads.download(list)
                        toast(if (left == unique.size) "Downloading ${unique.size} songs" else "Downloading $left more songs")
                    }
                }
            },
        ) {
            when {
                loading -> androidx.compose.material3.CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    color = colors.content,
                    trackColor = Color.Transparent,
                    strokeWidth = 2.dp,
                )
                all -> WaveIcon(Icons.CircleCheck, size = 22.dp, tint = colors.content)
                active -> androidx.compose.material3.CircularProgressIndicator(
                    progress = { if (ids.isEmpty()) 0f else done.toFloat() / ids.size },
                    modifier = Modifier.size(22.dp),
                    color = colors.content,
                    trackColor = colors.content.copy(alpha = 0.15f),
                    strokeWidth = 2.dp,
                )
                else -> WaveIcon(Icons.Download, size = 22.dp, tint = colors.content)
            }
        }
        Tile(label = "Add to\nplaylist", onClick = { withSongs { showAddToPlaylist(it) } }) {
            WaveIcon(Icons.ListPlus, size = 22.dp, tint = colors.content)
        }
    }
}

private fun mb(bytes: Long): String = String.format(java.util.Locale.US, "%.1f MB", bytes / 1_048_576.0)

@Composable
internal fun androidx.compose.foundation.layout.RowScope.Tile(
    label: String,
    detail: String? = null,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
) {
    val colors = LocalWaveColors.current
    Column(
        Modifier
            .weight(1f)
            // One fixed height for every tile, a little under square: the Download tile with
            // its size line, which is the tallest. Content is centred inside.
            .height(TileHeight)
            .clip(RoundedCornerShape(18.dp))
            .background(controlTint())
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) { icon() }
        Spacer(Modifier.height(8.dp))
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = colors.content,
            // Two lines for the labels written that way ("Start radio", "Add to playlist").
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            // Roomier lines for the two-line labels; a one-line label trims to the same height.
            style = TileText.copy(lineHeight = 16.sp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        )
        if (detail != null) {
            Spacer(Modifier.height(1.dp))
            Text(
                detail,
                fontSize = 11.sp,
                color = colors.contentDim,
                maxLines = 1,
                textAlign = TextAlign.Center,
                style = TileText.copy(lineHeight = 11.sp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            )
        }
    }
}

/** 16dp above and below the Download tile's icon, label and size line. */
private val TileHeight = 86.dp

private val TileText = TextStyle(
    fontFamily = com.ruskcoder.wavemusic.ui.theme.Lexend,
    lineHeight = 12.sp,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
)

/** New playlist: a name, and (an icon in the field) whether it goes to YouTube Music or the phone. */
fun AppController.askNewPlaylist(onConfirm: (name: String, toAccount: Boolean) -> Unit) {
    val signedIn = player.getApplication<com.ruskcoder.wavemusic.WaveApp>().account.signedIn
    menus.showDialog {
        val colors = LocalWaveColors.current
        var text by remember { mutableStateOf("") }
        var toAccount by remember { mutableStateOf(signedIn) }
        var picking by remember { mutableStateOf(false) }
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        val submit = {
            if (text.isNotBlank()) {
                menus.dismissDialog()
                onConfirm(text.trim(), toAccount && signedIn)
            }
        }
        Text("Create a new playlist", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.content)
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(controlTint())
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f).padding(vertical = 14.dp), contentAlignment = Alignment.CenterStart) {
                if (text.isEmpty()) Text("Playlist name", fontSize = 17.sp, color = colors.contentDim)
                BasicTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    textStyle = TextStyle(fontFamily = com.ruskcoder.wavemusic.ui.theme.Lexend, fontSize = 17.sp, color = colors.content),
                    cursorBrush = SolidColor(colors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
            Box {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).clickable { picking = true },
                    contentAlignment = Alignment.Center,
                ) {
                    if (toAccount && signedIn) {
                        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(com.ruskcoder.wavemusic.R.drawable.ytm_logo), "YouTube Music", Modifier.size(22.dp))
                    } else {
                        WaveIcon(Icons.Phone, size = 20.dp, tint = colors.content)
                    }
                }
                androidx.compose.material3.DropdownMenu(
                    expanded = picking,
                    onDismissRequest = { picking = false },
                    shape = RoundedCornerShape(16.dp),
                    containerColor = colors.background,
                ) {
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text("Local", color = colors.content) },
                        leadingIcon = { WaveIcon(Icons.Phone, size = 20.dp, tint = colors.content) },
                        trailingIcon = { if (!toAccount || !signedIn) WaveIcon(Icons.Check, size = 18.dp, tint = colors.accent) },
                        onClick = { toAccount = false; picking = false },
                    )
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(if (signedIn) "YouTube Music" else "YouTube Music (sign in first)", color = if (signedIn) colors.content else colors.contentDim) },
                        leadingIcon = {
                            androidx.compose.foundation.Image(
                                androidx.compose.ui.res.painterResource(com.ruskcoder.wavemusic.R.drawable.ytm_logo),
                                null,
                                Modifier.size(20.dp).graphicsLayer { alpha = if (signedIn) 1f else 0.4f },
                            )
                        },
                        trailingIcon = { if (toAccount && signedIn) WaveIcon(Icons.Check, size = 18.dp, tint = colors.accent) },
                        enabled = signedIn,
                        onClick = { toAccount = true; picking = false },
                    )
                }
            }
        }
        DialogButtons("Create", text.isNotBlank(), onCancel = menus::dismissDialog, onConfirm = { submit() })
    }
}

@Composable
fun MenuRow(icon: Int, label: String, destructive: Boolean = false, onClick: () -> Unit) {
    val colors = LocalWaveColors.current
    val tint = if (destructive) Color(0xFFFF5A5F) else colors.content
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WaveIcon(icon, size = 22.dp, tint = tint)
        Spacer(Modifier.width(18.dp))
        Text(label, fontSize = 16.sp, color = tint)
    }
}

@Composable
fun MenuLabel(text: String) {
    Text(
        text,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        color = LocalWaveColors.current.contentDim,
        modifier = Modifier.padding(start = 22.dp, top = 12.dp, bottom = 4.dp),
    )
}

// ---- Dialogs -----------------------------------------------------------------------------------

@Composable
internal fun DialogButtons(confirm: String, enabled: Boolean, onCancel: () -> Unit, onConfirm: () -> Unit, destructive: Boolean = false) {
    val colors = LocalWaveColors.current
    Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.End) {
        Text(
            "Cancel",
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.contentDim,
            modifier = Modifier.clip(CircleShape).clickable(onClick = onCancel).padding(horizontal = 16.dp, vertical = 10.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            confirm,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (destructive) Color.White else colors.onAccent,
            modifier = Modifier
                .clip(CircleShape)
                .background((if (destructive) Color(0xFFE5484D) else colors.accent).copy(alpha = if (enabled) 1f else 0.4f))
                .clickable(enabled = enabled, onClick = onConfirm)
                .padding(horizontal = 18.dp, vertical = 10.dp),
        )
    }
}

fun AppController.askText(title: String, initial: String = "", confirm: String = "Save", onConfirm: (String) -> Unit) {
    menus.showDialog {
        val colors = LocalWaveColors.current
        var text by remember { mutableStateOf(initial) }
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.content)
        Spacer(Modifier.height(16.dp))
        BasicTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            textStyle = TextStyle(fontFamily = com.ruskcoder.wavemusic.ui.theme.Lexend, fontSize = 17.sp, color = colors.content),
            cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                if (text.isNotBlank()) {
                    menus.dismissDialog()
                    onConfirm(text.trim())
                }
            }),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(controlTint())
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .focusRequester(focus),
        )
        DialogButtons(confirm, text.isNotBlank(), onCancel = menus::dismissDialog, onConfirm = {
            menus.dismissDialog()
            onConfirm(text.trim())
        })
    }
}

fun AppController.confirm(title: String, message: String, confirm: String, onConfirm: () -> Unit) {
    menus.showDialog {
        val colors = LocalWaveColors.current
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.content)
        Spacer(Modifier.height(8.dp))
        Text(message, fontSize = 15.sp, color = colors.contentDim)
        DialogButtons(confirm, true, onCancel = menus::dismissDialog, onConfirm = {
            menus.dismissDialog()
            onConfirm()
        }, destructive = true)
    }
}

// ---- Actions -----------------------------------------------------------------------------------

/** Tapping an item: songs play with a radio after them, everything else opens its page. */
fun AppController.openItem(item: YtItem) {
    when (item) {
        is SongItem -> player.startRadio(item.song)
        is AlbumItem -> openAlbum(item.id, item)
        is ArtistItem -> openArtist(item.id, item)
        is PlaylistItem -> openPlaylist(item)
    }
}

fun AppController.showItemMenu(item: YtItem) {
    when (item) {
        is SongItem -> showSongMenu(item.song)
        is AlbumItem -> showAlbumMenu(item)
        is ArtistItem -> showArtistMenu(item)
        is PlaylistItem -> showPlaylistMenu(item)
    }
}

private fun share(context: Context, title: String, url: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, url)
    }
    context.startActivity(Intent.createChooser(send, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** An extra menu row a page adds for its own context, e.g. "Remove from playlist". */
data class ExtraAction(val icon: Int, val label: String, val destructive: Boolean = false, val onClick: () -> Unit)

/**
 * A song's sheet. [inPlayer] is the full player's menu, which also holds the sleep timer (it acts
 * on playback, not on the song). [lyricsTools] is the lyrics page's menu.
 */
fun AppController.showSongMenu(song: Song, extras: List<ExtraAction> = emptyList(), inPlayer: Boolean = false, lyricsTools: Boolean = false) {
    menus.show {
        val context = LocalContext.current
        MenuHeader(song.artUrl(), song.title, listOf(song.artist, song.album?.name).filterNotNull().filter { it.isNotBlank() }.joinToString(" • "))
        // From the lyrics page the tiles are lyrics tools; elsewhere like, download, add to playlist.
        if (lyricsTools) LyricsMenuTiles(song) else SongMenuTiles(song)
        MenuRow(Icons.Radio, "Start radio") { menus.dismiss(); player.startRadio(song) }
        if (inPlayer) SleepTimerRow()
        MenuRow(Icons.ListStart, "Play next") { menus.dismiss(); playNext(listOf(song)) }
        MenuRow(Icons.ListEnd, "Add to queue") { menus.dismiss(); addToQueue(listOf(song)) }
        song.album?.let { album -> MenuRow(Icons.Album, "Go to album") { menus.dismiss(); openAlbum(album.id) } }
        val artists = song.artists.filter { it.id != null }
        if (artists.size == 1) {
            MenuRow(Icons.User, "Go to artist") { menus.dismiss(); openArtist(artists[0].id!!) }
        } else if (artists.size > 1) {
            MenuRow(Icons.Users, "Go to artist") {
                menus.show {
                    MenuLabel("Artists")
                    artists.forEach { a -> MenuRow(Icons.User, a.name) { menus.dismiss(); openArtist(a.id!!) } }
                }
            }
        }
        MenuRow(Icons.Share, "Share") { menus.dismiss(); share(context, song.title, "https://music.youtube.com/watch?v=${song.videoId}") }
        extras.forEach { e -> MenuRow(e.icon, e.label, destructive = e.destructive) { menus.dismiss(); e.onClick() } }
    }
}

/** The full player's sleep timer row: shows the time left while one is set. */
@Composable
private fun AppController.SleepTimerRow() {
    val timer by player.sleepTimer.collectAsState()
    var now by remember { mutableStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(timer) {
        while (timer?.endsAtElapsed != null) {
            now = android.os.SystemClock.elapsedRealtime()
            kotlinx.coroutines.delay(1_000)
        }
    }
    val t = timer
    val label = when {
        t == null -> "Sleep timer"
        t.endOfSong -> "Sleep timer · end of song"
        else -> "Sleep timer · ${formatLeft((t.endsAtElapsed ?: now) - now)} left"
    }
    MenuRow(Icons.Timer, label) { showSleepTimer() }
}

private fun formatLeft(ms: Long): String {
    val total = (ms.coerceAtLeast(0) + 999) / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val sec = total % 60
    return if (h > 0) String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, sec) else String.format(java.util.Locale.US, "%d:%02d", m, sec)
}

/** Picks when to stop playing: after a number of minutes, or at the end of this song. */
fun AppController.showSleepTimer() {
    menus.show {
        val timer by player.sleepTimer.collectAsState()
        MenuLabel("Stop playing after")
        listOf(5, 10, 15, 30, 45, 60, 90).forEach { minutes ->
            MenuRow(Icons.Timer, if (minutes < 60) "$minutes minutes" else if (minutes == 60) "1 hour" else "${minutes / 60} h ${minutes % 60} min") {
                menus.dismiss()
                player.setSleepTimer(minutes)
                toast("Stopping in ${if (minutes < 60) "$minutes minutes" else "$minutes min"}")
            }
        }
        MenuRow(Icons.Music, "End of this song") {
            menus.dismiss()
            player.sleepAtEndOfSong()
            toast("Stopping at the end of this song")
        }
        MenuRow(Icons.Pencil, "Custom…") {
            menus.dismiss()
            askText("Minutes until playback stops", confirm = "Start") { text ->
                val minutes = text.filter { it.isDigit() }.toIntOrNull()?.coerceIn(1, 24 * 60)
                if (minutes == null) {
                    toast("Enter a number of minutes")
                } else {
                    player.setSleepTimer(minutes)
                    toast("Stopping in $minutes min")
                }
            }
        }
        if (timer != null) {
            MenuRow(Icons.CircleX, "Turn off sleep timer", destructive = true) {
                menus.dismiss()
                player.cancelSleepTimer()
                toast("Sleep timer off")
            }
        }
    }
}

/** Fetches an album's songs, then runs [action] with them. */
private fun AppController.withAlbumSongs(album: AlbumItem, action: (List<Song>) -> Unit) {
    scope.launch {
        runCatching { ytm.album(album.id).songs }
            .onSuccess { if (it.isNotEmpty()) action(it) }
            .onFailure { toast("Couldn't load ${album.title}") }
    }
}

fun AppController.showAlbumMenu(album: AlbumItem) {
    menus.show {
        val context = LocalContext.current
        val libraryState by library.state.collectAsState()
        val saved = libraryState.albums.any { it.id == album.id }
        MenuHeader(album.thumbnail, album.title, itemSubtitle(album))
        MenuTiles(
            Triple(Icons.ListStart, "Play next") { menus.dismiss(); withAlbumSongs(album) { playNext(it) } },
            Triple(Icons.ListEnd, "Add to queue") { menus.dismiss(); withAlbumSongs(album) { addToQueue(it) } },
            Triple(Icons.ListPlus, "Add to playlist") { menus.dismiss(); withAlbumSongs(album) { showAddToPlaylist(it) } },
        )
        MenuRow(Icons.PlayFilled, "Play") { menus.dismiss(); withAlbumSongs(album) { play(it, 0, album.title) } }
        MenuRow(Icons.Shuffle, "Shuffle") { menus.dismiss(); withAlbumSongs(album) { shuffle(it, album.title) } }
        MenuRow(if (saved) Icons.BookmarkCheck else Icons.Bookmark, if (saved) "Remove from library" else "Save to library") {
            menus.dismiss()
            library.setAlbumSaved(album, !saved)
            toast(if (saved) "Removed from library" else "Saved to library")
        }
        album.artists.firstOrNull { it.id != null }?.let { a -> MenuRow(Icons.User, "Go to artist") { menus.dismiss(); openArtist(a.id!!) } }
        MenuRow(Icons.Share, "Share") { menus.dismiss(); share(context, album.title, "https://music.youtube.com/browse/${album.id}") }
    }
}

fun AppController.showArtistMenu(artist: ArtistItem, channelId: String? = null) {
    menus.show {
        val context = LocalContext.current
        val libraryState by library.state.collectAsState()
        val following = libraryState.artists.any { it.id == artist.id }
        MenuHeader(artist.thumbnail, artist.title, artist.subtitle, round = true)
        MenuRow(Icons.Shuffle, "Shuffle") {
            menus.dismiss()
            scope.launch {
                runCatching { ytm.artist(artist.id) }.onSuccess { page ->
                    page.shuffle?.let { player.playWatch(it.videoId, it.playlistId, it.params, page.name) }
                }.onFailure { toast("Couldn't load ${artist.title}") }
            }
        }
        MenuRow(Icons.Radio, "Start radio") {
            menus.dismiss()
            scope.launch {
                runCatching { ytm.artist(artist.id) }.onSuccess { page ->
                    page.radio?.let { player.playWatch(it.videoId, it.playlistId, it.params, "${page.name} radio") }
                }.onFailure { toast("Couldn't load ${artist.title}") }
            }
        }
        MenuRow(if (following) Icons.UserCheck else Icons.UserPlus, if (following) "Unfollow" else "Follow") {
            menus.dismiss()
            library.setFollowing(artist, channelId, !following)
        }
        MenuRow(Icons.Share, "Share") { menus.dismiss(); share(context, artist.title, "https://music.youtube.com/channel/${artist.id}") }
    }
}

/** Every song of an online playlist, following its pages (up to 20). */
private suspend fun AppController.playlistSongs(id: String): List<Song> {
    val first = ytm.playlist(id)
    val songs = first.songs.toMutableList()
    var next = first.continuation
    var guard = 0
    while (next != null && guard++ < 20) {
        val more = ytm.playlistMore(next)
        songs += more.items.filterIsInstance<SongItem>().map { it.song }
        next = more.continuation.takeIf { more.items.isNotEmpty() }
    }
    return songs.distinctBy { it.videoId }
}

private fun AppController.withPlaylistSongs(id: String, title: String, action: (List<Song>) -> Unit) {
    scope.launch {
        runCatching { playlistSongs(id) }
            .onSuccess { if (it.isNotEmpty()) action(it) }.onFailure { toast("Couldn't load $title") }
    }
}

fun AppController.showPlaylistMenu(item: PlaylistItem, owned: Boolean = false, songs: List<Song>? = null) {
    // Opens at once; without [songs] the tiles load them in the background (with a spinner).
    menus.show {
        val context = LocalContext.current
        MenuHeader(item.thumbnail, item.title, item.subtitle)
        CollectionMenuTiles(
            title = item.title,
            onRadio = { player.playWatch(null, "RDAMPL${item.id.removePrefix("VL")}", null, "${item.title} radio") },
            preloaded = songs,
            loadSongs = { playlistSongs(item.id) },
        )
        MenuRow(Icons.PlayFilled, "Play") { menus.dismiss(); withPlaylistSongs(item.id, item.title) { play(it, 0, item.title) } }
        MenuRow(Icons.Shuffle, "Shuffle") { menus.dismiss(); withPlaylistSongs(item.id, item.title) { shuffle(it, item.title) } }
        MenuRow(Icons.ListStart, "Play next") { menus.dismiss(); withPlaylistSongs(item.id, item.title) { playNext(it) } }
        MenuRow(Icons.ListEnd, "Add to queue") { menus.dismiss(); withPlaylistSongs(item.id, item.title) { addToQueue(it) } }
        if (owned) {
            MenuRow(Icons.SquarePen, "Rename") {
                menus.dismiss()
                askText("Rename playlist", item.title) { name -> scope.launch { runCatching { library.renameAccountPlaylist(item.id, name) }.onFailure { toast("Couldn't rename") } } }
            }
            MenuRow(Icons.Trash, "Delete", destructive = true) {
                menus.dismiss()
                confirm("Delete playlist?", "\"${item.title}\" will be deleted from your YouTube Music account.", "Delete") {
                    scope.launch { runCatching { library.deleteAccountPlaylist(item.id) }.onFailure { toast("Couldn't delete") } }
                }
            }
        }
        MenuRow(Icons.Share, "Share") { menus.dismiss(); share(context, item.title, "https://music.youtube.com/playlist?list=${item.id}") }
    }
}

fun AppController.showLocalPlaylistMenu(playlist: Playlist, signedIn: Boolean) {
    menus.show {
        MenuHeader(playlist.songs.firstOrNull()?.artUrl(), playlist.name, "Playlist • ${playlist.songs.size} songs • On this phone")
        CollectionMenuTiles(
            title = playlist.name,
            onRadio = { playlist.songs.firstOrNull()?.let(player::startRadio) ?: toast("${playlist.name} is empty") },
            preloaded = playlist.songs,
            loadSongs = { playlist.songs },
        )
        MenuRow(Icons.PlayFilled, "Play") { menus.dismiss(); play(playlist.songs, 0, playlist.name) }
        MenuRow(Icons.Shuffle, "Shuffle") { menus.dismiss(); shuffle(playlist.songs, playlist.name) }
        MenuRow(Icons.ListStart, "Play next") { menus.dismiss(); playNext(playlist.songs) }
        MenuRow(Icons.ListEnd, "Add to queue") { menus.dismiss(); addToQueue(playlist.songs) }
        MenuRow(Icons.SquarePen, "Rename") {
            menus.dismiss()
            askText("Rename playlist", playlist.name) { library.renameLocal(playlist.id, it) }
        }
        if (signedIn) {
            MenuRow(Icons.CloudUpload, "Move to YouTube Music") {
                menus.dismiss()
                scope.launch {
                    val ok = runCatching { library.moveToAccount(playlist.id) }.getOrDefault(false)
                    toast(if (ok) "Moved to your YouTube Music account" else "Couldn't move the playlist")
                }
            }
        }
        MenuRow(Icons.Trash, "Delete", destructive = true) {
            menus.dismiss()
            confirm("Delete playlist?", "\"${playlist.name}\" will be deleted from this phone.", "Delete") {
                navigator.pop()
                library.deleteLocal(playlist.id)
            }
        }
    }
}

/** Picks one or more playlists (or makes a new one) and adds [songs] to all of them. */
fun AppController.showAddToPlaylist(songs: List<Song>) {
    val selected = androidx.compose.runtime.mutableStateListOf<PlaylistTarget>()
    val toggle: (PlaylistTarget) -> Unit = { t -> if (t in selected) selected.remove(t) else selected.add(t) }
    menus.show(
        footer = {
            val colors = LocalWaveColors.current
            val count = selected.size
            Text(
                if (count <= 1) "Add" else "Add to $count playlists",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                color = colors.onAccent,
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .padding(top = 10.dp)
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .background(colors.accent.copy(alpha = if (count > 0) 1f else 0.4f))
                    .clickable(enabled = count > 0) {
                        menus.dismiss()
                        addToPlaylists(selected.toList(), songs)
                    }
                    .padding(vertical = 14.dp),
            )
        },
    ) {
        val state by library.state.collectAsState()
        MenuLabel("Add ${if (songs.size == 1) "\"${songs[0].title}\"" else "${songs.size} songs"} to")
        MenuRow(Icons.Plus, "New playlist") {
            val also = selected.toList()
            menus.dismiss()
            askNewPlaylist { name, toAccount ->
                scope.launch {
                    val target = library.createPlaylist(name, songs, toAccount)
                    autoDownloadAdded(songs)
                    if (also.isEmpty()) toast("Added to ${target.name}") else addToPlaylists(also, songs, alreadyAdded = 1)
                }
            }
        }
        if (state.accountPlaylists.isNotEmpty()) {
            MenuLabel("YouTube Music")
            state.accountPlaylists.filter { it.id != "LM" && it.id != "SE" }.forEach { p ->
                val target = PlaylistTarget.Account(p.id, p.title)
                PickRow(p.thumbnail, p.title, p.subtitle, checked = target in selected) { toggle(target) }
            }
        }
        if (state.playlists.isNotEmpty()) {
            MenuLabel("On this phone")
            state.playlists.forEach { p ->
                val target = PlaylistTarget.Local(p.id, p.name)
                PickRow(p.songs.firstOrNull()?.artUrl(), p.name, "${p.songs.size} songs", checked = target in selected) { toggle(target) }
            }
        }
    }
}

/** Downloads songs just added to a playlist, when that's on in Options. */
private fun AppController.autoDownloadAdded(songs: List<Song>) {
    if (wave.settings.state.value.downloadOnPlaylistAdd) wave.downloads.download(songs)
}

/** Adds [songs] to every target, then shows one toast for all of them. */
private fun AppController.addToPlaylists(targets: List<PlaylistTarget>, songs: List<Song>, alreadyAdded: Int = 0) {
    scope.launch {
        val failed = targets.filter { t -> runCatching { library.addTo(t, songs) }.isFailure }
        if (failed.size < targets.size) autoDownloadAdded(songs)
        val added = targets.size - failed.size + alreadyAdded
        toast(
            when {
                failed.isEmpty() && added == 1 -> "Added to ${targets.single().name}"
                failed.isEmpty() -> "Added to $added playlists"
                added == 0 && failed.size == 1 -> "Couldn't add to ${failed[0].name}"
                added == 0 -> "Couldn't add to ${failed.size} playlists"
                else -> "Added to $added, couldn't add to ${failed.size}"
            },
        )
    }
}

@Composable
private fun PickRow(art: String?, title: String, subtitle: String, checked: Boolean = false, onClick: () -> Unit) {
    val colors = LocalWaveColors.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(art, Modifier.size(44.dp), RoundedCornerShape(8.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, fontSize = 12.sp, color = colors.contentDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(if (checked) colors.accent else controlTint()),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) WaveIcon(Icons.Check, size = 15.dp, tint = colors.onAccent)
        }
    }
}
