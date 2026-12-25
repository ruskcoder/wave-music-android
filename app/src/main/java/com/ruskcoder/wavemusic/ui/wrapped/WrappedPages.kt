package com.ruskcoder.wavemusic.ui.wrapped

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.ruskcoder.wavemusic.R
import com.ruskcoder.wavemusic.data.Song
import com.ruskcoder.wavemusic.data.wrapped.TopSong
import com.ruskcoder.wavemusic.data.wrapped.WrappedStats
import com.ruskcoder.wavemusic.ui.components.Icons
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/** One page of the story. */
class WrappedPage(
    val key: String,
    val scene: Int,
    /** How long the page takes to tell itself, shown by the bar along the bottom. */
    val seconds: Float,
    val k: Float = 0f,
    val song: Song? = null,
    /** Leaves whatever song is playing on, rather than going back to the loop. */
    val keepsSong: Boolean = false,
    val shares: Boolean = false,
    /** Songs the page can switch to, loaded ahead. */
    val songs: List<Song> = emptyList(),
    /** Holds Next back until the listener has done something. */
    val waits: Boolean = false,
    /** For the page shown before there are any stats. */
    val plain: (@Composable BoxScope.(State<Float>) -> Unit)? = null,
    val content: @Composable BoxScope.(PageScope) -> Unit = {},
)

private fun count(n: Int): String = NumberFormat.getIntegerInstance().format(n)
internal fun times(n: Int) = if (n == 1) "**once**" else "**${count(n)}** times"
private fun month(d: LocalDateTime) = d.month.getDisplayName(TextStyle.FULL, Locale.getDefault())
private fun clockTime(d: LocalDateTime) = d.format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()))
internal fun hourName(h: Int) = when (h) {
    in 5..7 -> "Early morning"
    in 8..11 -> "Morning"
    in 12..16 -> "Afternoon"
    in 17..19 -> "Early evening"
    in 20..22 -> "Evening"
    else -> "Late night"
}

fun openingPage(state: WrappedState) = WrappedPage("buckle", Scene.OPENER, 0f, k = 1f, plain = { clock ->
    val up = Out.transform((clock.value / 0.8f).coerceIn(0f, 1f))
    Middle {
        Head(if (state is WrappedState.Empty) "Nothing to wrap yet" else "Buckle up", Violet, Modifier.graphicsLayer { alpha = up; translationY = (1 - up) * 26.dp.toPx() })
        if (state is WrappedState.Empty) Words("Play some music in Wave and come back.", Violet, Modifier.graphicsLayer { alpha = up })
    }
})

