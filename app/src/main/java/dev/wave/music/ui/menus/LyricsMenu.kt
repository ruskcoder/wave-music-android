package dev.wave.music.ui.menus

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.wave.music.data.LyricsEdit
import dev.wave.music.data.LyricsEditStore
import dev.wave.music.data.LyricsHit
import dev.wave.music.data.LyricsKind
import dev.wave.music.data.LyricsProvider
import dev.wave.music.data.LyricsResult
import dev.wave.music.data.Romanizer
import dev.wave.music.data.Song
import dev.wave.music.data.kind
import dev.wave.music.data.lines
import dev.wave.music.ui.components.IconCircle
import dev.wave.music.ui.components.Icons
import dev.wave.music.ui.components.PillSlider
import dev.wave.music.ui.components.WaveIcon
import dev.wave.music.ui.components.artUrl
import dev.wave.music.ui.components.controlTint
import dev.wave.music.ui.nav.AppController
import dev.wave.music.ui.theme.LocalWaveColors
import kotlinx.coroutines.launch
import java.util.Locale

/** The provider of [this] lyrics, when they came from one (not when typed in by hand). */
private val LyricsResult.provider: LyricsProvider?
    get() = when (this) {
        is LyricsResult.Synced -> source
        is LyricsResult.Plain -> source
        LyricsResult.NotFound -> null
    }

private fun offsetLabel(ms: Int): String =
    if (ms == 0) "0.0 s" else String.format(Locale.US, "%+.1f s", ms / 1000f)

/**
 * The lyrics page's tiles: Edit, Refetch, Romanize, then Offset and Search. They act on the
 * lyrics showing for [song] now.
 */
@Composable
internal fun AppController.LyricsMenuTiles(song: Song) {
    val colors = LocalWaveColors.current
    val store = wave.lyricsEdits
    val edits by store.edits.collectAsState()
    val edit = edits[song.videoId] ?: LyricsEdit()
    val shownPair by store.shown.collectAsState()
    val current = shownPair?.takeIf { it.first == song.videoId }?.second
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile(label = "Edit", onClick = { menus.dismiss(); showEditLyrics(song, current) }) {
                WaveIcon(Icons.FilePen, size = 22.dp, tint = colors.content)
            }
            Tile(label = "Refetch", detail = current?.provider?.label, onClick = { menus.dismiss(); refetchLyrics(song, current) }) {
                WaveIcon(Icons.Refresh, size = 22.dp, tint = colors.content)
            }
            val romanize by store.romanizeMode.collectAsState()
            Tile(label = "Romanize", detail = romanize.label, onClick = { cycleRomanize(current, romanize) }) {
                WaveIcon(Icons.Languages, size = 22.dp, tint = if (romanize != dev.wave.music.data.RomanizeMode.Off) colors.accent else colors.content)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile(label = "Offset", detail = if (edit.offsetMs != 0) offsetLabel(edit.offsetMs) else null, onClick = { menus.dismiss(); showLyricsOffset(song) }) {
                WaveIcon(Icons.Clock, size = 22.dp, tint = colors.content)
            }
            Tile(label = "Search", onClick = { menus.dismiss(); showLyricsSearch(song) }) {
                WaveIcon(Icons.TextSearch, size = 22.dp, tint = colors.content)
            }
        }
    }
}

/** Off → Both (romanized under each line) → Only (romanized in place) → Off, for every song. */
private fun AppController.cycleRomanize(current: LyricsResult?, mode: dev.wave.music.data.RomanizeMode) {
    val store = wave.lyricsEdits
    val next = mode.next
    when {
        next != dev.wave.music.data.RomanizeMode.Off && !Romanizer.available -> {
            toast("Romanizing needs Android 10 or later")
            return
        }
        else -> store.setRomanizeMode(next)
    }
    when (next) {
        dev.wave.music.data.RomanizeMode.Off -> toast("Romanizing off")
        dev.wave.music.data.RomanizeMode.Both -> toast(
            if (current != null && current.lines.none { Romanizer.needs(it.text) }) "Romanizing on (these lyrics are already in Latin letters)"
            else "Romanized lines show under each line",
        )
        dev.wave.music.data.RomanizeMode.Only -> toast("Showing romanized lyrics only")
    }
}

/** Asks the provider the lyrics came from again, skipping anything cached. */
private fun AppController.refetchLyrics(song: Song, current: LyricsResult?) {
    val provider = current?.provider
    toast(if (provider != null) "Refetching from ${provider.label}…" else "Refetching lyrics…")
    scope.launch {
        val duration = player.ui.value.durationMs
        runCatching { wave.lyrics.refetch(song.videoId, provider, song.title, song.artist, duration) }
            .onSuccess { r ->
                if (r is LyricsResult.NotFound) {
                    toast("No lyrics found")
                } else {
                    wave.lyricsEdits.setOverride(song.videoId, r)
                    toast("Lyrics refetched")
                }
            }
            .onFailure { toast(it.message ?: "Couldn't refetch the lyrics") }
    }
}

// ---- Edit ----------------------------------------------------------------------------------------

