package com.ruskcoder.wavemusic.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.ruskcoder.wavemusic.ui.components.IconCircle
import com.ruskcoder.wavemusic.ui.components.Icons
import com.ruskcoder.wavemusic.ui.components.PillButton
import com.ruskcoder.wavemusic.ui.components.controlTint
import com.ruskcoder.wavemusic.ui.components.WaveIcon
import com.ruskcoder.wavemusic.ui.components.skeleton
import androidx.compose.foundation.layout.size
import com.ruskcoder.wavemusic.ui.nav.LocalNavEntry
import com.ruskcoder.wavemusic.ui.theme.Lexend
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors

/**
 * Full-width artwork that fades into the frosted page, with the title, subtitle and details laid
 * over its lower edge (ArchiveTune's immersive media header, rebuilt in Wave's style).
 * [aspect] is height / width: 1 for album and playlist art, less for artist banners.
 */
@Composable
fun ImmersiveHeader(
    art: String?,
    title: String,
    subtitle: AnnotatedString?,
    metadata: String?,
    modifier: Modifier = Modifier,
    aspect: Float = 1f,
    maxHeight: Dp = 460.dp,
    onSubtitleClick: (() -> Unit)? = null,
    /** While true, blank lines show as skeleton bars so the header keeps its shape. */
    loading: Boolean = false,
    /** False drops the details line, for headers that should be just title and subtitle. */
    showMetadata: Boolean = true,
    /** Grey subtitle (playlists: song count and length) instead of the bold content colour. */
    subtitleDim: Boolean = false,
    /** Told the title's top edge, in px from the header's top (see [PageSearchScroll]). */
    onTitleTop: (Int) -> Unit = {},
    /** Drawn at the right end of the title block, e.g. the songs' sort button. */
    trailing: (@Composable () -> Unit)? = null,
    /** A small spinner after the subtitle: the saved copy shows while the fresh page loads. */
    refreshing: Boolean = false,
    /** Who made it, on its own line between the title and the subtitle. */
    byline: com.ruskcoder.wavemusic.data.innertube.Byline? = null,
) {
    val colors = LocalWaveColors.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val height = minOf(maxWidth * aspect, maxHeight)
        val density = LocalDensity.current
        val statusBarPx = WindowInsets.statusBars.getTop(density).toFloat()
        // Height of the text block, so the art can finish fading just as the text starts.
        var textPx by remember { mutableIntStateOf(0) }
        // Crossfades when the art changes (a playlist's preview thumbnail giving way to the
        // loaded one) instead of blanking while the new picture loads.
        com.ruskcoder.wavemusic.ui.components.CrossfadeImage(
            key = art,
            model = art,
            imageModifier = Modifier.fillMaxSize(),
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    val h = size.height
                    // A long, gentle fade into the page: it starts well above the title and is
                    // complete just under the last text line (the header's bottom edge).
                    val textTop = (h - textPx).coerceIn(0f, h)
                    val fadeStart = (textTop - 110.dp.toPx()).coerceAtLeast(h * 0.25f)
                    val span = h - fadeStart
                    // Eased (smoothstep) stops, so neither end of the fade shows a visible edge.
                    val stops = buildList {
                        add(0f to Color.Black)
                        for (i in 0..8) {
                            val t = i / 8f
                            val eased = t * t * (3f - 2f * t)
                            add((fadeStart + span * t) / h to Color.Black.copy(alpha = 1f - eased))
                        }
                    }.toTypedArray()
                    drawRect(Brush.verticalGradient(*stops), blendMode = BlendMode.DstIn)
                    // A scrim under the status bar and the page bar, so their white icons stay
                    // readable over bright art. It eases out a little below the bar.
                    val barBottom = statusBarPx + 64.dp.toPx()
                    val clear = barBottom + 36.dp.toPx()
                    drawRect(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.42f),
                            statusBarPx / clear to Color.Black.copy(alpha = 0.34f),
                            barBottom / clear to Color.Black.copy(alpha = 0.18f),
                            1f to Color.Transparent,
                            startY = 0f,
                            endY = clear,
                        ),
                    )
                },
        )
        Row(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .onSizeChanged {
                    textPx = it.height
                    onTitleTop((with(density) { height.toPx() } - it.height).toInt().coerceAtLeast(0))
                }
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
        Column(Modifier.weight(1f)) {
            // Each skeleton holds an invisible line of the same text style, so it's exactly as
            // tall as the text that replaces it and nothing moves when the page loads.
            val titleBlank = title.isBlank() && loading
            SkeletonOver(titleBlank, width = 200.dp, bar = 26.dp) {
                Text(
                    if (titleBlank) "Ag" else title,
                    fontFamily = Lexend,
                    fontWeight = FontWeight.Bold,
                    fontSize = 32.sp,
                    lineHeight = 34.sp,
                    style = TightText,
                    color = if (titleBlank) Color.Transparent else colors.content,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (byline != null) BylineRow(byline, Modifier.padding(top = 8.dp))
            if (subtitle != null && subtitle.isNotEmpty()) {
                val subtitleColor = when {
                    onSubtitleClick != null -> colors.accent
                    subtitleDim -> colors.contentDim
                    else -> colors.content
                }
                androidx.compose.foundation.layout.Row(Modifier.padding(top = 4.dp)) {
                    Text(
                        subtitle,
                        fontSize = 16.sp,
                        fontWeight = if (subtitleDim) FontWeight.Medium else FontWeight.SemiBold,
                        color = subtitleColor,
                        lineHeight = 18.sp,
                        style = TightText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .alignBy(androidx.compose.ui.layout.LastBaseline)
                            .then(if (onSubtitleClick != null) Modifier.clickableNoRipple(onSubtitleClick) else Modifier),
                    )
                    // After the song count, in its colour and size, sitting on its baseline
                    // (in line with the letters): the saved copy shows while the fresh one loads.
                    androidx.compose.animation.AnimatedVisibility(
                        visible = refreshing,
                        enter = androidx.compose.animation.fadeIn(),
                        exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(400)),
                        modifier = Modifier.alignBy { it.measuredHeight },
                    ) {
                        val spinner = with(LocalDensity.current) { 13.sp.toDp() }
                        androidx.compose.material3.CircularProgressIndicator(
                            modifier = Modifier.padding(start = 7.dp).size(spinner),
                            color = subtitleColor,
                            strokeWidth = 1.75.dp,
                            trackColor = Color.Transparent,
                        )
                    }
                }
            }
            if ((subtitle == null || subtitle.isEmpty()) && loading) {
                SkeletonOver(true, width = 120.dp, bar = 13.dp, modifier = Modifier.padding(top = 4.dp)) {
                    Text("Ag", fontSize = 16.sp, lineHeight = 18.sp, style = TightText, color = Color.Transparent, maxLines = 1)
                }
            }
            if (showMetadata) {
                if (!metadata.isNullOrBlank()) {
                    Text(metadata, fontSize = 13.sp, color = colors.contentDim, modifier = Modifier.padding(top = 2.dp), maxLines = 1)
                } else if (loading) {
                    SkeletonOver(true, width = 150.dp, bar = 11.dp, modifier = Modifier.padding(top = 2.dp)) {
                        Text("Ag", fontSize = 13.sp, color = Color.Transparent, maxLines = 1)
                    }
                }
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
        }
    }
}

/** Who made a playlist: their pictures, overlapping, then their name. */
@Composable
fun BylineRow(byline: com.ruskcoder.wavemusic.data.innertube.Byline, modifier: Modifier = Modifier) {
    val colors = LocalWaveColors.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        // Overlapping pictures. Some come without a scheme ("//yt3…"), which can't load as they are.
        val photos = byline.photos.take(3).map { url -> url?.let { if (it.startsWith("//")) "https:$it" else it } }
        if (photos.isNotEmpty()) Box(Modifier.width(26.dp + 18.dp * (photos.size - 1))) {
        photos.forEachIndexed { i, photo ->
            Box(
                Modifier
                    .offset(x = 18.dp * i)
                    .size(26.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(controlTint()),
                contentAlignment = Alignment.Center,
            ) {
                // The person icon sits underneath, so it shows if the picture is missing or fails.
                com.ruskcoder.wavemusic.ui.components.WaveIcon(Icons.User, size = 14.dp, tint = colors.contentDim)
                if (photo != null) {
                    coil.compose.AsyncImage(photo, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
        }
        }
        if (photos.isNotEmpty()) Spacer(Modifier.width(8.dp))
        Text(byline.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Puts a sort button in the page bar, left of the search button, while this page shows. */
@Composable
fun BarSort(order: com.ruskcoder.wavemusic.data.SortOrder, show: Boolean = true, onChange: (com.ruskcoder.wavemusic.data.SortOrder) -> Unit) {
    val entry = LocalNavEntry.current ?: return
    SideEffect { entry.sort = if (show) ({ SortButton(order, inBar = true, onChange = onChange) }) else null }
    DisposableEffect(entry) { onDispose { entry.sort = null } }
}

@Composable
fun SortButton(order: com.ruskcoder.wavemusic.data.SortOrder, inBar: Boolean = false, onChange: (com.ruskcoder.wavemusic.data.SortOrder) -> Unit) {
    val colors = LocalWaveColors.current
    val app = com.ruskcoder.wavemusic.ui.nav.LocalApp.current
    var bounds by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    IconCircle(
        if (order.descending) Icons.SortDescending else Icons.SortAscending,
        onClick = {
            app.menus.showPopup(bounds) {
                com.ruskcoder.wavemusic.ui.menus.PopupLabel("Sort by")
                com.ruskcoder.wavemusic.data.SongSort.entries.forEach { sort ->
                    com.ruskcoder.wavemusic.ui.menus.PopupItem(sort.label, checked = order.sort == sort) {
                        // Dates read newest first by default; names and artists A to Z.
                        val descending = if (order.sort == sort) order.descending else sort == com.ruskcoder.wavemusic.data.SongSort.DateAdded
                        onChange(com.ruskcoder.wavemusic.data.SortOrder(sort, descending))
                        app.menus.dismissPopup()
                    }
                }
                com.ruskcoder.wavemusic.ui.menus.PopupDivider()
                val (upLabel, downLabel) = if (order.sort == com.ruskcoder.wavemusic.data.SongSort.DateAdded) "Oldest first" to "Newest first" else "A to Z" to "Z to A"
                listOf(false to upLabel, true to downLabel).forEach { (descending, label) ->
                    com.ruskcoder.wavemusic.ui.menus.PopupItem(
                        label,
                        checked = order.descending == descending,
                        icon = if (descending) Icons.SortDescending else Icons.SortAscending,
                    ) {
                        onChange(order.copy(descending = descending))
                        app.menus.dismissPopup()
                    }
                }
            }
        },
        tint = colors.content,
        size = 44.dp,
        iconSize = 20.dp,
        background = if (inBar) Color.Transparent else controlTint(),
        modifier = Modifier.onGloballyPositioned { bounds = it.boundsInRoot() },
    )
}

/**
 * The sort a song list uses, saved per list ([key]) between launches. [default] applies until the
 * user picks one.
 */
@Composable
fun rememberSort(key: String, default: com.ruskcoder.wavemusic.data.SortOrder): androidx.compose.runtime.MutableState<com.ruskcoder.wavemusic.data.SortOrder> {
    val app = com.ruskcoder.wavemusic.ui.nav.LocalApp.current
    val state = androidx.compose.runtime.remember(key) { androidx.compose.runtime.mutableStateOf(app.wave.sorts.get(key, default)) }
    return object : androidx.compose.runtime.MutableState<com.ruskcoder.wavemusic.data.SortOrder> by state {
        override var value: com.ruskcoder.wavemusic.data.SortOrder
            get() = state.value
            set(v) {
                state.value = v
                app.wave.sorts.set(key, v)
            }
    }
}

/**
 * Play (accent), Shuffle, then round actions on the right: save/follow and more. The buttons are
 * always laid out; with no action yet (still loading) they show disabled, so the page doesn't
 * jump when it loads. The right inset matches the Play button's left one.
 */
@Composable
fun HeaderActions(
    onPlay: (() -> Unit)?,
    onShuffle: (() -> Unit)?,
    modifier: Modifier = Modifier,
    playLabel: String = "Play",
    playIcon: Int = Icons.PlayFilled,
    hasShuffle: Boolean = true,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PillButton(playLabel, playIcon, onPlay ?: {}, primary = true, enabled = onPlay != null)
        if (hasShuffle) PillButton("Shuffle", Icons.Shuffle, onShuffle ?: {}, enabled = onShuffle != null)
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

@Composable
fun RoundAction(
    icon: Int,
    onClick: () -> Unit,
    tint: Color = LocalWaveColors.current.content,
    enabled: Boolean = true,
    busy: Boolean = false,
    size: Dp = 44.dp,
    iconSize: Dp = 20.dp,
) {
    // While [busy] the icon shrinks and a spinner turns around it.
    val shownIconSize by androidx.compose.animation.core.animateDpAsState(if (busy) iconSize * 0.65f else iconSize, label = "busyIcon")
    Box(contentAlignment = Alignment.Center) {
        IconCircle(icon, onClick = onClick, tint = tint, size = size, iconSize = shownIconSize, background = controlTint(), enabled = enabled && !busy)
        androidx.compose.animation.AnimatedVisibility(
            visible = busy,
            enter = androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.fadeOut(),
        ) {
            androidx.compose.material3.CircularProgressIndicator(
                modifier = Modifier.size(30.dp),
                color = tint,
                strokeWidth = 2.dp,
                trackColor = Color.Transparent,
            )
        }
    }
}

/**
 * Hooks a page with a header image into the shell's bar: the bar is clear over the header and
 * turns to glass (with the title) as the header scrolls away.
 */
@Composable
fun BindBar(title: String, listState: LazyListState?, onMore: (() -> Unit)?, fadeDistance: Dp = 220.dp) {
    val entry = LocalNavEntry.current ?: return
    val px = with(LocalDensity.current) { fadeDistance.toPx() }
    SideEffect {
        entry.title = title
        entry.onMore = onMore
        // No header: the shell fades the bar in from the page's own scroll.
        entry.autoBar = listState == null
    }
    if (listState == null) return
    LaunchedEffect(listState, px) {
        snapshotFlow {
            if (listState.firstVisibleItemIndex > 0) 1f else (listState.firstVisibleItemScrollOffset / px).coerceIn(0f, 1f)
        }.collect { entry.barSolid = it }
    }
    DisposableEffect(Unit) { onDispose { entry.onMore = null } }
}

@Composable
private fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier =
    clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)

/** [content] (an invisible stand-in line) with, when [show], a skeleton bar centred on it. */
@Composable
private fun SkeletonOver(show: Boolean, width: Dp, bar: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier, contentAlignment = Alignment.CenterStart) {
        content()
        if (show) Box(Modifier.size(width = width, height = bar).skeleton())
    }
}

/** Drops the font's extra leading above the first line and below the last, for tight stacks. */
private val TightText = TextStyle(fontFamily = com.ruskcoder.wavemusic.ui.theme.Lexend, 
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
)

/**
 * Gives the page a search button in its bar and returns what's typed there, trimmed ("" when
 * not searching). Pages filter their songs with [matchesQuery].
 */
@Composable
fun rememberPageSearch(): String {
    val entry = LocalNavEntry.current
    SideEffect { entry?.searchable = true }
    return entry?.query?.trim().orEmpty()
}

/**
 * Scroll rules while a page's search is open, for a list whose first item is an
 * [ImmersiveHeader]: opening the search scrolls the banner away until the title sits just under
 * the bar (it can still be scrolled back up). A spacer at the end ([searchFill]) grows
 * as needed so even a few results (or none) can still scroll that far.
 */
@androidx.compose.runtime.Stable
class PageSearchScroll internal constructor(private val listState: LazyListState, private val anchorPx: Int) {
    var searching by androidx.compose.runtime.mutableStateOf(false)
        internal set
    /** The header title's top edge from the header's top; set from [ImmersiveHeader]'s onTitleTop. */
    var titleTop by mutableIntStateOf(0)
    internal var gapPx by mutableIntStateOf(0)

    /** The header scroll offset that puts the title just under the bar. */
    internal val anchorOffset: Int get() = (titleTop - anchorPx).coerceAtLeast(0)

    internal val connection = object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
        override fun onPreScroll(
            available: androidx.compose.ui.geometry.Offset,
            source: androidx.compose.ui.input.nestedscroll.NestedScrollSource,
        ): androidx.compose.ui.geometry.Offset {
            // The list is left free: opening the search scrolls to the anchor, but the user can
            // still pull the banner back into view.
            return androidx.compose.ui.geometry.Offset.Zero
        }
    }

    internal suspend fun toAnchor(animate: Boolean) {
        if (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset >= anchorOffset) return
        if (animate) listState.animateScrollToItem(0, anchorOffset) else listState.scrollToItem(0, anchorOffset)
    }
}

private const val SearchFillKey = "searchfill"

@Composable
fun rememberPageSearchScroll(listState: LazyListState): PageSearchScroll {
    val entry = LocalNavEntry.current
    val density = LocalDensity.current
    // The page bar: the status bar plus its 64dp row, and a little air under it.
    val anchorPx = WindowInsets.statusBars.getTop(density) + with(density) { (64.dp + 8.dp).roundToPx() }
    val search = remember(listState, anchorPx) { PageSearchScroll(listState, anchorPx) }
    val searching = entry?.query != null
    SideEffect { search.searching = searching }
    LaunchedEffect(searching) {
        if (!searching) {
            search.gapPx = 0
            return@LaunchedEffect
        }
        search.toAnchor(animate = true)
        // Grow the end spacer whenever the results get too short to reach the anchor, then
        // re-anchor if the list had to settle back. It only grows during a search, so narrowing
        // the results doesn't pull the banner back in.
        snapshotFlow { listState.layoutInfo }.collect { info ->
            val header = info.visibleItemsInfo.firstOrNull { it.index == 0 } ?: return@collect
            val fill = info.visibleItemsInfo.firstOrNull { it.key == SearchFillKey } ?: return@collect
            val need = info.viewportSize.height - info.afterContentPadding - fill.offset + header.offset + search.anchorOffset
            if (need > search.gapPx) {
                search.gapPx = need
                if (!listState.isScrollInProgress) {
                    androidx.compose.runtime.withFrameNanos { }
                    search.toAnchor(animate = false)
                }
            }
        }
    }
    return search
}

/** Apply to the page's LazyColumn so it can't be pulled above the anchor while searching. */
fun Modifier.pageSearchScroll(search: PageSearchScroll): Modifier =
    this.then(Modifier.nestedScroll(search.connection))

/** The end spacer that lets short results still scroll the banner away; add it last. */
fun androidx.compose.foundation.lazy.LazyListScope.searchFill(search: PageSearchScroll) {
    if (!search.searching) return
    item(key = SearchFillKey) {
        val h = with(LocalDensity.current) { search.gapPx.toDp() }
        Spacer(Modifier.height(h))
    }
}

/** Whether the song's title or any of its artists contain [query] (always true when blank). */
fun com.ruskcoder.wavemusic.data.Song.matchesQuery(query: String): Boolean =
    query.isEmpty() || title.contains(query, ignoreCase = true) || artist.contains(query, ignoreCase = true) ||
        artists.any { it.name.contains(query, ignoreCase = true) }

/** Horizontal spacer used between carousel items. */
val CarouselGap = 4.dp
val CarouselPadding = 14.dp


/**
 * Puts [selection] in the page's bar while it's on: the count, a checkbox picking all of
 * [allKeys], and [onMore] for the picked songs. Picks of rows that went away drop out.
 */
@Composable
fun BindSelectionBar(selection: com.ruskcoder.wavemusic.ui.components.Selection, allKeys: List<Any>, onMore: () -> Unit) {
    val entry = LocalNavEntry.current ?: return
    LaunchedEffect(allKeys) { selection.retain(allKeys) }
    // Read here, not only in the SideEffect (whose reads don't recompose), so the bar follows.
    val active = selection.active
    val keys = selection.keys
    SideEffect {
        entry.selection = if (active) {
            com.ruskcoder.wavemusic.ui.nav.SelectionBar(
                count = keys.size,
                allPicked = allKeys.isNotEmpty() && keys.containsAll(allKeys),
                onToggleAll = { selection.toggleAll(allKeys) },
                onMore = onMore,
                onExit = selection::exit,
            )
        } else {
            null
        }
    }
    DisposableEffect(Unit) { onDispose { entry.selection = null } }
}
