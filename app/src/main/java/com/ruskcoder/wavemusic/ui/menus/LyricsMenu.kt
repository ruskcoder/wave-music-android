package com.ruskcoder.wavemusic.ui.menus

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
import com.ruskcoder.wavemusic.data.LyricsEdit
import com.ruskcoder.wavemusic.data.LyricsEditStore
import com.ruskcoder.wavemusic.data.LyricsHit
import com.ruskcoder.wavemusic.data.LyricsKind
import com.ruskcoder.wavemusic.data.LyricsProvider
import com.ruskcoder.wavemusic.data.LyricsResult
import com.ruskcoder.wavemusic.data.Romanizer
import com.ruskcoder.wavemusic.data.Song
import com.ruskcoder.wavemusic.data.align.AutoOffsetState
import com.ruskcoder.wavemusic.data.align.ModelState
import com.ruskcoder.wavemusic.data.align.PlainSyncState
import com.ruskcoder.wavemusic.data.align.WhisperModelStore
import com.ruskcoder.wavemusic.data.kind
import com.ruskcoder.wavemusic.data.lines
import com.ruskcoder.wavemusic.ui.components.IconCircle
import com.ruskcoder.wavemusic.ui.components.Icons
import com.ruskcoder.wavemusic.ui.components.PillSlider
import com.ruskcoder.wavemusic.ui.components.WaveIcon
import com.ruskcoder.wavemusic.ui.components.artUrl
import com.ruskcoder.wavemusic.ui.components.controlTint
import com.ruskcoder.wavemusic.ui.nav.AppController
import com.ruskcoder.wavemusic.ui.theme.LocalWaveColors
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
                WaveIcon(Icons.Languages, size = 22.dp, tint = if (romanize != com.ruskcoder.wavemusic.data.RomanizeMode.Off) colors.accent else colors.content)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile(label = "Offset", detail = if (edit.offsetMs != 0) offsetLabel(edit.offsetMs) else null, onClick = { menus.dismiss(); showLyricsOffset(song) }) {
                WaveIcon(Icons.Clock, size = 22.dp, tint = colors.content)
            }
            Tile(label = "Search", onClick = { menus.dismiss(); showLyricsSearch(song) }) {
                WaveIcon(Icons.TextSearch, size = 22.dp, tint = colors.content)
            }
            // Plain lyrics (or a sync already under way for them): time them to the song.
            val syncRun by wave.plainSync.state.collectAsState()
            val syncing = syncRun?.takeIf { it.first == song.videoId }?.second
            if (current is LyricsResult.Plain || syncing != null) {
                Tile(
                    label = "Sync",
                    detail = when (syncing) {
                        is PlainSyncState.Working -> "Working…"
                        is PlainSyncState.Done -> "Ready"
                        else -> "Plain to synced"
                    },
                    onClick = { menus.dismiss(); showSyncLyrics(song) },
                ) {
                    WaveIcon(Icons.AudioLines, size = 22.dp, tint = if (syncing != null) colors.accent else colors.content)
                }
            }
        }
    }
}

