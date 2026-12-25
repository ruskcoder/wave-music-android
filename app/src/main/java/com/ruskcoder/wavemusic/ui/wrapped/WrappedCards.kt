package com.ruskcoder.wavemusic.ui.wrapped

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.ruskcoder.wavemusic.R
import com.ruskcoder.wavemusic.data.wrapped.TopArtist
import com.ruskcoder.wavemusic.data.wrapped.WrappedStats
import com.ruskcoder.wavemusic.ui.components.Icons
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.NumberFormat
import kotlin.math.abs
import kotlin.math.sin

private val CardW = 262.dp
private val CardH = 367.dp

/** The card's front: a big round corner at the top left, square enough elsewhere. */
private val CardShape = GenericShape { size, _ ->
    val r = size.width * 0.40f
    val c = size.width * 0.045f
    moveTo(0f, r)
    cubicTo(0f, r * 0.4f, r * 0.4f, 0f, r, 0f)
    lineTo(size.width - c, 0f)
    quadraticTo(size.width, 0f, size.width, c)
    lineTo(size.width, size.height - c)
    quadraticTo(size.width, size.height, size.width - c, size.height)
    lineTo(c, size.height)
    quadraticTo(0f, size.height, 0f, size.height - c)
    close()
}

/** The coloured edge down its right side, wider at the top like a folder's tab. */
private val TabShape = GenericShape { size, _ ->
    val c = size.width * 0.24f
    val inset = size.width * 0.34f
    val h = size.height
    moveTo(0f, 0f)
    lineTo(size.width - c, 0f)
    quadraticTo(size.width, 0f, size.width, c)
    lineTo(size.width, h - c)
    quadraticTo(size.width, h, size.width - c, h)
    lineTo(inset, h)
    lineTo(inset, h * 0.43f)
    cubicTo(inset, h * 0.40f, 0f, h * 0.38f, 0f, h * 0.35f)
    close()
}

private fun ordinal(n: Int) = when (n) { 1 -> "1ST"; 2 -> "2ND"; 3 -> "3RD"; else -> "${n}TH" }
private fun ink(rank: Int) = if (rank >= 4) Color(0xFFA5A0F8) else Color(0xFF8FBFFA)
private fun edge(rank: Int) = Brush.verticalGradient(if (rank >= 4) listOf(Color(0xFF6B58E0), Color(0xFF9F98F5), Color(0xFFBFF0FF)) else listOf(Color(0xFF85B4F5), Color(0xFFBFC8C4), Color(0xFFF7BF55)))

/** One artist's trading card. [lit] brings its face and words out of the dark. */
@Composable
private fun ArtistCard(p: PageScope, a: TopArtist, rank: Int, modifier: Modifier = Modifier, back: Boolean = false, lit: () -> Float = { 1f }) {
    val color = ink(rank)
    Box(modifier.size(CardW, CardH)) {
        Box(Modifier.fillMaxSize().padding(end = 4.dp).clip(CardShape).background(Color(0xFF101010)))
        if (!back) {
            Column(Modifier.graphicsLayer { alpha = lit() }.width(CardW - 48.dp).padding(start = 14.dp, top = 17.dp)) {
                Art(p.artistArt(a.name, a.songs), Modifier.size(180.dp).clip(CircleShape).border(2.dp, Color(0xFFC9C6C6), CircleShape))
                Box(Modifier.height(104.dp).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                    Text(a.name, color = color, style = face(if (a.name.length > 14) 40.sp else 48.sp, 700, 0.52f, 43.sp), maxLines = 2)
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(color.copy(alpha = 0.7f)))
                Row(Modifier.padding(top = 10.dp)) {
                    Stat("MINUTES", a.minutes, color, Modifier.width(88.dp))
                    Stat("PLAYS", a.plays, color, Modifier)
                }
            }
        } else {
            Column(Modifier.width(CardW - 48.dp).padding(start = 18.dp, top = 96.dp), Arrangement.spacedBy(12.dp)) {
                Head("Most played", color, size = 14.sp, align = TextAlign.Start)
                a.songs.take(CARD_SONGS).forEachIndexed { i, s ->
                    Row(Modifier.tap { p.audio.play(s) }, Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                        Art(s.thumbnailUrl, Modifier.size(40.dp), 120)
                        Text(s.title, color = color, style = face(19.sp, 600, 0.6f, 20.sp), maxLines = 2)
                    }
                }
            }
        }
        Box(Modifier.align(Alignment.CenterEnd).size(48.dp, CardH).clip(TabShape).background(Color(0xFF595959))) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = lit() }.background(edge(rank)))
            Mark(Color.Black, Color.White, Modifier.align(Alignment.TopCenter).padding(top = 13.dp).size(18.dp))
            Sideways("${p.stats.year}WRAPPED", 21f, 900, 0.58f, 125.dp, Modifier.align(Alignment.TopCenter).offset(y = 33.dp), true)
            Sideways("${ordinal(rank)} TOP ARTIST", 7.5f, 600, 1.1f, 110.dp, Modifier.align(Alignment.TopCenter).offset(x = 7.dp, y = 180.dp))
        }
    }
}

