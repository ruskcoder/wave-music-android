package com.ruskcoder.wavemusic.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.repeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import com.ruskcoder.wavemusic.data.ArtistRef
import kotlin.math.ceil
import kotlinx.coroutines.withContext

/** One artist's name inside the artist line. */
internal class ArtistSpan(val range: IntRange, val artist: ArtistRef)

/**
 * Where each artist's name sits in [text]. Names in [artists] keep their page's id; any other name
 * in the line (a Spotify spelling, an artist YouTube didn't link) gets a ref with no id.
 */
internal fun artistSpans(text: String, artists: List<ArtistRef>): List<ArtistSpan> {
    val found = mutableListOf<ArtistSpan>()
    // Longest first, so a name that's part of another ("Ye", "Ye Ali") can't claim its place.
    artists.filter { it.name.isNotBlank() }.sortedByDescending { it.name.length }.forEach { artist ->
        val name = artist.name.trim()
        var at = text.indexOf(name, ignoreCase = true)
        while (at >= 0) {
            val end = at + name.length
            val whole = text.getOrNull(at - 1)?.isLetterOrDigit() != true && text.getOrNull(end)?.isLetterOrDigit() != true
            if (whole && found.none { at <= it.range.last && end > it.range.first }) {
                found += ArtistSpan(at until end, artist)
                break
            }
            at = text.indexOf(name, at + 1, ignoreCase = true)
        }
    }
    val known = found.toList()
    // What's between the names found: more names, split at commas.
    var start = 0
    while (start < text.length) {
        val inside = known.firstOrNull { start in it.range }
        if (inside != null) {
            start = inside.range.last + 1
            continue
        }
        var end = start
        while (end < text.length && text[end] != ',' && known.none { end in it.range }) end++
        var from = start
        var to = end
        // Separators beside a name already found ("A & B") aren't part of the next one.
        while (from < to && !text[from].isNamePart()) from++
        while (to > from && text[to - 1].isWhitespace()) to--
        if (known.isNotEmpty() && to < text.length) while (to > from && !text[to - 1].isNamePart()) to--
        val name = text.substring(from, to)
        if (name.isNotEmpty() && name.lowercase() !in JOINERS) found += ArtistSpan(from until to, ArtistRef(null, name))
        start = maxOf(end, start) + if (end < text.length && text[end] == ',') 1 else 0
    }
    // One artist spelled another way than its link: still that link.
    if (known.isEmpty() && found.size == 1 && artists.size == 1) return listOf(ArtistSpan(found[0].range, artists[0]))
    return found.sortedBy { it.range.first }
}

private val JOINERS = setOf("and", "x", "feat", "feat.", "ft", "ft.", "with")

private fun Char.isNamePart() = !isWhitespace() && this !in "&,•·"

/**
 * The player's artist line, each name its own link. Too long for its place it scrolls like
 * `basicMarquee` (same speed and pauses, so it keeps step with the title); that one hides how far
 * it has scrolled, which a tap needs to find the name under it. [onArtist] null: not tappable.
 */
@Composable
internal fun ArtistLine(
    text: String,
    artists: List<ArtistRef>,
    style: TextStyle,
    color: Color,
    scrolls: Boolean,
    onArtist: ((ArtistRef) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val spans = remember(text, artists) { artistSpans(text, artists) }
    val currentSpans by rememberUpdatedState(spans)
    val open by rememberUpdatedState(onArtist)
    var laidOut by remember { mutableStateOf<TextLayoutResult?>(null) }
    val offset = remember { Animatable(0f) }
    var contentWidth by remember { mutableIntStateOf(0) }
    var width by remember { mutableIntStateOf(0) }
    // One full scroll: the text and the gap before it comes round again.
    val lap = if (scrolls && contentWidth > width) contentWidth + width / 3 else 0
    val currentLap by rememberUpdatedState(lap)
    val pxPerMs = with(LocalDensity.current) { 30.dp.toPx() } / 1000f
    LaunchedEffect(lap, pxPerMs) {
        offset.snapTo(0f)
        if (lap == 0) return@LaunchedEffect
        // Scrolls with animations turned off too, as basicMarquee does: it's how the line is read.
        withContext(FullSpeed) {
            offset.animateTo(
                lap.toFloat(),
                repeatable(
                    iterations = 3,
                    animation = tween(ceil(lap / pxPerMs).toInt(), delayMillis = 1_200, easing = LinearEasing),
                    initialStartOffset = StartOffset(0),
                ),
            )
        }
        offset.snapTo(0f)
    }

    val taps = if (onArtist == null) {
        Modifier
    } else {
        Modifier
            .semantics {
                customActions = spans.map { s -> CustomAccessibilityAction("Go to ${s.artist.name}") { open?.invoke(s.artist); true } }
            }
            .pointerInput(Unit) {
                detectTapGestures { tap ->
                    val layout = laidOut ?: return@detectTapGestures
                    var x = tap.x + offset.value
                    // Past the middle of the gap it's the copy coming round.
                    if (currentLap > 0 && x > (contentWidth + currentLap) / 2f) x -= currentLap
                    val at = layout.getOffsetForPosition(Offset(x, tap.y))
                    // On a comma or space, the nearest name.
                    currentSpans.minByOrNull { maxOf(it.range.first - at, at - it.range.last, 0) }?.let { open?.invoke(it.artist) }
                }
            }
    }
    val scroll = if (!scrolls) {
        Modifier
    } else {
        Modifier
            .drawWithContent {
                clipRect {
                    val x = offset.value
                    translate(left = -x) { this@drawWithContent.drawContent() }
                    if (lap > 0 && x + size.width > lap) translate(left = lap - x) { this@drawWithContent.drawContent() }
                }
            }
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(maxWidth = Constraints.Infinity))
                contentWidth = placeable.width
                width = constraints.constrainWidth(placeable.width)
                layout(width, placeable.height) { placeable.place(0, 0) }
            }
    }
    Text(
        text = text,
        style = style,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { laidOut = it },
        modifier = modifier.then(taps).then(scroll),
    )
}

private object FullSpeed : MotionDurationScale {
    override val scaleFactor = 1f
}