/** Off → Both (romanized under each line) → Only (romanized in place) → Off, for every song. */
private fun AppController.cycleRomanize(current: LyricsResult?, mode: com.ruskcoder.wavemusic.data.RomanizeMode) {
    val store = wave.lyricsEdits
    val next = mode.next
    when {
        next != com.ruskcoder.wavemusic.data.RomanizeMode.Off && !Romanizer.available -> {
            toast("Romanizing needs Android 10 or later")
            return
        }
        else -> store.setRomanizeMode(next)
    }
    when (next) {
        com.ruskcoder.wavemusic.data.RomanizeMode.Off -> toast("Romanizing off")
        com.ruskcoder.wavemusic.data.RomanizeMode.Both -> toast(
            if (current != null && current.lines.none { Romanizer.needs(it.text) }) "Romanizing on (these lyrics are already in Latin letters)"
            else "Romanized lines show under each line",
        )
        com.ruskcoder.wavemusic.data.RomanizeMode.Only -> toast("Showing romanized lyrics only")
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
                textStyle = TextStyle(fontFamily = com.ruskcoder.wavemusic.ui.theme.Lexend, fontSize = 15.sp, lineHeight = 21.sp, color = colors.content),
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

/**
 * Shifts the lyrics up to 15 s either way, applied as it's moved. Below the control, Auto detect
 * listens to the song (with the opt-in speech model) and suggests an offset to apply.
 */
fun AppController.showLyricsOffset(song: Song) {
    val store = wave.lyricsEdits
    val auto = wave.autoOffset
    auto.onFinishedUnseen = { _, result ->
        when (result) {
            is AutoOffsetState.Found -> toast("Lyrics offset found: ${offsetLabel(result.estimate.offsetMs)}. Open Offset to apply it.")
            is AutoOffsetState.Failed -> toast("Couldn't detect the lyrics offset")
            else -> Unit
        }
    }
    menus.showDialog {
        val colors = LocalWaveColors.current
        val edits by store.edits.collectAsState()
        val offset = edits[song.videoId]?.offsetMs ?: 0
        val max = LyricsEditStore.MAX_OFFSET_MS
        fun set(ms: Int) = store.setOffset(song.videoId, (ms / 100) * 100)
        androidx.compose.runtime.DisposableEffect(song.videoId) {
            auto.watching = song.videoId
            onDispose { if (auto.watching == song.videoId) auto.watching = null }
        }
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
        Spacer(Modifier.height(18.dp))
        AutoDetectCard(song, offset, onApply = { set(it) })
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

/** The blue used for the "English only" notes. */
internal val InfoBlue = androidx.compose.ui.graphics.Color(0xFF3D8BFF)

/** Blue info icon and a note that auto-offset only understands English singing for now. */
@Composable
internal fun EnglishOnlyNote(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        WaveIcon(Icons.Info, size = 16.dp, tint = InfoBlue)
        Spacer(Modifier.width(8.dp))
        Text("Only works with English songs for now.", fontSize = 13.sp, lineHeight = 17.sp, color = InfoBlue)
    }
}

/** A small rounded action in the auto-detect card. [primary] fills it with the accent. */
@Composable
private fun CardButton(label: String, primary: Boolean, onClick: () -> Unit) {
    val colors = LocalWaveColors.current
    Text(
        label,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        color = if (primary) colors.onAccent else colors.content,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (primary) colors.accent else colors.content.copy(alpha = 0.1f))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
    )
}

/**
 * Auto detect, step by step: needs synced lyrics, then the speech model (downloaded only when
 * asked, with its size shown first), then Detect; while it listens it shows each step, and when
 * done the offset it found with how sure it is, to apply or try again.
 */
@Composable
private fun AppController.AutoDetectCard(song: Song, offset: Int, onApply: (Int) -> Unit) {
    val colors = LocalWaveColors.current
    val store = wave.lyricsEdits
    val models = wave.whisperModel
    val auto = wave.autoOffset
    val model by models.state.collectAsState()
    val shownPair by store.shown.collectAsState()
    val lyrics = shownPair?.takeIf { it.first == song.videoId }?.second
    val autoPair by auto.state.collectAsState()
    val job = autoPair?.takeIf { it.first == song.videoId }?.second

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(controlTint())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            WaveIcon(Icons.Sparkles, size = 18.dp, tint = colors.accent)
            Spacer(Modifier.width(8.dp))
            Text("Detect automatically", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.content)
        }
        val m = model
        when {
            m is ModelState.Unsupported ->
                Text("Not available on this phone.", fontSize = 13.sp, color = colors.contentDim)

            lyrics !is LyricsResult.Synced ->
                Text("Needs synced lyrics to line up. These lyrics are plain text.", fontSize = 13.sp, color = colors.contentDim)

            m !is ModelState.Ready ->
                ModelSetup(m, models, "Wave listens to part of the song on your phone and lines the lyrics up with the singing.")

            job is AutoOffsetState.Working -> {
                Text(job.step, fontSize = 13.sp, color = colors.contentDim)
                ProgressBar(job.fraction)
                CardButton("Cancel", primary = false) { auto.cancel() }
            }

            job is AutoOffsetState.Found -> {
                val e = job.estimate
                val low = e.confidence == com.ruskcoder.wavemusic.data.align.Confidence.Low
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(offsetLabel(e.offsetMs), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = colors.content)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "${e.confidence.label} · ${e.anchors} words matched",
                        fontSize = 13.sp,
                        color = if (low) colors.accent else colors.contentDim,
                        modifier = Modifier.padding(bottom = 3.dp),
                    )
                }
                if (low) {
                    Text("Few words lined up, so this may be off. Check it against the singing.", fontSize = 13.sp, lineHeight = 18.sp, color = colors.contentDim)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (offset == e.offsetMs) {
                        WaveIcon(Icons.Check, size = 16.dp, tint = colors.accent)
                        Spacer(Modifier.width(6.dp))
                        Text("Applied", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.accent)
                    } else {
                        CardButton("Apply", primary = true) { onApply(e.offsetMs) }
                    }
                    Spacer(Modifier.weight(1f))
                    CardButton("Detect again", primary = false) { startDetect(song, lyrics) }
                }
            }

            else -> {
                if (job is AutoOffsetState.Failed) {
                    Text(job.message, fontSize = 13.sp, lineHeight = 18.sp, color = colors.accent)
                } else {
                    Text(
                        "Listens to part of the song on your phone and lines the lyrics up with the singing. Takes a few seconds.",
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        color = colors.contentDim,
                    )
                }
                CardButton(if (job is AutoOffsetState.Failed) "Try again" else "Detect offset", primary = true) { startDetect(song, lyrics) }
            }
        }
        if (model !is ModelState.Unsupported) EnglishOnlyNote()
    }
}