@Composable
private fun Stat(label: String, n: Int, color: Color, modifier: Modifier) = Column(modifier) {
    Text(label, color = color, style = face(8.sp, 800, 1.25f))
    Text(NumberFormat.getIntegerInstance().format(n), color = color, style = face(26.sp, 700, 0.52f))
}

/** Words running down an edge, [length] long. */
@Composable
private fun Sideways(text: String, size: Float, weight: Int, wide: Float, length: androidx.compose.ui.unit.Dp, modifier: Modifier, italic: Boolean = false) {
    Box(modifier.size(24.dp, length), contentAlignment = Alignment.Center) {
        Text(
            text, Modifier.requiredWidth(length).graphicsLayer { rotationZ = 90f }, color = Color.Black, textAlign = TextAlign.Center, maxLines = 1, softWrap = false,
            style = face(size.sp, weight, wide).let { if (italic) it.copy(fontStyle = FontStyle.Italic) else it },
        )
    }
}

/** Foil: slow bands of pastel sliding over white. */
@Composable
private fun Foil(clock: () -> Float, modifier: Modifier) = Canvas(modifier) {
    val t = clock()
    drawRect(Color(0xFFE9F3F3))
    val tints = listOf(Color(0xFF7FE9EC), Color(0xFFD9A2E6), Color(0xFFF4F1DA), Color(0xFF93DFF2), Color(0xFFE3B4EE))
    tints.forEachIndexed { i, c ->
        val x = size.width * (0.5f + 0.55f * sin(t * 0.35f + i * 1.9f))
        val y = size.height * (0.5f + 0.5f * sin(t * 0.27f + i * 2.7f))
        val r = size.width * 0.62f
        drawRect(Brush.radialGradient(listOf(c, c.copy(alpha = 0f)), Offset(x, y), r), blendMode = BlendMode.Multiply)
    }
    repeat(16) { i ->
        val x = size.width * ((i / 16f + t * 0.012f) % 1f)
        drawRect(Color.White.copy(alpha = 0.10f + 0.08f * sin(i * 2.3f)), Offset(x, 0f), Size(size.width * 0.02f, size.height))
    }
    // The crimped seams.
    val seam = size.width * 0.075f
    for (edge in listOf(0f, size.height - seam)) repeat(6) { l ->
        drawRect(if (l % 2 == 0) Color(0x30406080) else Color(0x50FFFFFF), Offset(0f, edge + seam * l / 6), Size(size.width, seam / 14))
    }
}