fun wrappedPages(s: WrappedStats, x: WrappedExtras): List<WrappedPage> = buildList {
    add(WrappedPage("buckle", Scene.OPENER, 1.6f, k = 1f) { Buckle(it) })
    add(WrappedPage("opener", Scene.OPENER, 5f) { Opener(it) })
    add(WrappedPage("first", Scene.BLOBS, 9f, song = s.first, shares = true) { FirstSong(it) })
    add(WrappedPage("tally", Scene.STREAKS, 3.2f) { p -> Say(p, Lime, "You listened a lot this year", "We kept a tally.") })
    add(WrappedPage("minutes", Scene.STREAKS, 5.5f, k = 1f, shares = true) { Minutes(it) })
    if (x.age != null) {
        add(WrappedPage("ageIntro", Scene.DROPS, 3.2f) { p -> Say(p, Violet, "New year, new listening age?", "Let’s find out.") })
        add(WrappedPage("age", Scene.RINGS, 0f, k = 1f, shares = true, waits = true) { AgeGuess(it) })
    }
    if (s.albums.size >= 3) {
        add(WrappedPage("albumIntro", Scene.HOOPS, 3.2f) { p -> Say(p, Salmon, "You jumped between **${count(s.albumCount)}** albums", "Your calves must be sore.", 500) })
        add(WrappedPage("albums", Scene.RIPPLES, 3f, song = s.albums.first().songs.first(), shares = true, songs = nextUp(s.albums.map { it.songs })) { p ->
            TopList(p, "Your top albums", s.albums.map { Entry(it.name, if (it.songs.size > 1) "Tap to change tracks" else it.artist, it.songs) })
        })
    }
    add(WrappedPage("songIntro", Scene.FEATHERS, 3.4f) { p ->
        Say(p, Salmon, "**${count(s.songCount)}** ${if (s.songCount == 1) "song" else "songs"} kept you company", "But one rose above them all. Cue the countdown.", 500)
    })
    for (rank in s.songs.take(3).indices.reversed()) {
        add(WrappedPage("song${rank + 1}", Scene.EMBERS, 7.2f, song = s.songs[rank].song, shares = rank == 0) { Countdown(it, rank) })
    }
    if (s.songs.size >= 2) {
        add(WrappedPage("songs", Scene.HOOPS, 3f, song = s.songs[0].song, shares = true, songs = s.songs.take(5).map { it.song }) { Songs(it) })
        add(WrappedPage("playlist", Scene.FEATHERS, 3.4f, k = 0.4f, keepsSong = true) { SavePlaylist(it) })
    }
    if (s.queues.isNotEmpty()) {
        add(WrappedPage("queueIntro", Scene.ARCS, 3f) { p ->
            Say(p, Lime, if (s.queueCount == 1) "Speaking of playlists, you stuck with **one**" else "Speaking of playlists, you listened to **${count(s.queueCount)}** of them", null, 500)
        })
        add(WrappedPage("queues", Scene.WHIRL, 3.6f, shares = true) { Queues(it) })
    }
    add(WrappedPage("ticket", Scene.WINDOW, 3.6f) { Ticket(it) })
    add(WrappedPage("place", Scene.PLACE, 4f, k = s.peakHour + 0.5f, shares = true, songs = s.songs.take(3).map { it.song }) { Place(it) })
    if (s.artists.size >= 3) {
        add(WrappedPage("artistIntro", Scene.FOLDS, 3.2f) { p ->
            Say(p, Violet, "You listened to **${count(s.artistCount)}** artists", "Your top ${if (s.artists.size >= 5) "five" else "three"} are sealed inside.", 500)
        })
        add(WrappedPage("pack", Scene.FOLDS, 0f, waits = true, keepsSong = true, shares = true, songs = s.artists.take(5).map { it.songs.first() }) { Pack(it) })
        add(WrappedPage("artists", Scene.FOLDS, 3f, keepsSong = true, shares = true, songs = s.artists.take(5).map { it.songs.first() }) { Artists(it) })
    }
    if (s.twin != null) {
        add(WrappedPage("twinIntro", Scene.PLANET, 3.6f, k = LOW) { p ->
            Box(Modifier.fillMaxWidth().padding(top = 150.dp, start = 40.dp, end = 40.dp), contentAlignment = Alignment.TopCenter) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Head("Don’t freak out, but you have a twin", Lime, Modifier.rise(p, 0.3f))
                    Words(if (s.twin.night) "They only come out after dark." else "They only come out in daylight.", Lime, Modifier.rise(p, 1f))
                }
            }
        })
        add(WrappedPage("twin", Scene.PLANET, 5f, shares = true) { TwinPage(it) })
        add(WrappedPage("connected", Scene.PLANET, 4.4f, k = LOW, song = s.twin.topArtist.songs.first(), shares = true) { Connected(it) })
        add(WrappedPage("library", Scene.PLANET, 4f, k = LOW, song = s.twin.song.song) { TwinSong(it) })
    }
    if (s.eras.isNotEmpty()) {
        add(WrappedPage("oneMore", Scene.WARP, 3.4f) { p -> Say(p, Violet, "Oh, and one more thing", "We built you a time machine. See you in ${s.eras.first().title}.") })
        add(WrappedPage("eras", Scene.WARP, 4.6f, song = s.eras.first().song.song, shares = true, songs = s.eras.map { it.song.song }) { Eras(it) })
    }
    add(WrappedPage("whew", Scene.RINGS, 6.2f, k = 1f) { Whew(it) })
    add(WrappedPage("summary", Scene.BLANK, 2.6f, song = s.songs[0].song, shares = true) { Summary(it) })
    add(WrappedPage("again", Scene.LIME_RINGS, 3f) { Again(it) })
}

/** Every song a page can play, in the order they come up. */
fun everySong(s: WrappedStats): List<Song> = buildList {
    add(s.first)
    s.albums.forEach { add(it.songs.first()) }
    s.songs.take(5).forEach { add(it.song) }
    s.artists.take(5).reversed().forEach { addAll(it.songs.take(CARD_SONGS)) }
    s.twin?.let { add(it.topArtist.songs.first()); add(it.song.song) }
    s.eras.forEach { add(it.song.song) }
    // Further taps on an album: last, as there can be many.
    s.albums.forEach { addAll(it.songs) }
}.distinctBy { it.videoId }

/** Songs listed on the back of an artist's card. */
internal const val CARD_SONGS = 4

/** The planet far enough down the page to leave the words above it alone. */
internal const val LOW = 1.3f

/** The first two songs of each, the ones a tap or two would bring up. */
private fun nextUp(lists: List<List<Song>>) = (lists.mapNotNull { it.firstOrNull() } + listOfNotNull(lists.firstOrNull()?.getOrNull(1)))

/** A headline and a line under it, in the middle. */
@Composable
internal fun BoxScope.Say(p: PageScope, color: Color, head: String, sub: String?, weight: Int = 900) = Middle {
    Head(head, color, Modifier.rise(p, 0.25f), weight = weight)
    if (sub != null) Words(sub, color, Modifier.rise(p, 0.95f))
}

// ---- The start -----------------------------------------------------------------------------------