private fun AppController.startDetect(song: Song, lyrics: LyricsResult.Synced) {
    wave.autoOffset.detect(song.videoId, lyrics.lines, player.ui.value.durationMs)
}

@Composable
private fun ProgressBar(fraction: Float?) {
    val colors = LocalWaveColors.current
    val mod = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape)
    if (fraction != null) {
        androidx.compose.material3.LinearProgressIndicator(
            progress = { fraction.coerceIn(0f, 1f) },
            modifier = mod,
            color = colors.accent,
            trackColor = colors.content.copy(alpha = 0.12f),
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
    } else {
        androidx.compose.material3.LinearProgressIndicator(
            modifier = mod,
            color = colors.accent,
            trackColor = colors.content.copy(alpha = 0.12f),
            gapSize = 0.dp,
        )
    }
}

// ---- Sync (plain to synced) -------------------------------------------------------------------------

/**
 * The speech model's download, for a feature that needs it: what it's for ([intro]) and its
 * size, Download, then progress with Cancel. Shown while the model isn't ready.
 */
@Composable
private fun ModelSetup(model: ModelState, models: WhisperModelStore, intro: String) {
    val colors = LocalWaveColors.current
    when (model) {
        is ModelState.Downloading -> {
            Text(
                "Downloading the speech model… " + (model.fraction?.let { "${(it * 100).toInt()}%" } ?: com.ruskcoder.wavemusic.ui.screens.formatBytes(model.bytes)),
                fontSize = 13.sp,
                color = colors.contentDim,
            )
            ProgressBar(model.fraction)
            CardButton("Cancel", primary = false) { models.cancel() }
        }
        else -> {
            Text(
                "$intro It needs a speech model first, a one-time ${WhisperModelStore.APPROX_SIZE_LABEL} download.",
                fontSize = 13.sp,
                lineHeight = 18.sp,
                color = colors.contentDim,
            )
            if (model is ModelState.Failed) Text(model.message, fontSize = 13.sp, color = colors.accent)
            CardButton(if (model is ModelState.Failed) "Try again" else "Download (${WhisperModelStore.APPROX_SIZE_LABEL})", primary = true) { models.download() }
        }
    }
}

private fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return String.format(Locale.US, "%d:%02d", s / 60, s % 60)
}

/**
 * Turns the song's plain lyrics into line-synced ones by listening to the whole song.
 *
 *  1. Intro: what it does, how long it takes, the English-only note (and the model download
 *     first, if it isn't on the phone).
 *  2. Working: each step, with progress through the song; it can be closed and carries on.
 *  3. Preview: every line with its new time (estimated ones dimmed), and how many were heard.
 *     Save keeps them as this song's lyrics (Edit's "Use the original lyrics" undoes it);
 *     Discard throws them away.
 */
