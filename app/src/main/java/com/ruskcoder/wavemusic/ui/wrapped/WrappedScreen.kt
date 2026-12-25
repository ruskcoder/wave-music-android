package com.ruskcoder.wavemusic.ui.wrapped

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.ruskcoder.wavemusic.R
import com.ruskcoder.wavemusic.WaveApp
import com.ruskcoder.wavemusic.data.Song
import com.ruskcoder.wavemusic.ui.components.Icons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.floor
import kotlin.math.sin

/** Seconds a background takes to bloom out of the dark. */
private const val PAGE_FADE = 0.9f

@Composable
fun WrappedScreen(wave: WaveApp, state: WrappedState, audio: WrappedAudio, onClose: () -> Unit, onShare: (Bitmap, () -> Unit) -> Unit) {
    val context = LocalContext.current
    val pages = remember(state) { if (state is WrappedState.Ready) wrappedPages(state.stats, state.extras) else listOf(openingPage(state)) }
    // How long "Buckle up" has been on screen while the year loads: the first page takes over from
    // there, words already in place, rather than saying it again.
    val waited = remember { mutableFloatStateOf(0f) }
    val settled = remember(pages) { waited.floatValue.coerceAtMost(1f) }
    val ahead = remember(pages) { waited.floatValue - settled }
    val clocks = remember(pages) { pages.indices.map { mutableFloatStateOf(if (it == 0) settled else 0f) } }
    val gates = remember(pages) { pages.map { mutableStateOf(if (it.waits) false else null as Boolean?) } }
    val looks = remember(pages) { pages.map { Look(it.scene, it.k) } }
    val pager = rememberPagerState { pages.size }
    val ui = rememberCoroutineScope()
    val backdrop = remember { WrappedBackdrop(context) }
    val picture = rememberGraphicsLayer()
    var sharing by remember { mutableStateOf(false) }

    // One clock drives everything: the page's own time, and the frame handed to the backdrop.
    LaunchedEffect(pages) {
        var last = withFrameNanos { it }
        var shown = -1
        while (true) {
            withFrameNanos { now ->
                val step = ((now - last) / 1e9f).coerceAtMost(0.1f)
                last = now
                val at = pager.currentPage.coerceIn(pages.indices)
                if (at != shown) {
                    // Coming back to a page tells it again from the start.
                    if (shown >= 0) clocks[at].floatValue = 0f
                    looks[at].reset(pages[at])
                    if (pages[at].waits) gates[at].value = false
                    shown = at
                }
                clocks[at].floatValue += step
                if (state is WrappedState.Loading) waited.floatValue = clocks[at].floatValue
                val pos = (pager.currentPage + pager.currentPageOffsetFraction).coerceIn(0f, pages.lastIndex.toFloat())
                val a = floor(pos).toInt()
                val b = (a + 1).coerceAtMost(pages.lastIndex)
                fun reveal(i: Int) = ((clocks[i].floatValue - looks[i].from) / PAGE_FADE).coerceIn(0f, 1f)
                backdrop.frame = BackdropFrame(
                    pos - a,
                    looks[a].scene, clocks[a].floatValue + (if (a == 0) ahead else 0f), looks[a].k, reveal(a),
                    looks[b].scene, clocks[b].floatValue, looks[b].k, reveal(b),
                )
            }
        }
    }
    LaunchedEffect(pages, pager.currentPage) {
        val p = pages[pager.currentPage.coerceIn(pages.indices)]
        if (p.song != null) audio.play(p.song) else if (!p.keepsSong) audio.playTheme()
        // What this page can switch to, and what the next few will open with.
        audio.prepare(p.songs + (1..3).mapNotNull { pages.getOrNull(pager.currentPage + it)?.song })
    }

    Box(
        Modifier.fillMaxSize().background(Color(0xFF111111)).systemBarsPadding().clipToBounds(),
    ) {
        AndroidView({ backdrop }, Modifier.fillMaxSize())
        // Everything a shared picture has besides the backdrop, kept so one can be made without the
        // buttons having to leave the screen.
        Box(Modifier.fillMaxSize().drawWithContent {
            picture.record { this@drawWithContent.drawContent() }
            drawLayer(picture)
        }) {
        VerticalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { pages.getOrNull(it)?.key ?: it }) { i ->
            val page = pages.getOrNull(i) ?: return@VerticalPager
            Box(Modifier.fillMaxSize().clipToBounds()) {
                val ready = state as? WrappedState.Ready
                if (ready == null) {
                    page.plain?.invoke(this, clocks[i])
                } else {
                    val scope = remember(pages) {
                        PageScope(wave, ready.stats, ready.extras, audio, looks[i], clocks[i], gates[i]) { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
                    }
                    page.content(this, scope)
                }
            }
        }
        Box(Modifier.align(Alignment.TopCenter).padding(vertical = 4.dp).height(48.dp), contentAlignment = Alignment.Center) { Chip(audio.song) }
        }
        run {
            val i = pager.currentPage.coerceIn(pages.indices)
            key(pages, i) {
                Foot(
                    pages[i], { clocks[i].floatValue }, gates[i].value, i < pages.lastIndex, sharing,
                    onNext = { ui.launch { pager.animateScrollToPage(i + 1, animationSpec = tween(650, easing = InOut)) } },
                    onShare = {
                        if (!sharing) {
                            sharing = true
                            ui.launch {
                                try {
                                    val behind = backdrop.bitmap
                                    val front = picture.toImageBitmap().asAndroidBitmap()
                                    val whole = withContext(Dispatchers.Default) {
                                        val out = Bitmap.createBitmap(front.width, front.height, Bitmap.Config.ARGB_8888)
                                        val canvas = android.graphics.Canvas(out)
                                        canvas.drawColor(0xFF1D1D1D.toInt())
                                        if (behind != null) canvas.drawBitmap(behind, null, android.graphics.Rect(0, 0, out.width, out.height), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                                        canvas.drawBitmap(front.copy(Bitmap.Config.ARGB_8888, false), 0f, 0f, null)
                                        out
                                    }
                                    onShare(whole) { sharing = false }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    android.util.Log.w("WaveWrapped", "Couldn't make the picture", e)
                                    Toast.makeText(context, "Couldn't make the picture", Toast.LENGTH_SHORT).show()
                                    sharing = false
                                }
                            }
                        }
                    },
                )
            }
        }
        Bar(audio, onClose)
    }
}

/** The way out, and the sound; what's playing sits between them. */
@Composable
private fun BoxScope.Bar(audio: WrappedAudio, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Round(Icons.ArrowLeft, "Close", onClose)
        Spacer(Modifier.weight(1f))
        Round(if (audio.muted) Icons.VolumeMute else Icons.Volume, if (audio.muted) "Unmute" else "Mute", audio::toggleMute)
    }
}