@Composable
private fun BoxScope.Buckle(p: PageScope) {
    Middle { Head("Buckle up", Violet, Modifier.rise(p, 0.1f, until = 2.2f)) }
    // Shows how to move on, if they haven't by now: a finger drawn up a fading trail.
    val hint by remember { derivedStateOf { p.clock.value > 2.6f } }
    if (!hint) return
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = ((p.clock.value - 2.6f) / 0.5f).coerceIn(0f, 1f) }.background(Color(0xB8000000))) {
        Box(
            Modifier.align(Alignment.Center).size(48.dp, 150.dp).drawBehind {
                val c = (p.clock.value - 2.6f) % 1.9f
                val up = InOut.transform((c / 1.0f).coerceIn(0f, 1f))
                val a = (c / 0.25f).coerceIn(0f, 1f) * (1 - ((c - 1.2f) / 0.4f).coerceIn(0f, 1f))
                val y = lerp(size.height - 24.dp.toPx(), 24.dp.toPx(), up)
                val r = 23.dp.toPx()
                drawRect(
                    Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.34f * a), Color.Transparent), y, size.height),
                    androidx.compose.ui.geometry.Offset(size.width / 2 - r, y), androidx.compose.ui.geometry.Size(r * 2, size.height - y),
                )
                drawCircle(Color(0xFF8A8A8A).copy(alpha = a), r, androidx.compose.ui.geometry.Offset(size.width / 2, y))
                drawCircle(Color.White.copy(alpha = a), r, androidx.compose.ui.geometry.Offset(size.width / 2, y), style = androidx.compose.ui.graphics.drawscope.Stroke(2.5.dp.toPx()))
            },
        )
        Words("Swipe up for more", Color.White, Modifier.align(Alignment.Center).offset(y = 122.dp), weight = 600)
    }
}

@Composable
private fun BoxScope.Opener(p: PageScope) {
    LaunchedEffect(p) { snapshotFlow { p.clock.value }.collect { p.look.k = p.ease(1.3f, 0.5f) } }
    val n by remember { derivedStateOf { (p.stats.plays * p.ease(1.4f, 2.4f)).roundToInt() } }
    Middle {
        Head(count(n), Violet, Modifier.rise(p, 1.3f), size = 35.sp)
        Words("plays made it into your ${p.stats.year} Wrapped.", Violet, Modifier.rise(p, 2.6f))
        Words("Here they come.", Violet, Modifier.rise(p, 3.2f).padding(top = 8.dp))
    }
}

/** The year's clock runs from midnight on January 1 to the first play, then its cover steps back. */
@Composable
private fun BoxScope.FirstSong(p: PageScope) {
    val s = p.stats
    val start = remember { LocalDateTime.of(s.year, 1, 1, 0, 0) }
    val span = remember { Duration.between(start, s.firstAt).toMinutes() }
    val now by remember { derivedStateOf { start.plusMinutes((span * InOut.transform(((p.clock.value - 1.8f) / 1.9f).coerceIn(0f, 1f)).toDouble()).toLong()) } }
    val date = remember { DateTimeFormatter.ofPattern("MMMM d", Locale.getDefault()) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth
        val h = maxHeight
        fun shrink() = InOut.transform(((p.clock.value - 4.6f) / 0.9f).coerceIn(0f, 1f))
        // Behind the shrinking cover, so the background only shows once there's room for it.
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1 - shrink() }.background(Ink))
        Art(
            s.first.thumbnailUrl,
            Modifier.align(Alignment.TopCenter).requiredSize(h).graphicsLayer {
                val q = shrink()
                val scale = lerp(1.04f - 0.04f * (p.clock.value / 4.6f).coerceIn(0f, 1f), 282.dp / h, q)
                scaleX = scale
                scaleY = scale
                translationY = lerp(0f, (100.dp + 141.dp - h / 2).toPx(), q)
                alpha = p.ease(0f, 0.4f)
            },
            px = 1080,
        )
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1 - shrink() }.background(Brush.verticalGradient(0.1f to Color(0x33000000), 0.62f to Color(0xA6000000), 1f to Color(0xF2000000))))
        Column(Modifier.align(Alignment.TopCenter).offset(y = h * 0.69f).width(w - 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Head("Let’s start at the very beginning", Salmon, Modifier.rise(p, 0.6f, until = 4.4f), size = 19.sp, weight = 400)
            Spacer(Modifier.height(10.dp))
            Head(now.format(date), Salmon, Modifier.rise(p, 1f, until = 4.45f), size = 30.sp)
            Head(clockTime(now), Salmon, Modifier.rise(p, 1.2f, until = 4.5f), size = 30.sp)
        }
        Column(Modifier.align(Alignment.TopCenter).offset(y = 418.dp).width(w - 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Head("On ${s.firstAt.format(date)} at ${clockTime(s.firstAt)}", Salmon, Modifier.rise(p, 5.2f), size = 18.sp, weight = 700)
            Spacer(Modifier.height(18.dp))
            Head("The first song you played in ${s.year}", Salmon, Modifier.rise(p, 5.7f), size = 18.sp, weight = 400)
            Spacer(Modifier.height(10.dp))
            Head("${s.first.title} by ${s.first.artist}", Salmon, Modifier.rise(p, 6.3f), size = 24.sp, lines = 3)
        }
    }
}