fun AppController.showSyncLyrics(song: Song) {
    val sync = wave.plainSync
    sync.onFinishedUnseen = { _, result ->
        when (result) {
            is PlainSyncState.Done -> toast("Synced lyrics are ready. Open Sync to check and save them.")
            is PlainSyncState.Failed -> toast("Couldn't sync the lyrics")
            else -> Unit
        }
    }
    menus.showDialog {
        val colors = LocalWaveColors.current
        val store = wave.lyricsEdits
        val models = wave.whisperModel
        val model by models.state.collectAsState()
        val shownPair by store.shown.collectAsState()
        val lyrics = shownPair?.takeIf { it.first == song.videoId }?.second
        val runPair by sync.state.collectAsState()
        val run = runPair?.takeIf { it.first == song.videoId }?.second
        androidx.compose.runtime.DisposableEffect(song.videoId) {
            sync.watching = song.videoId
            onDispose { if (sync.watching == song.videoId) sync.watching = null }
        }
        fun begin(plain: LyricsResult.Plain) = sync.start(song.videoId, plain.lines.map { it.text }, player.ui.value.durationMs)

        Text("Sync lyrics", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.content)
        Spacer(Modifier.height(4.dp))
        Text("Times each line of these plain lyrics to the singing.", fontSize = 13.sp, color = colors.contentDim)
        Spacer(Modifier.height(14.dp))

        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(controlTint())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when {
                model is ModelState.Unsupported ->
                    Text("Not available on this phone.", fontSize = 13.sp, color = colors.contentDim)

                run is PlainSyncState.Working -> {
                    Text(run.step, fontSize = 13.sp, color = colors.contentDim)
                    ProgressBar(run.fraction)
                    Text("You can close this and keep listening; it carries on.", fontSize = 12.sp, color = colors.contentDim)
                    CardButton("Cancel", primary = false) { sync.cancel() }
                }

                run is PlainSyncState.Done -> {
                    Text(
                        "${run.heard} of ${run.lines.size} lines placed from the singing. The dimmed ones are estimated between them.",
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        color = colors.contentDim,
                    )
                    LazyColumn(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.content.copy(alpha = 0.06f))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(run.lines) { line ->
                            Row {
                                Text(
                                    clock(line.timeMs),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (line.heard) colors.accent else colors.contentDim,
                                    modifier = Modifier.width(44.dp),
                                )
                                Text(line.text, fontSize = 13.sp, lineHeight = 17.sp, color = if (line.heard) colors.content else colors.contentDim)
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CardButton("Save", primary = true) {
                            val source = (lyrics as? LyricsResult.Plain)?.source
                            store.setOverride(
                                song.videoId,
                                LyricsResult.Synced(run.lines.map { com.ruskcoder.wavemusic.data.LyricLine(it.timeMs, it.text) }, source),
                            )
                            sync.clear(song.videoId)
                            menus.dismissDialog()
                            toast("Synced lyrics saved. Fine-tune them with Offset or Edit.")
                        }
                        Spacer(Modifier.width(8.dp))
                        CardButton("Discard", primary = false) { sync.clear(song.videoId) }
                    }
                }

                lyrics is LyricsResult.Synced ->
                    Text("These lyrics are already synced.", fontSize = 13.sp, color = colors.contentDim)

                lyrics !is LyricsResult.Plain ->
                    Text("There are no lyrics showing for this song to sync.", fontSize = 13.sp, color = colors.contentDim)

                model !is ModelState.Ready ->
                    ModelSetup(model, models, "Wave listens to the whole song on your phone and times each line to the singing.")

                else -> {
                    if (run is PlainSyncState.Failed) {
                        Text(run.message, fontSize = 13.sp, lineHeight = 18.sp, color = colors.accent)
                    } else {
                        Text(
                            "Listens to the whole song on your phone and gives each line a start time. " +
                                "Takes about a minute or two, depending on the song's length. You'll see the result before anything is saved.",
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            color = colors.contentDim,
                        )
                    }
                    CardButton(if (run is PlainSyncState.Failed) "Try again" else "Start syncing", primary = true) { begin(lyrics) }
                }
            }
            if (model !is ModelState.Unsupported) EnglishOnlyNote()
        }
        Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.End) {
            Text(
                "Close",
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
        com.ruskcoder.wavemusic.ui.components.Artwork(song.artUrl(), Modifier.size(52.dp), RoundedCornerShape(10.dp))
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
            textStyle = TextStyle(fontFamily = com.ruskcoder.wavemusic.ui.theme.Lexend, fontSize = 16.sp, color = colors.content),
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
            LyricsProvider.YouTubeMusic -> Image(painterResource(com.ruskcoder.wavemusic.R.drawable.ytm_logo), null, Modifier.size(22.dp))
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