/** A foil pack to tear open, the cards inside from fifth to second, and the first by itself. */
@Composable
internal fun BoxScope.Pack(p: PageScope) {
    val scope = rememberCoroutineScope()
    val artists = p.stats.artists.take(5)
    var rippedAt by remember { mutableFloatStateOf(-1f) }
    var topAt by remember { mutableFloatStateOf(-1f) }
    var rank by remember { mutableIntStateOf(artists.size) }
    // How far a finger has pulled at the strip, 0 to 1.
    var pull by remember { mutableFloatStateOf(0f) }
    val again by remember { derivedStateOf { p.clock.value < rippedAt } }
    LaunchedEffect(again) { if (again) { rippedAt = -1f; topAt = -1f; rank = artists.size; pull = 0f } }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    fun rip() {
        if (rippedAt >= 0f) return
        rippedAt = p.clock.value
        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
        p.audio.crinkle()
        p.audio.play(artists.last().songs.first())
    }
    fun next() {
        rank--
        p.audio.play(artists[rank - 1].songs.first())
        if (rank == 1) topAt = p.clock.value
    }
    LaunchedEffect(topAt) {
        if (topAt < 0f) { p.look.k = 0f; return@LaunchedEffect }
        // The page floods with light as the last card spins, then falls dark for its reveal.
        snapshotFlow { p.clock.value - topAt }.collect { t ->
            p.look.k = InOut.transform((t / 0.9f).coerceIn(0f, 1f)) * (1 - InOut.transform(((t - 2f) / 0.6f).coerceIn(0f, 1f)))
            if (t > 5.4f) p.gate.value = true
        }
    }

    if (topAt >= 0f) return TopCard(p, artists[0], topAt)
    val opened = rippedAt >= 0f
    // Torn, held open a moment with light pouring out, then dropped from around the cards.
    fun since() = if (rippedAt < 0f) 0f else p.clock.value - rippedAt
    fun part(from: Float, over: Float) = ((since() - from) / over).coerceIn(0f, 1f)
    val shown by remember { derivedStateOf { since() > DROP } }
    val gone by remember { derivedStateOf { since() > DROP + 0.8f } }
    if (shown) {
        Head("#$rank", Violet, Modifier.align(Alignment.TopCenter).padding(top = 92.dp).rise(p, rippedAt + DROP + 0.55f), size = 25.sp, weight = 900)
        Box(
            Modifier.align(Alignment.Center).offset(y = 6.dp).graphicsLayer {
                // Comes up to size as the pack slides off it.
                val q = Out.transform(part(DROP, 0.7f))
                alpha = part(DROP, 0.12f)
                scaleX = lerp(0.9f, 1f, q)
                scaleY = scaleX
            },
        ) { Deck(p, artists, rank, ::next) }
        Words("Tap to flip\nSwipe right for next", Color.White, Modifier.align(Alignment.BottomCenter).padding(bottom = 64.dp).rise(p, rippedAt + DROP + 0.8f), size = 16.sp)
    }
    if (!gone) {
        if (opened) Beams({ p.clock.value }, Modifier.align(Alignment.Center).offset(y = (-262).dp).size(300.dp, 150.dp).graphicsLayer { alpha = Out.transform(part(0.08f, 0.4f)) * (1 - part(DROP + 0.1f, 0.4f)) })
        Box(
            Modifier.align(Alignment.Center).offset(y = (-8).dp).size(284.dp, 424.dp)
                .graphicsLayer { translationY = (1 - p.ease(0f, 1f)) * 160.dp.toPx() }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = { if (rippedAt < 0f) scope.launch { Animatable(pull).animateTo(0f, spring(dampingRatio = 0.6f)) { pull = value } } },
                    ) { change, dx ->
                        change.consume()
                        if (rippedAt < 0f) {
                            pull = (pull + abs(dx) / (size.width * 0.42f)).coerceAtMost(1f)
                            if (pull >= 1f) rip()
                        }
                    }
                }.tap { rip() },
        ) {
            Box(Modifier.fillMaxSize().padding(top = 22.dp).graphicsLayer {
                val q = Out.transform(part(0f, 0.55f))
                val fall = (since() - DROP).coerceAtLeast(0f)
                rotationZ = q * 2.2f + fall * 5f
                scaleX = 1 - 0.09f * q
                scaleY = scaleX
                translationY = (fall * fall * 2_600f + 30f * fall).dp.toPx()
            }.clipToBounds()) {
                Foil({ p.clock.value }, Modifier.fillMaxSize())
                Text("Your\nTop ${artists.size}\nArtists", Modifier.padding(start = 15.dp, top = 22.dp), color = Color.Black, style = face(114.sp, 800, 0.47f, 90.sp))
                Mark(Color.Black, Color(0xFFBFF0F2), Modifier.align(Alignment.TopEnd).padding(top = 24.dp, end = 3.dp).size(36.dp))
                Sideways("${p.stats.year}WRAPPED", 38f, 900, 0.58f, 228.dp, Modifier.align(Alignment.TopEnd).offset(x = (-6).dp, y = 62.dp), true)
                Text("TRADING CARD PACK", Modifier.align(Alignment.BottomStart).padding(start = 18.dp, bottom = 42.dp), color = Color.Black, style = face(12.sp, 900, 1.2f))
                Text("#1-${artists.size}", Modifier.align(Alignment.BottomEnd).padding(end = 7.dp, bottom = 42.dp), color = Color.Black, style = face(12.sp, 700, 1f))
            }
            // The strip peels from the right under a finger, springs off, drifts, then leaves.
            Box(Modifier.fillMaxWidth().height(23.dp).graphicsLayer {
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                val q = Out.transform(part(0f, 0.6f))
                val leave = (since() - DROP).coerceAtLeast(0f)
                rotationZ = -3f * pull * (1 - q) - 7f * q - 1.2f * since().coerceAtMost(DROP) - leave * 14f
                translationY = (-62f * q - 10f * since().coerceAtMost(DROP) - leave * leave * 1_500f - leave * 120f).dp.toPx()
            }.clipToBounds()) { Foil({ p.clock.value + 3f }, Modifier.fillMaxSize()) }
        }
        if (!opened) Words("Swipe to rip open\n*crinkle crinkle*", Color.White, Modifier.align(Alignment.BottomCenter).padding(bottom = 88.dp).rise(p, 1.4f), size = 16.sp)
    }
}