@Composable
private fun BoxScope.Minutes(p: PageScope) {
    val total = p.stats.minutes
    val n by remember { derivedStateOf { (total * p.ease(0.5f, 2.8f)).roundToInt() } }
    val cheer = when { total < 1_000 -> "Nice"; total < 10_000 -> "Impressive"; total < 40_000 -> "Seriously"; else -> "Unreal" }
    Column(Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Head(cheer, Ice, Modifier.rise(p, 0.9f), size = 22.sp, weight = 500)
        Spacer(Modifier.height(26.dp))
        val digits = count(total).length
        Text(
            count(n), Modifier.rise(p, 0.1f), color = Ice, maxLines = 1, softWrap = false,
            style = face(if (digits <= 3) 78.sp else if (digits <= 5) 72.sp else 60.sp, 900, 0.96f).copy(shadow = Shadow(Ice.copy(alpha = 0.55f), blurRadius = 42f)),
        )
        Spacer(Modifier.height(26.dp))
        Head(if (total == 1) "minute listened" else "minutes listened", Ice, Modifier.rise(p, 1.1f))
    }
}

// ---- Listening age ---------------------------------------------------------------------------------

@Composable
private fun BoxScope.AgeGuess(p: PageScope) {
    val age = p.extras.age ?: return
    var pickedAt by remember { mutableFloatStateOf(-1f) }
    var right by remember { mutableStateOf(false) }
    val picked = pickedAt >= 0f
    val restarted by remember { derivedStateOf { p.clock.value < pickedAt } }
    LaunchedEffect(restarted) { if (restarted) pickedAt = -1f }
    fun pick(answer: Int) {
        if (picked) return
        right = answer == compareValues(age.whole, age.top)
        pickedAt = p.clock.value
    }
    val out = if (picked) pickedAt else Float.MAX_VALUE
    val first by remember { derivedStateOf { (age.top * p.ease(0.7f, 1.7f)).roundToInt() } }
    Column(Modifier.align(Alignment.TopCenter).padding(top = 176.dp, start = 24.dp, end = 24.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Head("Your top song has a listening age of", Violet, Modifier.rise(p, 0.4f, out), size = 23.sp, weight = 500)
        Text("$first", Modifier.rise(p, 0.7f, out), color = Violet, style = face(160.sp, 900, 0.96f, 178.sp))
    }
    Column(Modifier.align(Alignment.BottomCenter).padding(start = 20.dp, end = 20.dp, bottom = 16.dp).fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
        Words("But what about everything you played?", Violet, Modifier.rise(p, 1.4f, out))
        listOf("Younger" to -1, "The same" to 0, "Older" to 1).forEachIndexed { i, (label, answer) ->
            Box(
                Modifier.rise(p, 1.6f + i * 0.13f, out).fillMaxWidth().height(48.dp).clip(RoundedCornerShape(50)).background(Ink).border(1.dp, Violet, RoundedCornerShape(50)).tap { pick(answer) },
                contentAlignment = Alignment.Center,
            ) { Head(label, Violet, size = 18.sp, weight = 500) }
        }
    }
    if (!picked) return
    val at = pickedAt
    val n by remember(at) { derivedStateOf { (age.whole * p.ease(at + 2.3f, 1.7f)).roundToInt() } }
    LaunchedEffect(at) {
        snapshotFlow { p.clock.value > at + 5f }.collect { if (it) p.gate.value = true }
    }
    Middle { Head(if (right) "Nailed it" else "Not quite", Violet, Modifier.rise(p, at + 0.5f, until = at + 1.9f), size = 23.sp) }
    Column(Modifier.align(Alignment.TopCenter).padding(top = 196.dp, start = 24.dp, end = 24.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        val head = when { age.whole == age.top -> "You’re consistent"; abs(age.whole - age.top) >= 10 -> if (age.whole < age.top) "You took decades off" else "You’re an old soul"; age.whole < age.top -> "A little younger"; else -> "A little wiser" }
        Head(head, Violet, Modifier.rise(p, at + 2.1f), size = 23.sp, weight = 500)
        Text("$n", Modifier.rise(p, at + 2.3f), color = Violet, style = face(186.sp, 900, 0.96f, 206.sp))
        Spacer(Modifier.height(14.dp))
        Words("Half of what you played came out before the **${age.era}** were over. You’d have been 16 back then.", Violet, Modifier.rise(p, at + 3.6f))
    }
}

// ---- Albums and songs --------------------------------------------------------------------------------

private class Entry(val name: String, val note: String, val songs: List<Song>)

/** Five things to play, the one playing opened out; tapping it again moves on to another of its songs. */
@Composable
private fun BoxScope.TopList(p: PageScope, title: String, entries: List<Entry>) {
    var open by remember { mutableIntStateOf(0) }
    val turns = remember { IntArray(entries.size) }
    Column(Modifier.align(Alignment.TopCenter).padding(top = 132.dp, start = 24.dp, end = 24.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Head(title, Salmon, Modifier.rise(p, 0.3f), size = 23.sp)
        Spacer(Modifier.height(24.dp))
        entries.forEachIndexed { i, a ->
            val on = i == open
            val color = if (on) Color.White else Salmon
            Column(Modifier.rise(p, 0.6f + i * 0.12f)) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(if (on || i == open + 1) Color.White else Salmon))
                Row(
                    Modifier.fillMaxWidth().height(if (on) 100.dp else 72.dp).tap {
                        // Again on the one playing: another song from it.
                        if (on) turns[i]++
                        open = i
                        fun upcoming(n: Int) = entries[n].songs.let { it[(turns[n] + if (n == i) 1 else 0) % it.size] }
                        p.audio.play(a.songs[turns[i] % a.songs.size])
                        p.audio.prepare((listOf(i) + (entries.indices - i)).map(::upcoming))
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${i + 1}", Modifier.width(33.dp), color = color, style = face(24.sp, 300), textAlign = TextAlign.Center)
                    Column(Modifier.weight(1f)) {
                        Head(a.name, color, size = 32.sp, weight = 900, lines = 1, align = TextAlign.Start)
                        if (on) Words(a.note, color, Modifier.padding(top = 5.dp), size = 13.sp, lines = 1, align = TextAlign.Start)
                    }
                    Spacer(Modifier.width(10.dp))
                    if (on) Bars(Color.White, Modifier.size(21.dp, 17.dp)) else Icon(painterResource(Icons.PlayFilled), "Play ${a.name}", Modifier.size(17.dp), tint = Salmon)
                }
            }
        }
        Box(Modifier.rise(p, 1.2f).fillMaxWidth().height(1.dp).background(if (open == entries.lastIndex) Color.White else Salmon))
    }
}

/** A light runs over a wall of covers and stops at the song, which steps out to be named. */
@Composable
private fun BoxScope.Countdown(p: PageScope, rank: Int) {
    val top = p.stats.songs[rank]
    val full = rank < 2
    LaunchedEffect(p) {
        snapshotFlow { p.clock.value > WALL }.collect { if (it) p.look.show(if (full) Scene.BLANK else Scene.FEATHERS, WALL, 1f) }
    }
    val past by remember { derivedStateOf { p.clock.value > WALL + 0.4f } }
    if (!past) Wall(p, top, rank)
    val told by remember { derivedStateOf { p.clock.value > WALL } }
    if (!told) return
    val art = top.song.thumbnailUrl
    if (full) {
        // The cover fills the page, drifting and turning slowly.
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = p.ease(WALL, 0.6f) }.background(Color.Black), contentAlignment = Alignment.Center) {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Art(
                    art,
                    Modifier.requiredSize(maxHeight).graphicsLayer {
                        val t = p.clock.value - WALL
                        val z = 1.06f + 0.10f * sin(t * 0.21f) + 0.35f * (1 - p.ease(WALL, 1.4f))
                        scaleX = z
                        scaleY = z
                        translationX = sin(t * 0.17f + rank) * 70.dp.toPx()
                        rotationZ = sin(t * 0.13f) * 2f
                    },
                    px = 1080,
                )
            }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x40000000), 0.35f to Color(0x4D000000), 0.72f to Color(0xD9000000), 1f to Color(0xFA000000))))
        }
    } else {
        Art(
            art,
            Modifier.align(Alignment.TopCenter).padding(top = 121.dp).size(270.dp).graphicsLayer {
                val q = p.ease(WALL, 0.8f)
                alpha = q
                scaleX = lerp(0.62f, 1f, q)
                scaleY = scaleX
            },
        )
    }
    val a = WALL + 0.35f
    Column(
        Modifier.align(Alignment.TopCenter).padding(start = 22.dp, end = 22.dp).offset(y = if (full) 440.dp else 412.dp).fillMaxWidth(),
        Arrangement.spacedBy(7.dp), Alignment.CenterHorizontally,
    ) {
        Head(if (rank == 0) "Your top song" else "#${rank + 1}", Salmon, Modifier.rise(p, a), size = 20.sp, weight = 500)
        Head(top.song.title, Salmon, Modifier.rise(p, a + 0.15f), size = 25.sp, lines = 2)
        Words(top.song.artist, Salmon, Modifier.rise(p, a + 0.3f), size = 16.sp, weight = 600, lines = 1)
        Spacer(Modifier.height(6.dp))
        val line = when (rank) {
            0 -> "You first played this in **${month(top.firstAt)}** and went on to listen ${times(top.plays)}."
            1 -> "You played this most in **${top.topMonth}**. Right time, right song."
            else -> "Your first ${p.stats.year} listen was in **${month(top.firstAt)}**. Beautiful time of year."
        }
        Words(line, Salmon, Modifier.rise(p, a + 1.1f))
    }
}