/** The lyrics as text to change by hand; synced lyrics keep their [mm:ss.xx] times. */
fun AppController.showEditLyrics(song: Song, current: LyricsResult?) {
    val store = wave.lyricsEdits
    val hasOverride = store.get(song.videoId).override != null
    menus.showDialog {
        val colors = LocalWaveColors.current
        var text by remember { mutableStateOf(current?.let(LyricsEditStore::toEditableText).orEmpty()) }
        Text("Edit lyrics", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.content)
        Spacer(Modifier.height(6.dp))
        Text("Keep a line's [mm:ss.xx] time at its start to keep it in sync.", fontSize = 13.sp, color = colors.contentDim)
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 160.dp, max = 380.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(controlTint())
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            if (text.isEmpty()) Text("Type or paste lyrics", fontSize = 15.sp, color = colors.contentDim)
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                textStyle = TextStyle(fontFamily = dev.wave.music.ui.theme.Lexend, fontSize = 15.sp, lineHeight = 21.sp, color = colors.content),
                cursorBrush = SolidColor(colors.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (hasOverride) {
            Text(
                "Use the original lyrics",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.accent,
                modifier = Modifier
                    .padding(top = 10.dp)
                    .clip(CircleShape)
                    .clickable {
                        menus.dismissDialog()
                        store.setOverride(song.videoId, null)
                        toast("Back to the original lyrics")
                    }
                    .padding(vertical = 6.dp),
            )
        }
        DialogButtons("Save", text.isNotBlank(), onCancel = menus::dismissDialog, onConfirm = {
            menus.dismissDialog()
            store.setOverride(song.videoId, LyricsEditStore.parseEditedText(text))
            toast("Lyrics saved")
        })
    }
}

// ---- Offset ---------------------------------------------------------------------------------------

/** Shifts the lyrics up to 5 s either way, applied as it's moved. */
fun AppController.showLyricsOffset(song: Song) {
    val store = wave.lyricsEdits
    menus.showDialog {
        val colors = LocalWaveColors.current
        val edits by store.edits.collectAsState()
        val offset = edits[song.videoId]?.offsetMs ?: 0
        val max = LyricsEditStore.MAX_OFFSET_MS
        fun set(ms: Int) = store.setOffset(song.videoId, (ms / 100) * 100)
        Text("Lyrics offset", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.content)
        Spacer(Modifier.height(4.dp))
        Text("Positive shows each line sooner, negative later.", fontSize = 13.sp, color = colors.contentDim)
        Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
            Text(offsetLabel(offset), fontSize = 34.sp, fontWeight = FontWeight.Bold, color = colors.content)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconCircle(Icons.Minus, onClick = { set((offset - 100).coerceAtLeast(-max)) }, background = controlTint(), tint = colors.content, enabled = offset > -max)
            Spacer(Modifier.width(10.dp))
            PillSlider(
                value = (offset + max) / (2f * max),
                onValueChange = { f -> set((f * 2 * max - max).toInt()) },
                track = controlTint(),
                fill = colors.accent,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(10.dp))
            IconCircle(Icons.Plus, onClick = { set((offset + 100).coerceAtMost(max)) }, background = controlTint(), tint = colors.content, enabled = offset < max)
        }
        Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.End) {
            Text(
                "Reset",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (offset != 0) colors.contentDim else colors.contentDim.copy(alpha = 0.4f),
                modifier = Modifier.clip(CircleShape).clickable(enabled = offset != 0) { set(0) }.padding(horizontal = 16.dp, vertical = 10.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                "Done",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.onAccent,
                modifier = Modifier.clip(CircleShape).background(colors.accent).clickable(onClick = menus::dismissDialog).padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }
    }
}

// ---- Search ---------------------------------------------------------------------------------------

/** The song as a menu header row, at the top of each search dialog. */
@Composable
private fun SongHeader(song: Song) {
    val colors = LocalWaveColors.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        dev.wave.music.ui.components.Artwork(song.artUrl(), Modifier.size(52.dp), RoundedCornerShape(10.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = colors.content, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (song.artist.isNotBlank()) Text(song.artist, fontSize = 13.sp, color = colors.contentDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SearchField(label: String, value: String, onChange: (String) -> Unit) {
    val colors = LocalWaveColors.current
    Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.contentDim, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(controlTint())
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(fontFamily = dev.wave.music.ui.theme.Lexend, fontSize = 16.sp, color = colors.content),
            cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Step one: the title and artists to search for, filled in and editable. */
fun AppController.showLyricsSearch(song: Song) {
    menus.showDialog {
        var title by remember { mutableStateOf(song.title) }
        var artist by remember { mutableStateOf(song.artist) }
        SongHeader(song)
        Spacer(Modifier.height(18.dp))
        SearchField("Song title", title) { title = it }
        Spacer(Modifier.height(12.dp))
        SearchField("Artists", artist) { artist = it }
        DialogButtons("Search", title.isNotBlank(), onCancel = menus::dismissDialog, onConfirm = {
            showLyricsResults(song, title.trim(), artist.trim())
        })
    }
}

/** Step two: every provider's matches, filterable by timing, each with an Apply button. */
private fun AppController.showLyricsResults(song: Song, title: String, artist: String) {
    val hits = mutableStateListOf<LyricsHit>()
    val searching = mutableIntStateOf(1)
    val duration = player.ui.value.durationMs
    scope.launch {
        try {
            wave.lyrics.search(song.videoId, title, artist, duration) { hit -> scope.launch { hits += hit } }
        } finally {
            searching.intValue = 0
        }
    }
    menus.showDialog {
        val colors = LocalWaveColors.current
        var filter by remember { mutableStateOf<LyricsKind?>(null) }
        var expanded by remember { mutableStateOf<LyricsHit?>(null) }
        SongHeader(song.copy(title = title, artist = artist))
        Spacer(Modifier.height(14.dp))
        // A 2 × 2 grid of filters, each with how many results it holds.
        val options = listOf<Pair<LyricsKind?, String>>(null to "All") + LyricsKind.entries.map { it to it.label }
        options.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (kind, label) ->
                    val count = if (kind == null) hits.size else hits.count { it.result.kind == kind }
                    FilterPill(label, count, selected = filter == kind, modifier = Modifier.weight(1f)) { filter = kind }
                }
            }
        }
        val shown = hits.filter { filter == null || it.result.kind == filter }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (searching.intValue > 0) "Searching every provider…" else "${shown.size} ${if (shown.size == 1) "result" else "results"}",
                fontSize = 13.sp,
                color = colors.contentDim,
                modifier = Modifier.weight(1f),
            )
            if (searching.intValue > 0) CircularProgressIndicator(Modifier.size(16.dp), color = colors.content, strokeWidth = 2.dp)
        }
        LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = 380.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (shown.isEmpty() && searching.intValue == 0) {
                item { Text("Nothing found. Try a shorter title or fewer artists.", fontSize = 14.sp, color = colors.contentDim, modifier = Modifier.padding(vertical = 16.dp)) }
            }
            items(shown, key = { System.identityHashCode(it) }) { hit ->
                ResultCard(
                    hit = hit,
                    expanded = expanded === hit,
                    onToggle = { expanded = if (expanded === hit) null else hit },
                    onApply = {
                        menus.dismissDialog()
                        wave.lyricsEdits.setOverride(song.videoId, hit.result)
                        toast("Lyrics from ${hit.provider.label} applied")
                    },
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.End) {
            Text(
                "Close",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.contentDim,
                modifier = Modifier.clip(CircleShape).clickable(onClick = menus::dismissDialog).padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun FilterPill(label: String, count: Int, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalWaveColors.current
    val content = if (selected) colors.onAccent else colors.content
    Row(
        modifier
            .height(40.dp)
            .clip(CircleShape)
            .background(if (selected) colors.accent else controlTint())
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = content, maxLines = 1, modifier = Modifier.weight(1f))
        // The count, as a badge inside the pill.
        Box(
            Modifier
                .clip(CircleShape)
                .background(content.copy(alpha = 0.16f))
                .padding(horizontal = 9.dp, vertical = 3.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("$count", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = content)
        }
    }
}

@Composable
private fun ProviderBadge(provider: LyricsProvider) {
    val colors = LocalWaveColors.current
    Box(Modifier.size(40.dp).clip(CircleShape).background(controlTint()), contentAlignment = Alignment.Center) {
        when (provider) {
            LyricsProvider.YouTubeMusic -> Image(painterResource(dev.wave.music.R.drawable.ytm_logo), null, Modifier.size(22.dp))
            LyricsProvider.LrcLib -> WaveIcon(Icons.Lyrics, size = 20.dp, tint = colors.content)
            LyricsProvider.BetterLyrics -> WaveIcon(Icons.Sparkles, size = 20.dp, tint = colors.content)
            LyricsProvider.KuGou -> WaveIcon(Icons.AudioLines, size = 20.dp, tint = colors.content)
        }
    }
}

/** One result: provider and timing, a preview of the words (all of them when opened), stats, Apply. */
@Composable
private fun ResultCard(hit: LyricsHit, expanded: Boolean, onToggle: () -> Unit, onApply: () -> Unit) {
    val colors = LocalWaveColors.current
    val lines = hit.result.lines.filter { it.text.isNotBlank() }
    val chars = lines.sumOf { it.text.length }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(controlTint())
            .clickable(onClick = onToggle)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ProviderBadge(hit.provider)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(hit.provider.label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = colors.content)
                Text(hit.result.kind?.label.orEmpty(), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = colors.accent)
            }
            WaveIcon(if (expanded) Icons.ChevronUp else Icons.ChevronDown, size = 20.dp, tint = colors.contentDim)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            lines.take(if (expanded) lines.size else 3).joinToString("\n") { it.text },
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = colors.content.copy(alpha = 0.85f),
            maxLines = if (expanded) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${lines.size} lines, $chars chars", fontSize = 13.sp, color = colors.contentDim, modifier = Modifier.weight(1f))
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(colors.accent)
                    .clickable(onClick = onApply)
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WaveIcon(Icons.Check, size = 16.dp, tint = colors.onAccent)
                Spacer(Modifier.width(6.dp))
                Text("Apply", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.onAccent)
            }
        }
    }
}