/** Seconds after the tear that the pack lets go of its cards. */
private const val DROP = 1.15f

/** Light fanning up out of the open pack. */
@Composable
private fun Beams(clock: () -> Float, modifier: Modifier) = Canvas(modifier.graphicsLayer {
    if (android.os.Build.VERSION.SDK_INT >= 31) renderEffect = androidx.compose.ui.graphics.BlurEffect(7.dp.toPx(), 7.dp.toPx(), androidx.compose.ui.graphics.TileMode.Decal)
}) {
    val t = clock()
    val rays = 15
    repeat(rays) { i ->
        val at = (i + 0.5f) / rays
        val flicker = 0.5f + 0.5f * sin(t * (1.3f + i % 4 * 0.45f) + i * 2.4f)
        val low = size.width * (0.10f + 0.80f * at)
        val high = size.width * (-0.02f + 1.04f * at) + sin(t * 0.7f + i) * 6.dp.toPx()
        val w = size.width / rays * (0.45f + 0.5f * flicker)
        val top = size.height * (0.38f - 0.38f * flicker)
        val ray = Path().apply {
            moveTo(low - w * 0.5f, size.height); lineTo(high - w, top); lineTo(high + w, top); lineTo(low + w * 0.5f, size.height); close()
        }
        drawPath(ray, Brush.verticalGradient(listOf(Violet.copy(alpha = 0f), Violet.copy(alpha = 0.30f + 0.35f * flicker)), top, size.height))
    }
}

/** The cards in a pile: the front one flips at a tap and goes with a swipe either way. */
@Composable
private fun Deck(p: PageScope, artists: List<TopArtist>, rank: Int, onNext: () -> Unit) {
    val scope = rememberCoroutineScope()
    val x = remember(rank) { Animatable(0f) }
    val turn = remember(rank) { Animatable(0f) }
    var flipped by remember(rank) { mutableStateOf(false) }
    Box(Modifier.size(CardW + 32.dp, CardH + 26.dp)) {
        for (below in (1 until rank)) {
            val depth = rank - below
            ArtistCard(
                p, artists[below - 1], below,
                Modifier.zIndex(-depth.toFloat()).graphicsLayer {
                    // Each moves up a place as the front one leaves.
                    val d = depth - (abs(x.value) / (size.width * 0.9f)).coerceIn(0f, 1f)
                    translationX = d * 8.dp.toPx()
                    translationY = d * 6.dp.toPx()
                },
                // The first stays dark until its own moment.
                lit = { if (below == 1) 0f else 1f },
            )
        }
        ArtistCard(
            p, artists[rank - 1], rank,
            Modifier.graphicsLayer {
                translationX = x.value
                rotationZ = x.value / size.width * 7f
                rotationY = turn.value
                cameraDistance = 14f * density
                if (turn.value > 90f) scaleX = -1f
            }.pointerInput(rank) {
                val w = size.width
                detectHorizontalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            if (abs(x.value) > w * 0.28f) {
                                x.animateTo(if (x.value > 0) w * 1.7f else -w * 1.7f, tween(260))
                                onNext()
                            } else {
                                x.animateTo(0f, spring(dampingRatio = 0.7f, stiffness = 380f))
                            }
                        }
                    },
                    onDragCancel = { scope.launch { x.animateTo(0f) } },
                ) { change, dx ->
                    change.consume()
                    scope.launch { x.snapTo(x.value + dx) }
                }
            }.tap {
                scope.launch {
                    val to = if (flipped) 0f else 180f
                    launch { turn.animateTo(to, tween(560, easing = InOut)) }
                    // Changes face edge on.
                    snapshotFlow { turn.value > 90f }.first { it == (to > 90f) }
                    flipped = to > 90f
                }
            },
            back = flipped,
        )
    }
}

