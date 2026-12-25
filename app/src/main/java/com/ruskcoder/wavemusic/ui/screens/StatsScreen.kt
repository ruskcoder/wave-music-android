package com.ruskcoder.wavemusic.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruskcoder.wavemusic.data.wrapped.WrappedStats
import com.ruskcoder.wavemusic.ui.components.GlassPanel
import com.ruskcoder.wavemusic.ui.components.Icons
import com.ruskcoder.wavemusic.ui.components.SongRow
import com.ruskcoder.wavemusic.ui.menus.showSongMenu
import com.ruskcoder.wavemusic.ui.nav.AppController
import com.ruskcoder.wavemusic.ui.nav.LocalApp
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors
import com.ruskcoder.wavemusic.ui.wrapped.Salmon
import com.ruskcoder.wavemusic.ui.wrapped.Lime
import com.ruskcoder.wavemusic.ui.wrapped.WrappedActivity
import com.ruskcoder.wavemusic.ui.wrapped.face
import com.ruskcoder.wavemusic.ui.wrapped.heatPicture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat

/** The years there are plays from, newest first, and the newest one's numbers. */
internal class Listening(val years: List<Int>, val latest: WrappedStats?)

@Composable
internal fun rememberListening(): State<Listening?> {
    val app = LocalApp.current
    return produceState<Listening?>(null) {
        val years = app.wave.plays.years()
        val listens = years.firstOrNull()?.let { app.wave.plays.listensIn(it) }
        value = Listening(years, withContext(Dispatchers.Default) { listens?.let { WrappedStats.of(it, years.first()) } })
    }
}

/** The top of the Stats page: a Wrapped for each year, then this year in numbers. */
internal fun LazyListScope.listening(l: Listening, app: AppController) {
    if (l.years.isEmpty()) return
    item(key = "wrapped") {
        if (l.years.size == 1) {
            WrappedCard(l.years[0], 0, Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth())
        } else {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(l.years, key = { it }) { y -> WrappedCard(y, l.years.indexOf(y), Modifier.size(232.dp, 156.dp)) }
            }
        }
    }
    val s = l.latest ?: return
    item(key = "numbers") {
        Column {
            StatsTitle("${s.year}")
            GlassPanel {
                Column(Modifier.padding(vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Row { Number("Minutes", s.minutes, Modifier.weight(1f)); Number("Plays", s.plays, Modifier.weight(1f)) }
                    Row { Number("Songs", s.songCount, Modifier.weight(1f)); Number("Artists", s.artistCount, Modifier.weight(1f)) }
                }
            }
        }
    }
    item(key = "top-title") { StatsTitle("Top songs") }
    val top = s.songs.take(5)
    items(top.size, key = { "top-${top[it].song.videoId}" }) { i ->
        SongRow(
            top[i].song,
            onClick = { app.play(top.map { it.song }, i, "Your top songs") },
            onMore = { app.showSongMenu(top[i].song) },
            index = i + 1,
            subtitle = "${top[i].song.artist} • ${top[i].plays} ${if (top[i].plays == 1) "play" else "plays"}",
        )
    }
}

@Composable
internal fun StatsTitle(text: String) {
    Text(text, Modifier.padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 10.dp), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = LocalWaveColors.current.content)
}

@Composable
private fun Number(label: String, n: Int, modifier: Modifier) {
    val colors = LocalWaveColors.current
    Column(modifier.padding(horizontal = 22.dp)) {
        Text(NumberFormat.getIntegerInstance().format(n), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = colors.content, maxLines = 1)
        Text(label, fontSize = 14.sp, color = colors.contentDim)
    }
}

/** Opens a year's Wrapped; drawn as one of its pages. */
@Composable
private fun WrappedCard(year: Int, index: Int, modifier: Modifier) {
    val context = LocalContext.current
    val lime = index % 2 == 1
    val heat = remember(year) { heatPicture(0.5f + index * 0.7f, lime, 96, 60) }
    val ink = if (lime) Lime else Salmon
    Box(modifier.height(156.dp).clip(RoundedCornerShape(24.dp)).background(Color(0xFF1D1D1D)).clickable { WrappedActivity.open(context, year) }) {
        Image(heat, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.25f to Color.Transparent, 0.85f to Color(0xF21D1D1D))))
        Column(Modifier.align(Alignment.BottomStart).padding(18.dp)) {
            Text("$year", color = ink, style = face(40.sp, 900, 1.2f, 42.sp), maxLines = 1)
            Text("Wrapped", color = ink, style = face(17.sp, 900, 1.2f), maxLines = 1)
        }
        Box(Modifier.align(Alignment.BottomEnd).padding(16.dp).size(44.dp).clip(RoundedCornerShape(50)).background(ink), contentAlignment = Alignment.Center) {
            Icon(painterResource(Icons.PlayFilled), "Play $year Wrapped", Modifier.size(18.dp), tint = Color(0xFF1D1D1D))
        }
    }
}