private const val WALL = 2.9f

@Composable
private fun BoxScope.Wall(p: PageScope, top: TopSong, rank: Int) {
    val covers = p.stats.covers
    val cols = 5
    val rows = 8
    val target = cols * 3 + 2
    BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer { alpha = 1 - ((p.clock.value - WALL) / 0.35f).coerceIn(0f, 1f) }) {
        val stepX = maxWidth * 0.186f
        val stepY = maxHeight * 0.094f
        repeat(cols * rows) { i ->
            val cx = i % cols
            val cy = i / cols
            // Repeats when there aren't enough covers to go round, shifted so neighbours differ.
            val url = if (i == target) top.song.thumbnailUrl else covers[(i * 7 + rank * 3 + cy) % covers.size]
            Art(
                url,
                Modifier.align(Alignment.Center).zIndex(if (i == target) 1f else 0f).size(150.dp).graphicsLayer {
                    val t = p.clock.value
                    // The light wanders in from a corner and settles on the middle.
                    val q = InOut.transform((t / 2.0f).coerceIn(0f, 1f))
                    val fx = lerp(if (rank % 2 == 0) 0.2f else 3.8f, 2f, q) + sin(t * 4.2f + rank) * 1.1f * (1 - q)
                    val fy = lerp(6.6f, 3f, q) + cos(t * 3.4f) * 0.8f * (1 - q)
                    val d2 = (cx - fx) * (cx - fx) + (cy - fy) * (cy - fy)
                    val near = exp(-d2 * 0.75f)
                    val zoom = InOut.transform(((t - 1.7f) / 0.8f).coerceIn(0f, 1f))
                    val seen = p.ease(0f, 0.5f)
                    val size = if (i == target) lerp(lerp(0.10f, 0.25f, near), 1f, zoom) else lerp(0.10f, 0.25f, near) * (1 - 0.35f * zoom)
                    scaleX = size
                    scaleY = size
                    alpha = seen * if (i == target) lerp(0.22f + 0.78f * near, 1f, zoom) else (0.20f + 0.75f * near) * (1 - 0.72f * zoom)
                    val spread = 1 + 0.55f * zoom
                    translationX = (cx - 2) * stepX.toPx() * spread
                    translationY = (cy - 3) * stepY.toPx() * spread
                },
                px = if (i == target) 544 else 120,
            )
        }
    }
}

