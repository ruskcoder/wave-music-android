package com.ruskcoder.wavemusic.data.align

import com.ruskcoder.wavemusic.data.LyricLine
import kotlin.math.abs
import kotlin.math.roundToInt

/** How sure the aligner is about an offset. */
enum class Confidence(val label: String) { High("High confidence"), Medium("Medium confidence"), Low("Low confidence") }

/**
 * An offset worked out from the audio: [offsetMs] is what to set (positive shows lines sooner),
 * from [anchors] lyric times matched to words heard, which agreed to within about [spreadMs].
 */
data class OffsetEstimate(val offsetMs: Int, val anchors: Int, val spreadMs: Int, val confidence: Confidence)

/**
 * Lines up the words whisper heard with the synced lyrics, and turns the time differences into
 * one offset.
 *
 * The lyrics' words and the heard words are matched in order (a longest common subsequence,
 * allowing near-miss spellings), so a word heard out of place doesn't count. Each matched word
 * with a time of its own in the lyrics (a line's first word, or every word in word-synced lyrics)
 * gives one difference; the median of those is the offset, so a few bad matches don't move it.
 */
internal object LyricsAligner {

    /** A lyric word, with its time when the lyrics give it one. */
    private class LyricToken(val norm: String, val timeMs: Long?)

    /** Differences further apart than this can't be the offset (it's capped at 15 s). */
    private const val MAX_SHIFT_MS = 16_500L

    fun normalize(word: String): String =
        word.lowercase().filter { it.isLetterOrDigit() }

    private fun tokens(lines: List<LyricLine>): List<LyricToken> = buildList {
        for (line in lines) {
            val time = line.timeMs ?: continue
            val words = line.words
            if (!words.isNullOrEmpty()) {
                // Pieces may be syllables: a word ends at a piece ending in a space. Each word is
                // timed from its first piece.
                val word = StringBuilder()
                var start = -1L
                for (w in words) {
                    if (word.isEmpty()) start = w.startMs
                    word.append(w.text)
                    if (w.text.endsWith(' ') || w === words.last()) {
                        word.split(' ').map(::normalize).filter { it.isNotEmpty() }.forEachIndexed { i, n ->
                            add(LyricToken(n, if (i == 0) start else null))
                        }
                        word.clear()
                    }
                }
            } else {
                line.text.split(' ', '-', '—').map(::normalize).filter { it.isNotEmpty() }.forEachIndexed { i, n ->
                    add(LyricToken(n, if (i == 0) time else null))
                }
            }
        }
    }

    private fun similar(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.length < 4 || b.length < 4 || abs(a.length - b.length) > 1) return false
        return editDistanceAtMostOne(a, b)
    }

    private fun editDistanceAtMostOne(a: String, b: String): Boolean {
        var i = 0
        var j = 0
        var edits = 0
        while (i < a.length && j < b.length) {
            if (a[i] == b[j]) {
                i++; j++
                continue
            }
            if (++edits > 1) return false
            when {
                a.length > b.length -> i++
                a.length < b.length -> j++
                else -> { i++; j++ }
            }
        }
        return edits + (a.length - i) + (b.length - j) <= 1
    }

    /**
     * Time differences (lyric time minus heard time) for the lyric words in [lines] matched to
     * [heard], whose times are already in song time.
     */
    fun differences(lines: List<LyricLine>, heard: List<HeardWord>): List<Long> {
        val lyric = tokens(lines)
        val words = heard.map { it to normalize(it.text) }.filter { it.second.isNotEmpty() }
        if (lyric.isEmpty() || words.isEmpty()) return emptyList()
        val n = lyric.size
        val m = words.size

        fun matches(i: Int, j: Int): Boolean {
            if (!similar(lyric[i].norm, words[j].second)) return false
            // A timed word heard far from its time is a different occurrence of it.
            val t = lyric[i].timeMs ?: return true
            return abs(t - words[j].first.startMs) <= MAX_SHIFT_MS
        }

        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                dp[i][j] = if (matches(i, j)) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
            }
        }
        val out = ArrayList<Long>()
        var i = 0
        var j = 0
        while (i < n && j < m) {
            when {
                matches(i, j) && dp[i][j] == dp[i + 1][j + 1] + 1 -> {
                    lyric[i].timeMs?.let { out += it - words[j].first.startMs }
                    i++; j++
                }
                dp[i + 1][j] >= dp[i][j + 1] -> i++
                else -> j++
            }
        }
        return out
    }

    /** One offset from all the differences found, or null when there are too few to trust. */
    fun estimate(differences: List<Long>): OffsetEstimate? {
        if (differences.size < 2) return null
        val sorted = differences.sorted()
        val median = sorted[sorted.size / 2]
        val spread = differences.map { abs(it - median) }.sorted().let { it[it.size / 2] }
        // Differences far from the median are mismatches: estimate again from the rest.
        val kept = differences.filter { abs(it - median) <= maxOf(600L, spread * 3) }.sorted()
        if (kept.size < 2) return null
        val offset = kept[kept.size / 2]
        val keptSpread = kept.map { abs(it - offset) }.sorted().let { it[it.size / 2] }
        val confidence = when {
            kept.size >= 5 && keptSpread <= 350 -> Confidence.High
            kept.size >= 3 && keptSpread <= 700 -> Confidence.Medium
            else -> Confidence.Low
        }
        // To the 0.1 s steps the offset control uses.
        val rounded = ((offset / 100.0).roundToInt() * 100)
        return OffsetEstimate(rounded, kept.size, keptSpread.toInt(), confidence)
    }

    /**
     * Stretches of the song worth listening to, best first: [lengthMs] long, placed to hold as
     * many timed lines as possible (with a margin either side for the offset to move them).
     */
    fun windows(lines: List<LyricLine>, durationMs: Long, lengthMs: Long, count: Int): List<LongRange> {
        val times = lines.filter { it.timeMs != null && normalize(it.text).isNotEmpty() }.map { it.timeMs!! }
        if (times.isEmpty()) return emptyList()
        val margin = 15_000L
        val candidates = times.map { t ->
            val start = (t - margin).coerceAtLeast(0)
            val end = if (durationMs > 0) (start + lengthMs).coerceAtMost(durationMs) else start + lengthMs
            val score = times.count { it in (start + margin)..(end - margin) }
            (start until end) to score
        }.sortedByDescending { it.second }
        val picked = ArrayList<LongRange>()
        for ((range, score) in candidates) {
            if (score < 2) break
            if (picked.none { it.first < range.last && range.first < it.last }) picked += range
            if (picked.size == count) break
        }
        return picked
    }

    /** The lyric lines inside [window] (with the margin), as a prompt priming whisper with them. */
    fun prompt(lines: List<LyricLine>, window: LongRange): String? {
        val text = lines.filter { l -> l.timeMs?.let { it in (window.first + 11_000)..(window.last - 11_000) } == true }
            .joinToString(" ") { it.text.trim() }
            .take(600)
        return text.ifBlank { null }
    }
}