@Composable
private fun BoxScope.TopCard(p: PageScope, a: TopArtist, at: Float) {
    ArtistCard(
        p, a, 1,
        Modifier.align(Alignment.Center).offset(y = 24.dp).graphicsLayer {
            val t = p.clock.value - at
            // Two and a half turns, growing towards the light and settling back.
            rotationY = (1 - Out.transform((t / 2.9f).coerceIn(0f, 1f))) * -720f
            val near = sin((t / 2.6f).coerceIn(0f, 1f) * 3.1416f)
            scaleX = 1 + 0.14f * near
            scaleY = scaleX
            cameraDistance = 12f * density
        },
        lit = { p.ease(at + 2.7f, 1.1f) },
    )
    Sparkles(p, at + 2.4f)
    Column(Modifier.align(Alignment.TopCenter).padding(top = 90.dp, start = 24.dp, end = 24.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Head("Your top artist", Violet, Modifier.rise(p, at + 2.9f))
        val share = a.minutes * 100 / p.stats.minutes.coerceAtLeast(1)
        Words("You spent **${NumberFormat.getIntegerInstance().format(a.minutes)}** minutes with them, **$share%** of all your listening.", Violet, Modifier.rise(p, at + 3.6f))
    }
}

/** Four-pointed stars drifting over the card, some small, a few large at its corners. */
@Composable
private fun BoxScope.Sparkles(p: PageScope, from: Float) = Canvas(Modifier.fillMaxSize()) {
    val t = p.clock.value - from
    if (t <= 0f) return@Canvas
    fun star(c: Offset, r: Float, a: Float) {
        val thin = r * 0.085f
        val path = Path().apply {
            moveTo(c.x, c.y - r)
            quadraticTo(c.x + thin, c.y - thin, c.x + r * 0.62f, c.y)
            quadraticTo(c.x + thin, c.y + thin, c.x, c.y + r)
            quadraticTo(c.x - thin, c.y + thin, c.x - r * 0.62f, c.y)
            quadraticTo(c.x - thin, c.y - thin, c.x, c.y - r)
        }
        drawPath(path, Brush.linearGradient(listOf(Color(0xFFFFD9A0), Color(0xFF5DB4F5), Color(0xFFE8FBFF), Color(0xFF3F8FE8)), c - Offset(r, r), c + Offset(r, r)), alpha = a)
    }
    repeat(30) { i ->
        val sx = ((i * 0.618f + 0.13f) % 1f) * size.width + sin(t * 0.5f + i) * 8.dp.toPx()
        val sy = (((i * 0.377f + 0.07f) % 1f) + t * 0.012f * (1 + i % 3)) % 1f * size.height
        val twinkle = 0.5f + 0.5f * sin(t * (1.6f + i % 4 * 0.5f) + i * 1.3f)
        star(Offset(sx, sy), (4 + i % 4 * 2).dp.toPx() * (0.6f + 0.4f * twinkle), (t / 0.6f).coerceIn(0f, 1f) * (0.35f + 0.65f * twinkle))
    }
    val mid = Offset(size.width / 2, size.height / 2 + 24.dp.toPx())
    listOf(Offset(66f, -166f), Offset(-128f, -26f), Offset(70f, 176f)).forEachIndexed { i, o ->
        val q = Out.transform(((t - 0.5f - i * 0.2f) / 0.8f).coerceIn(0f, 1f))
        star(mid + Offset(o.x.dp.toPx(), o.y.dp.toPx()), 38.dp.toPx() * q * (0.94f + 0.06f * sin(t * 2 + i)), q)
    }
}

// ---- All of them ---------------------------------------------------------------------------------------

@Composable
internal fun BoxScope.Artists(p: PageScope) {
    val artists = p.stats.artists.take(5)
    val pager = rememberPagerState { artists.size + 1 }
    LaunchedEffect(pager) {
        // Each card brings its artist's song with it.
        snapshotFlow { pager.settledPage }.collect { if (it > 0) p.audio.play(artists[it - 1].songs.first()) }
    }
    Head(if (pager.currentPage == 0) "Your top artists" else "#${pager.currentPage}", Violet, Modifier.align(Alignment.TopCenter).padding(top = 92.dp).rise(p, 0.2f), size = 23.sp)
    Column(Modifier.align(Alignment.Center).offset(y = 14.dp).rise(p, 0.4f, by = 70.dp), Arrangement.spacedBy(18.dp), Alignment.CenterHorizontally) {
        HorizontalPager(pager, Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 46.dp), pageSpacing = 14.dp, pageSize = PageSize.Fixed(CardW)) { i ->
            if (i > 0) {
                ArtistCard(p, artists[i - 1], i)
            } else {
                Box(Modifier.size(CardW, CardH).background(Brush.verticalGradient(0f to Color(0xFF4A37B4), 0.55f to Color(0xFF2B2452), 0.8f to Color(0xFF171717)))) {
                    val spots = listOf(Triple(14, 14, 124), Triple(146, 50, 98), Triple(18, 144, 74), Triple(100, 148, 60), Triple(172, 162, 54))
                    artists.forEachIndexed { n, a ->
                        val (x, y, d) = spots[n]
                        Art(p.artistArt(a.name, a.songs), Modifier.offset(x.dp, y.dp).size(d.dp).clip(CircleShape).border(1.5.dp, Color(0xFFD8D4E8), CircleShape), 300)
                    }
                    Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                        artists.forEachIndexed { n, a ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("${n + 1}", color = Violet, style = face(15.sp, 300))
                                Head(a.name, Violet, size = 16.sp, lines = 1)
                            }
                        }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(artists.size + 1) { i -> Box(Modifier.size(5.dp).clip(CircleShape).background(if (i == pager.currentPage) Color.White else Color(0x73FFFFFF))) }
        }
    }
}

// ---- The twin --------------------------------------------------------------------------------------------

/** Two smiling faces sharing headphones, in a ring of colour. */
@Composable
private fun TwinFace(modifier: Modifier) = Canvas(modifier) {
    val r = size.minDimension / 2
    val ring = Brush.sweepGradient(listOf(Color(0xFFFA5C45), Color(0xFF9987FF), Color(0xFF7FE0E8), Color(0xFFB9D94A), Color(0xFFFA5C45)), center)
    drawCircle(Ink, r)
    drawCircle(Brush.radialGradient(listOf(Color.Transparent, Color(0x99407524)), center, r), r)
    drawCircle(ring, r - r * 0.05f, style = androidx.compose.ui.graphics.drawscope.Stroke(r * 0.09f))
    val line = androidx.compose.ui.graphics.drawscope.Stroke(r * 0.045f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
    val skin = Color(0xFFF0C9BE)
    for (side in listOf(-1, 1)) {
        val c = center + Offset(side * r * 0.22f, r * 0.02f)
        val f = r * 0.36f
        drawCircle(skin, f, c, style = line)
        drawArc(skin, 200f, 140f, false, Offset(c.x - f * 1.2f, c.y - f * 1.3f), Size(f * 2.4f, f * 2.4f), style = line)
        drawRoundRect(skin, Offset(c.x + side * f * 1.02f - f * 0.15f, c.y - f * 0.35f), Size(f * 0.3f, f * 0.75f), androidx.compose.ui.geometry.CornerRadius(f * 0.15f))
        val m = c + Offset(side * f * 0.35f, 0f)
        drawCircle(skin, r * 0.035f, m + Offset(-f * 0.24f, -f * 0.15f))
        drawCircle(skin, r * 0.035f, m + Offset(f * 0.24f, -f * 0.15f))
        drawArc(skin, 20f, 140f, false, Rect(m + Offset(0f, f * 0.12f), f * 0.3f).topLeft, Size(f * 0.6f, f * 0.6f), style = line)
    }
}

@Composable
internal fun BoxScope.TwinPage(p: PageScope) {
    val t = p.stats.twin ?: return
    LaunchedEffect(p) { snapshotFlow { p.clock.value }.collect { p.look.k = LOW * InOut.transform(((it - 1.4f) / 1.5f).coerceIn(0f, 1f)) } }
    Column(Modifier.align(Alignment.TopCenter).padding(top = 90.dp, start = 24.dp, end = 24.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        TwinFace(Modifier.rise(p, 2.1f).size(110.dp))
        Spacer(Modifier.height(36.dp))
        Head("Your audio twin is", Lime, Modifier.rise(p, 2.4f), size = 19.sp, weight = 400)
        Spacer(Modifier.height(8.dp))
        Head(if (t.night) "You, after dark" else "You, in daylight", Lime, Modifier.rise(p, 2.55f))
        Spacer(Modifier.height(30.dp))
        listOf(
            ("Minutes" to NumberFormat.getIntegerInstance().format(t.minutes)) to ("Plays" to NumberFormat.getIntegerInstance().format(t.plays)),
            ("Usually listens" to hourName(t.usualHour)) to ("Top artist" to t.topArtist.name),
        ).forEachIndexed { i, (a, b) ->
            Row(Modifier.rise(p, 2.9f + i * 0.2f).fillMaxWidth().padding(bottom = 22.dp)) {
                for ((label, value) in listOf(a, b)) Column(Modifier.weight(1f).padding(horizontal = 6.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                    Words(label, Lime, size = 15.sp)
                    Head(value, Lime, size = 18.sp, lines = 2)
                }
            }
        }
    }
}

@Composable
internal fun BoxScope.Connected(p: PageScope) {
    val t = p.stats.twin ?: return
    Head("How you’re connected", Lime, Modifier.align(Alignment.TopCenter).padding(top = 80.dp, start = 60.dp, end = 60.dp).rise(p, 0.3f))
    Box(Modifier.align(Alignment.TopCenter).padding(top = 142.dp).size(270.dp, 250.dp)) {
        // The two of them start together and move apart, making room for what's between.
        fun apart() = p.ease(1.1f, 1.1f)
        Canvas(Modifier.fillMaxSize()) {
            val q = apart()
            val a = center + Offset(-52.dp.toPx(), -58.dp.toPx()) * lerp(0.45f, 1f, q)
            val b = center + Offset(52.dp.toPx(), 58.dp.toPx()) * lerp(0.45f, 1f, q)
            val seen = p.ease(0.5f)
            for (c in listOf(a, b, center)) drawCircle(Brush.radialGradient(listOf(if (c == center) Color(0xFFFA5C45) else Color(0xFF5E9A2C), Color.Transparent), c, 88.dp.toPx()), 88.dp.toPx(), c, alpha = 0.8f * seen)
        }
        val you = p.wave.account.info.value?.photo
        Box(Modifier.align(Alignment.Center).graphicsLayer {
            val q = lerp(0.45f, 1f, apart()); translationX = -52.dp.toPx() * q; translationY = -58.dp.toPx() * q; alpha = p.ease(0.5f)
        }.size(104.dp).clip(CircleShape).background(Color.Black).border(2.5.dp, Color(0xFF9987FF), CircleShape), contentAlignment = Alignment.Center) {
            if (you != null) Art(you, Modifier.fillMaxSize(), 300) else Head("You", Lime, size = 22.sp)
        }
        TwinFace(Modifier.align(Alignment.Center).graphicsLayer {
            val q = lerp(0.45f, 1f, apart()); translationX = 52.dp.toPx() * q; translationY = 58.dp.toPx() * q; alpha = p.ease(0.5f)
        }.size(104.dp))
        for ((side, a) in listOf(1 to t.yourArtist, -1 to t.topArtist)) {
            Art(p.artistArt(a.name, a.songs), Modifier.align(Alignment.Center).graphicsLayer {
                val q = p.ease(1.3f, 0.9f)
                translationX = side * 62.dp.toPx(); translationY = side * -58.dp.toPx()
                scaleX = q; scaleY = q; alpha = q
            }.size(88.dp), 300)
        }
    }
    val shared = when (t.sharedSongs) { 0 -> "You don’t share a single song. Uncanny."; 1 -> "And you share **one** song."; else -> "And you share **${t.sharedSongs}** songs. Uncanny." }
    Words(
        "You love **${t.yourArtist.name}**, they love **${t.topArtist.name}**. $shared", Lime,
        Modifier.align(Alignment.TopCenter).padding(top = 396.dp, start = 24.dp, end = 24.dp).rise(p, 2.2f),
    )
}

@Composable
internal fun BoxScope.TwinSong(p: PageScope) {
    val s = p.stats.twin?.song ?: return
    var liked by remember { mutableStateOf(p.wave.likes.isLiked(s.song.videoId)) }
    Column(Modifier.align(Alignment.TopCenter).padding(top = 84.dp, start = 24.dp, end = 24.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        Head("From your twin’s library", Lime, Modifier.rise(p, 0.3f).padding(horizontal = 24.dp))
        Spacer(Modifier.height(4.dp))
        Art(s.song.thumbnailUrl, Modifier.rise(p, 0.6f, by = 50.dp).size(184.dp))
        Spacer(Modifier.height(12.dp))
        Head(s.song.title, Lime, Modifier.rise(p, 1f), lines = 2)
        Words(s.song.artist, Lime, Modifier.rise(p, 1.15f), size = 15.sp, weight = 600, lines = 1)
        Words("They’ve played it ${times(s.plays)}. " + if (liked) "You already like it too." else "We think you might like it too.", Lime, Modifier.rise(p, 1.9f))
    }
    if (!liked) {
        Pill(
            "Add to Liked Songs", { liked = true; p.wave.likes.setLiked(s.song, true) },
            Modifier.align(Alignment.BottomCenter).padding(bottom = 28.dp).size(188.dp, 50.dp).unblur { p.ease(3.6f, 0.5f) },
        )
    }
}

// ---- The card to keep ----------------------------------------------------------------------------------------

@Composable
internal fun BoxScope.Summary(p: PageScope) {
    val s = p.stats
    val pager = rememberPagerState { 4 }
    val heats = remember { listOf(heatPicture(0.5f, false), heatPicture(-0.4f, true), heatPicture(1.4f, false), heatPicture(0.9f, true)) }
    Head("Your Year in Music", Salmon, Modifier.align(Alignment.TopCenter).padding(top = 80.dp).rise(p, 1f), size = 20.sp, weight = 500)
    HorizontalPager(
        pager, Modifier.align(Alignment.Center).offset(y = (-14).dp).fillMaxWidth().graphicsLayer {
            val q = p.ease(0.1f, 1.1f)
            translationX = (1 - q) * size.width
            alpha = q
        },
        contentPadding = PaddingValues(horizontal = 62.dp), pageSpacing = 18.dp,
    ) { i ->
        val color = if (i % 2 == 0) Salmon else Lime
        Column(Modifier.fillMaxWidth().background(Ink).border(1.dp, color.copy(alpha = 0.18f))) {
            Box(Modifier.fillMaxWidth().aspectRatio(1.06f), contentAlignment = Alignment.Center) {
                Image(heats[i], null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.72f to Color.Transparent, 1f to Ink)))
                val art = if (i < 2) s.artists.firstOrNull()?.let { p.artistArt(it.name, it.songs) } else s.songs[0].song.thumbnailUrl
                Art(art, Modifier.fillMaxSize(0.70f))
            }
            Column(Modifier.padding(horizontal = 14.dp).padding(top = 4.dp, bottom = 12.dp), Arrangement.spacedBy(14.dp)) {
                Row {
                    Column(Modifier.weight(1f)) { SummaryList("Top Artists", s.artists.take(5).map { it.name }, color) }
                    Column(Modifier.weight(1f)) { SummaryList("Top Songs", s.songs.take(5).map { it.song.title }, color) }
                }
                Row {
                    Figure("Minutes Listened", NumberFormat.getIntegerInstance().format(s.minutes), color, Modifier.weight(1f))
                    Figure("Top Album", s.albums.firstOrNull()?.name ?: s.songs[0].song.title, color, Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Mark(color, Ink, Modifier.size(18.dp))
                    Text("WAVE WRAPPED ${s.year}", color = color, style = face(9.sp, 700, 1.05f))
                }
            }
        }
    }
    Words("Swipe for more…", Color.White, Modifier.align(Alignment.BottomCenter).padding(bottom = 92.dp).rise(p, 1.4f), size = 14.sp, weight = 700, wide = 1.15f)
}

@Composable
private fun SummaryList(title: String, items: List<String>, color: Color) {
    Text(title, color = color, style = face(8.sp, 400))
    Spacer(Modifier.height(3.dp))
    items.forEachIndexed { i, t -> Text("${i + 1} $t", color = color, style = face(11.sp, 700, 0.88f, 14.sp), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
}

@Composable
private fun Figure(title: String, value: String, color: Color, modifier: Modifier) = Column(modifier) {
    Text(title, color = color, style = face(8.sp, 400))
    Text(value, color = color, style = face(18.sp, 800, 0.9f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
}