@Composable
private fun BoxScope.Songs(p: PageScope) {
    Column(Modifier.align(Alignment.TopCenter).padding(top = 132.dp, start = 16.dp, end = 20.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Head("Your top songs", Salmon, Modifier.rise(p, 0.3f), size = 23.sp)
        Spacer(Modifier.height(18.dp))
        p.stats.songs.take(5).forEachIndexed { i, s ->
            // Each a touch smaller than the one above.
            val size = (80 - i * 3).dp
            Row(Modifier.rise(p, 0.55f + i * 0.13f).fillMaxWidth().tap { p.audio.play(s.song) }, verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", Modifier.width(36.dp), color = Salmon, style = face(18.sp, 400), textAlign = TextAlign.Center)
                Art(s.song.thumbnailUrl, Modifier.size(size), px = 226)
                Spacer(Modifier.width(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Head(s.song.title, Salmon, size = 20.sp, lines = 1, align = TextAlign.Start)
                    Words(s.song.artist, Salmon, size = 15.sp, lines = 1, align = TextAlign.Start)
                }
            }
        }
    }
}

@Composable
private fun BoxScope.SavePlaylist(p: PageScope) {
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(false) }
    val heat = remember { heatPicture(0.5f, lime = false) }
    val songs = p.stats.songs.take(100).map { it.song }
    Column(Modifier.align(Alignment.TopCenter).padding(top = 92.dp, start = 24.dp, end = 24.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.rise(p, 0.1f, by = 60.dp).fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(4.dp)).background(Ink)) {
            Image(heat, null, Modifier.align(Alignment.BottomCenter).fillMaxWidth().aspectRatio(1.9f), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.42f to Ink, 0.62f to Color.Transparent)))
            Mark(Salmon, Ink, Modifier.padding(12.dp).size(24.dp))
            Head("Your Top Songs", Salmon, Modifier.align(Alignment.TopCenter).padding(top = 62.dp, start = 40.dp, end = 40.dp), size = 31.sp, weight = 900)
            Text(
                "${p.stats.year}", Modifier.align(Alignment.BottomCenter).offset(y = 14.dp), color = Ink, maxLines = 1, softWrap = false,
                style = face(112.sp, 900, 0.88f).copy(fontStyle = FontStyle.Italic, shadow = Shadow(Color(0xCCE04D33), blurRadius = 16f)),
            )
        }
        Spacer(Modifier.height(24.dp))
        Head("Tada, all your favorite songs in one playlist", Salmon, Modifier.rise(p, 1f))
    }
    Pill(
        if (saved) "Added" else "Add to Your Library",
        {
            if (!saved) {
                saved = true
                scope.launch {
                    runCatching { p.wave.library.createPlaylist("Your Top Songs ${p.stats.year}", songs) }
                        .onFailure { saved = false; p.toast("Couldn’t add the playlist") }
                }
            }
        },
        Modifier.align(Alignment.BottomCenter).padding(bottom = 28.dp).size(188.dp, 50.dp).unblur { p.ease(3.4f, 0.5f) },
    )
}

/** Wave's mark cut out of a disc. */
@Composable
internal fun Mark(disc: Color, ink: Color, modifier: Modifier = Modifier) {
    Box(modifier.clip(CircleShape).background(disc), contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.wave_logo), null, Modifier.fillMaxSize(0.62f), colorFilter = ColorFilter.tint(ink))
    }
}

// ---- Playlists and places --------------------------------------------------------------------------------

