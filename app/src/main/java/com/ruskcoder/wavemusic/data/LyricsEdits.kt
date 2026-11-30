package com.ruskcoder.wavemusic.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.util.Locale

/** How lyrics are timed: per word, per line, or not at all. */
enum class LyricsKind(val label: String) {
    WordSynced("Word sync"),
    Synced("Synced"),
    Plain("Plain"),
}

val LyricsResult.kind: LyricsKind?
    get() = when (this) {
        is LyricsResult.Synced -> if (wordSynced || lines.any { it.words != null }) LyricsKind.WordSynced else LyricsKind.Synced
        is LyricsResult.Plain -> LyricsKind.Plain
        LyricsResult.NotFound -> null
    }

val LyricsResult.lines: List<LyricLine>
    get() = when (this) {
        is LyricsResult.Synced -> lines
        is LyricsResult.Plain -> lines
        LyricsResult.NotFound -> emptyList()
    }

/** How romanized lyrics show, for every song: not at all, under the original, or in its place. */
enum class RomanizeMode(val label: String?) {
    Off(null),
    Both("Both"),
    Only("Only"),
    ;

    val next: RomanizeMode get() = entries[(ordinal + 1) % entries.size]
}

/**
 * What the user changed about one song's lyrics: lyrics they picked or edited in place of the
 * automatic ones ([override]), a timing [offsetMs] (positive shows lines sooner), and whether
 * they're shown [romanize]d.
 */
data class LyricsEdit(
    val override: LyricsResult? = null,
    val offsetMs: Int = 0,
    val romanize: Boolean = false,
) {
    val isEmpty: Boolean get() = override == null && offsetMs == 0 && !romanize
}

/**
 * Per-song lyrics edits, kept between launches (lyrics_edits.json). Also holds the lyrics the
 * lyrics page is showing now ([shown]), so its menu can act on them.
 */
class LyricsEditStore(context: Context, private val scope: CoroutineScope) {
    private val file = File(context.filesDir, "lyrics_edits.json")
    private val _edits = MutableStateFlow<Map<String, LyricsEdit>>(emptyMap())
    val edits: StateFlow<Map<String, LyricsEdit>> = _edits.asStateFlow()

    /** The song the lyrics page shows and the lyrics it shows for it (after any override). */
    val shown = MutableStateFlow<Pair<String, LyricsResult?>?>(null)

    private val prefs = context.getSharedPreferences("lyrics", Context.MODE_PRIVATE)

    private val _romanizeMode = MutableStateFlow(
        RomanizeMode.entries.firstOrNull { it.name == prefs.getString("romanize_mode", null) } ?: RomanizeMode.Off,
    )

    /** Romanizing, one setting for all songs (kept between launches). */
    val romanizeMode: StateFlow<RomanizeMode> = _romanizeMode.asStateFlow()

    fun setRomanizeMode(mode: RomanizeMode) {
        _romanizeMode.value = mode
        prefs.edit().putString("romanize_mode", mode.name).apply()
    }

    init {
        scope.launch(Dispatchers.IO) { read() }
    }

    fun get(videoId: String): LyricsEdit = _edits.value[videoId] ?: LyricsEdit()

    fun setOverride(videoId: String, result: LyricsResult?) = change(videoId) { it.copy(override = result) }

    fun setOffset(videoId: String, ms: Int) = change(videoId) { it.copy(offsetMs = ms.coerceIn(-MAX_OFFSET_MS, MAX_OFFSET_MS)) }

    fun setRomanize(videoId: String, on: Boolean) = change(videoId) { it.copy(romanize = on) }

    private fun change(videoId: String, transform: (LyricsEdit) -> LyricsEdit) {
        _edits.update { map ->
            val next = transform(map[videoId] ?: LyricsEdit())
            if (next.isEmpty) map - videoId else map + (videoId to next)
        }
        val snapshot = _edits.value
        scope.launch(Dispatchers.IO) { write(snapshot) }
    }