@Composable
private fun Round(icon: Int, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(Color(0x80202020)).tap(onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(painterResource(icon), null, Modifier.size(23.dp), tint = Color.White) }
}

/** Wave's mark in a white disc, opening out into the song's name while one plays. */
@Composable
private fun Chip(song: Song?) {
    val width by animateDpAsState(if (song == null) 34.dp else 184.dp, spring(dampingRatio = 0.8f, stiffness = 260f), label = "chip")
    val height by animateDpAsState(if (song == null) 34.dp else 48.dp, spring(dampingRatio = 0.8f, stiffness = 260f), label = "chipHeight")
    Box(
        Modifier.size(width, height).clip(RoundedCornerShape(50)).background(if (song == null) Color.White else Color(0x99262626)),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(song, transitionSpec = { fadeIn(tween(300, 150)) togetherWith fadeOut(tween(150)) }, label = "song") { s ->
            if (s == null) {
                Image(painterResource(R.drawable.wave_logo), "Wave", Modifier.size(20.dp), colorFilter = ColorFilter.tint(Color.Black))
            } else {
                Row(Modifier.width(184.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Bars(Color.White, Modifier.size(15.dp, 14.dp))
                    Text(rich("**${s.title}** • ${s.artist}"), Modifier.weight(1f).basicMarquee(iterations = Int.MAX_VALUE), color = Color.White, style = face(13.sp, 400, 0.94f), maxLines = 1)
                }
            }
        }
    }
}

/** Four bars dancing: a song is playing. */
@Composable
internal fun Bars(color: Color, modifier: Modifier = Modifier) {
    val t by rememberInfiniteTransition(label = "bars").animateFloat(0f, 6.2832f, infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "t")
    Canvas(modifier) {
        val w = size.width / 6.4f
        repeat(4) { i ->
            val h = size.height * (0.55f + 0.42f * sin(t * (1 + i % 2) + i * 1.7f))
            drawRect(color, Offset(i * w * 1.8f, size.height - h), Size(w, h))
        }
    }
}

/** The bar that fills while a page tells itself, giving way to Next and the page's button. */
@Composable
private fun BoxScope.Foot(page: WrappedPage, clock: () -> Float, gate: Boolean?, more: Boolean, sharing: Boolean, onNext: () -> Unit, onShare: () -> Unit) {
    var over by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (true) withFrameNanos { over = clock() >= page.seconds } }
    val done = if (gate != null) gate else over
    val shown by animateFloatAsState(if (done) 1f else 0f, tween(520), label = "next")
    if (gate == null && page.seconds > 0f) {
        Canvas(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 50.dp).height(4.dp).graphicsLayer { alpha = 1 - shown }) {
            val y = size.height / 2
            val stroke = 3.6.dp.toPx()
            drawLine(Color(0x73202020), Offset(0f, y), Offset(size.width, y), stroke, StrokeCap.Round)
            drawLine(Color.White, Offset(0f, y), Offset(size.width * (clock() / page.seconds).coerceIn(0f, 1f), y), stroke, StrokeCap.Round)
        }
    }
    if (shown <= 0f) return
    if (more) {
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = 20.dp, bottom = 28.dp).unblur { shown },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Text("Next", color = Color.White, style = face(10.sp, 500))
            Box(Modifier.size(48.dp).clip(CircleShape).background(Color(0x8C232323)).tap(onNext).semantics { contentDescription = "Next page" }, contentAlignment = Alignment.Center) {
                Icon(painterResource(Icons.ArrowLeft), null, Modifier.size(22.dp).graphicsLayer { rotationZ = -90f }, tint = Color.White)
            }
        }
    }
    if (page.shares) {
        Pill("Share this story", onShare, Modifier.align(Alignment.BottomCenter).padding(bottom = 28.dp).size(172.dp, 48.dp).unblur { shown }, busy = sharing)
    }
}

@Composable
internal fun BoxScope.Middle(content: @Composable () -> Unit) {
    Column(Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 32.dp).fillMaxHeight(), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { content() }
}