@Composable
private fun BoxScope.Queues(p: PageScope) {
    val queues = p.stats.queues
    Column(Modifier.align(Alignment.TopCenter).padding(top = 108.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Head("Your top playlists", Lime, Modifier.rise(p, 0.3f), size = 23.sp)
    }
    val spots = listOf(Triple(-6, -62, 1.2f), Triple(-82, 20, 0.9f), Triple(88, 46, 1.5f))
    queues.forEachIndexed { i, q ->
        val (x, y, at) = spots[i]
        Collage(
            q.covers,
            Modifier.align(Alignment.Center).offset(x.dp, (y - 24).dp).size(118.dp).graphicsLayer {
                val a = p.ease(at, 1f)
                alpha = a
                scaleX = lerp(0.3f, 1f, a)
                scaleY = scaleX
                // Swept in along the whirl.
                rotationZ = (1 - a) * -70f + sin(p.clock.value * 0.8f + i * 2) * 2.2f
                translationY = sin(p.clock.value * 0.9f + i * 1.7f) * 5.dp.toPx()
                translationX = -x.dp.toPx() * (1 - a)
            },
        )
    }
    Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 104.dp, start = 24.dp, end = 24.dp), Arrangement.spacedBy(11.dp), Alignment.CenterHorizontally) {
        queues.forEachIndexed { i, q ->
            Row(Modifier.rise(p, 1.5f + i * 0.2f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${i + 1}", color = Lime, style = face(18.sp, 300))
                Head(q.name, Lime, size = 20.sp, lines = 1)
            }
        }
    }
}

@Composable
internal fun Collage(covers: List<String>, modifier: Modifier) {
    if (covers.size < 4) return Art(covers.firstOrNull(), modifier, 300)
    Column(modifier) {
        repeat(2) { r -> Row(Modifier.weight(1f)) { repeat(2) { c -> Art(covers[r * 2 + c], Modifier.weight(1f).aspectRatio(1f), 226) } } }
    }
}