    @Synchronized
    private fun write(map: Map<String, LyricsEdit>) {
        val root = JSONObject()
        map.forEach { (id, e) ->
            val o = JSONObject().put("offset", e.offsetMs).put("romanize", e.romanize)
            e.override?.let { r ->
                val kind = r.kind ?: return@let
                val source = when (r) {
                    is LyricsResult.Synced -> r.source
                    is LyricsResult.Plain -> r.source
                    LyricsResult.NotFound -> null
                }
                o.put("override", JSONObject().put("kind", kind.name).put("source", source?.name).put("text", toStoredText(r)))
            }
            root.put(id, o)
        }
        val tmp = File(file.parentFile, "lyrics_edits.json.tmp")
        tmp.writeText(root.toString())
        tmp.renameTo(file)
    }

    private fun read() {
        if (!file.exists()) return
        runCatching {
            val root = JSONObject(file.readText())
            val map = HashMap<String, LyricsEdit>()
            root.keys().forEach { id ->
                val o = root.optJSONObject(id) ?: return@forEach
                val override = o.optJSONObject("override")?.let { ov ->
                    val source = LyricsProvider.entries.firstOrNull { it.name == ov.optString("source") }
                    val kind = LyricsKind.entries.firstOrNull { it.name == ov.optString("kind") } ?: LyricsKind.Plain
                    parseEditedText(ov.optString("text"), source).let { r ->
                        if (r is LyricsResult.Synced && kind == LyricsKind.WordSynced) r.copy(wordSynced = true) else r
                    }
                }
                map[id] = LyricsEdit(override, o.optInt("offset"), o.optBoolean("romanize"))
            }
            _edits.value = map
        }
    }

    companion object {
        const val MAX_OFFSET_MS = 15_000

        /** Lyrics as editable text: LRC lines ("[01:02.34]words") when synced, else plain lines. */
        fun toEditableText(result: LyricsResult): String = when (result) {
            is LyricsResult.Synced -> result.lines.joinToString("\n") { line ->
                val ms = line.timeMs ?: 0L
                String.format(Locale.US, "[%02d:%02d.%02d]%s", ms / 60_000, (ms / 1000) % 60, (ms % 1000) / 10, line.text)
            }
            is LyricsResult.Plain -> result.lines.joinToString("\n") { it.text }
            LyricsResult.NotFound -> ""
        }

        /**
         * Lyrics as saved on the phone: like [toEditableText], plus enhanced LRC word stamps on
         * word-synced lines ("<01:02.345>word "), with an end stamp wherever a word ends before the
         * next one starts. [parseEditedText] reads both.
         */
        fun toStoredText(result: LyricsResult): String {
            if (result !is LyricsResult.Synced || result.lines.none { it.words != null }) return toEditableText(result)
            return result.lines.joinToString("\n") { line ->
                val ms = line.timeMs ?: 0L
                val head = String.format(Locale.US, "[%02d:%02d.%02d]", ms / 60_000, (ms / 1000) % 60, (ms % 1000) / 10)
                val words = line.words ?: return@joinToString head + line.text
                head + words.mapIndexed { i, w ->
                    val next = words.getOrNull(i + 1)
                    wordStamp(w.startMs) + w.text + if (next == null || next.startMs != w.endMs) wordStamp(w.endMs) else ""
                }.joinToString("")
            }
        }

        private fun wordStamp(ms: Long) =
            String.format(Locale.US, "<%02d:%02d.%03d>", ms / 60_000, (ms / 1000) % 60, ms % 1000)

        /** Reads edited (or saved) text back: synced when any line has an LRC timestamp, plain otherwise. */
        fun parseEditedText(text: String, source: LyricsProvider? = null): LyricsResult {
            val synced = LyricsRepository.parseLrc(text)
            if (synced.isNotEmpty()) return LyricsResult.Synced(synced, source, wordSynced = synced.any { it.words != null })
            val lines = text.lines().map { LyricLine(null, it.trim()) }
            return if (lines.any { it.text.isNotBlank() }) LyricsResult.Plain(lines, source) else LyricsResult.NotFound
        }
    }
}