@Composable
private fun BoxScope.Ticket(p: PageScope) {
    Column(Modifier.align(Alignment.Center).width(232.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Head("We booked you a one way ticket to your listening place", Lime, Modifier.rise(p, 0.7f))
        Words("Middle seat, sorry.", Lime, Modifier.rise(p, 1.5f))
    }
}

@Composable
private fun BoxScope.Place(p: PageScope) {
    val hour = p.stats.peakHour
    val name = when (hour) {
        in 5..7 -> "A porch before anyone’s up"
        in 8..11 -> "A kitchen full of morning"
        in 12..16 -> "A sunroom with nowhere to be"
        in 17..19 -> "A garden at golden hour"
        in 20..22 -> "A rooftop after dark"
        else -> "A window seat past midnight"
    }
    var turn by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(p) {
        snapshotFlow { turn }.collect { p.look.k = hour + (0.5f + it / 10f).coerceIn(0.02f, 0.98f) }
    }
    BoxWithConstraints(
        Modifier.fillMaxSize().pointerInput(Unit) {
            detectHorizontalDragGestures { change, dx ->
                change.consume()
                turn = (turn - dx / size.width).coerceIn(-3.4f, 3.4f)
            }
        },
    ) {
        val w = maxWidth
        val songs = p.stats.songs.take(3)
        listOf(0.62f, -0.85f, 1.75f).take(songs.size).forEachIndexed { i, at ->
            val s = songs[i].song
            Row(
                Modifier.align(Alignment.Center).offset(y = (-24 + i * 14).dp).graphicsLayer {
                    translationX = (at - turn) * w.toPx()
                    alpha = p.ease(1.8f)
                }.width(212.dp).clip(RoundedCornerShape(9.dp)).background(Color(0xB3141414))
                    .border(2.5.dp, Brush.linearGradient(listOf(Color(0xFF9987FF), Color(0xFFBFF0FF), Color(0xFFFA7C5A), Color(0xFFB9D94A))), RoundedCornerShape(9.dp))
                    .tap { p.audio.play(s) }.padding(9.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Art(s.thumbnailUrl, Modifier.size(42.dp), 120)
                Column {
                    Head(s.title, Salmon, size = 14.sp, lines = 1, align = TextAlign.Start)
                    Words(s.artist, Salmon, size = 12.sp, lines = 1, align = TextAlign.Start)
                }
            }
        }
    }
    Column(Modifier.align(Alignment.TopCenter).padding(top = 88.dp, start = 48.dp, end = 48.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        Head("Your listening place", Salmon, Modifier.rise(p, 0.3f), size = 18.sp, weight = 500)
        Head(name, Salmon, Modifier.rise(p, 0.6f))
    }
    Row(
        Modifier.align(Alignment.Center).offset(y = 62.dp).graphicsLayer { alpha = p.ease(2f) * (1 - (abs(turn) * 5).coerceAtMost(1f)) }
            .clip(RoundedCornerShape(7.dp)).background(Color(0xA6202020)).padding(horizontal = 12.dp, vertical = 8.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Icon(painterResource(Icons.ArrowLeft), null, Modifier.size(18.dp), tint = Color.White)
        Words("Look around", Color.White, size = 16.sp)
        Icon(painterResource(Icons.ArrowLeft), null, Modifier.size(18.dp).graphicsLayer { rotationZ = 180f }, tint = Color.White)
    }
    val h12 = LocalDateTime.of(2000, 1, 1, hour, 0).format(DateTimeFormatter.ofPattern("h a", Locale.getDefault()))
    Words("Because you pressed play most around **$h12**. Take it away.", Salmon, Modifier.align(Alignment.BottomCenter).padding(bottom = 104.dp, start = 30.dp, end = 30.dp).rise(p, 1.2f))
}

// ---- The end -------------------------------------------------------------------------------------------

@Composable
private fun BoxScope.Eras(p: PageScope) {
    val eras = p.stats.eras
    var at by remember { mutableIntStateOf(0) }
    var since by remember { mutableFloatStateOf(1.9f) }
    val flip by androidx.compose.animation.core.animateFloatAsState(if (at % 2 == 0) 0f else 1f, androidx.compose.animation.core.tween(900), label = "era")
    LaunchedEffect(flip) { p.look.k = flip }
    val restarted by remember { derivedStateOf { p.clock.value < since - 2f } }
    LaunchedEffect(restarted) { if (restarted) { at = 0; since = 1.9f } }
    val era = eras[at]
    val color = if (at % 2 == 0) Violet else Lime
    Column(Modifier.align(Alignment.TopCenter).padding(top = 96.dp, start = 26.dp, end = 26.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Head(if (at == 0) "You started with" else if (at == eras.lastIndex) "And lately" else "Then came", color, Modifier.rise(p, since), size = 20.sp, weight = 500)
        Head(era.title, color, Modifier.rise(p, since + 0.12f), size = 36.sp, weight = 900)
        Spacer(Modifier.height(18.dp))
        Art(
            era.song.song.thumbnailUrl,
            // Flies in from far away, with the light.
            Modifier.size(192.dp).graphicsLayer {
                val q = p.ease(since - 0.3f, 1.1f)
                alpha = q
                scaleX = lerp(0.06f, 1f, q)
                scaleY = scaleX
                rotationZ = (1 - q) * -14f
            },
        )
        Spacer(Modifier.height(24.dp))
        Words("If ${era.title} had a soundtrack, it would be **${era.song.song.title}** by **${era.song.song.artist}**. You played it ${times(era.song.plays)}.", color, Modifier.rise(p, since + 0.6f))
    }
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(at) { list.animateScrollToItem((at - 1).coerceAtLeast(0)) }
    androidx.compose.foundation.lazy.LazyRow(
        Modifier.align(Alignment.BottomCenter).padding(bottom = 104.dp).fillMaxWidth().rise(p, 3f), list,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 24.dp),
    ) {
        items(eras.size) { i ->
            val on = i == at
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(if (on) color else Color.Transparent).tap {
                    if (!on) {
                        at = i
                        since = p.clock.value + 0.3f
                        p.audio.play(eras[i].song.song)
                    }
                }.padding(horizontal = 14.dp, vertical = 8.dp),
            ) { Head(eras[i].label, if (on) Ink else Color.White, size = 15.sp) }
        }
    }
}

@Composable
private fun BoxScope.Whew(p: PageScope) {
    val gold = Brush.linearGradient(listOf(Color(0xFFF3C46A), Color(0xFF6B8A12), Color(0xFF7FB4F0), Color(0xFF5B45D8)))
    Row(
        Modifier.align(Alignment.Center).unblur { p.ease(0.8f, 0.8f) * (1 - ((p.clock.value - 3f) / 0.45f).coerceIn(0f, 1f)) }
            // Room for the last digit's lean, and the blur: the layer cuts off whatever is outside it.
            .padding(28.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        Box(Modifier.size(82.dp).clip(CircleShape).background(gold), contentAlignment = Alignment.Center) {
            Image(painterResource(R.drawable.wave_logo), null, Modifier.size(50.dp), colorFilter = ColorFilter.tint(Ink))
        }
        Text("${p.stats.year}", style = face(68.sp, 900, 0.9f).copy(brush = gold, fontStyle = FontStyle.Italic), maxLines = 1, softWrap = false)
    }
    Middle {
        Head("Whew, what a year", Violet, Modifier.rise(p, 3.5f))
        Words("Now go bask in your glory.", Violet, Modifier.rise(p, 4.2f))
    }
}

@Composable
private fun BoxScope.Again(p: PageScope) {
    Middle {
        Head("Play it all again", Lime, Modifier.rise(p, 0.6f))
        Words("Your ${p.stats.year}, top song first.", Lime, Modifier.rise(p, 1.1f))
        Spacer(Modifier.height(12.dp))
        val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
        Pill(
            "Start listening",
            {
                p.audio.release()
                p.wave.player.playQueue(p.stats.songs.take(100).map { it.song }, 0, "Your Top Songs ${p.stats.year}")
                activity?.finish()
            },
            Modifier.rise(p, 1.7f).size(156.dp, 46.dp), fill = Lime,
        )
    }
}
