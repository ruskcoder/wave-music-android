package com.ruskcoder.wavemusic.data.align

import kotlin.math.abs

/** A plain lyric line given a time: [heard] when words of it were matched in the audio, false when its time was estimated between its neighbours. */
data class TimedLine(val timeMs: Long, val text: String, val heard: Boolean)

/**
 * Gives every line of plain lyrics a start time from the words whisper heard across the whole
 * song.
 *
 * All the lyrics' words are matched in order to all the heard words (a longest common
 * subsequence, allowing near-miss spellings). A line that got enough of its words matched starts
 * when its first matched word was heard, moved back a little for each of its words before that
 * one. Lines with too little matched get times spread between the timed lines either side, in
 * proportion to how many words they have.
 */
internal object LineTimer {

    /** Roughly how long a sung word takes, for stepping back from a line's first matched word. */
    private const val WORD_MS = 320L
    /** Two lines never start closer together than this. */
    private const val MIN_GAP_MS = 400L

    private val sectionLabel = Regex("""^[\[(].*[])]$""")

    /** The lines worth timing: no blank lines or section labels like "[Chorus]". */
    fun usableLines(lines: List<String>): List<String> =
        lines.map { it.trim() }.filter { it.isNotEmpty() && !sectionLabel.matches(it) && LyricsAligner.normalize(it).isNotEmpty() }

    private fun wordsOf(line: String): List<String> =
        line.split(' ', '-', '—', ',').map(LyricsAligner::normalize).filter { it.isNotEmpty() }

    private fun similar(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.length < 4 || b.length < 4 || abs(a.length - b.length) > 1) return false
        var i = 0
        var j = 0
        var edits = 0
        while (i < a.length && j < b.length) {
            if (a[i] == b[j]) { i++; j++; continue }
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
     * Times for [lines] (already [usableLines]) from [heard] (in song time). Null when too few
     * lines could be placed to trust the rest.
     */
    fun time(lines: List<String>, heard: List<HeardWord>, durationMs: Long): List<TimedLine>? {
        // Every lyric word, with its line and its place in that line.
        data class Tok(val norm: String, val line: Int, val index: Int)
        val lyric = lines.flatMapIndexed { li, l -> wordsOf(l).mapIndexed { wi, w -> Tok(w, li, wi) } }
        val words = heard.map { it to LyricsAligner.normalize(it.text) }.filter { it.second.isNotEmpty() }
        if (lyric.isEmpty() || words.isEmpty()) return null
        val n = lyric.size
        val m = words.size

        // Longest common subsequence, in rolling-free full table: songs are a few hundred words
        // each side, so this stays well under a few MB.
        val dp = Array(n + 1) { ShortArray(m + 1) }
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                dp[i][j] = if (similar(lyric[i].norm, words[j].second)) (dp[i + 1][j + 1] + 1).toShort()
                else maxOf(dp[i + 1][j], dp[i][j + 1])
            }
        }
        // For each line, its matched words: (place in line, heard start, word length).
        val matched = Array(lines.size) { ArrayList<Pair<Int, Long>>() }
        var i = 0
        var j = 0
        while (i < n && j < m) {
            when {
                similar(lyric[i].norm, words[j].second) && dp[i][j].toInt() == dp[i + 1][j + 1] + 1 -> {
                    matched[lyric[i].line] += lyric[i].index to words[j].first.startMs
                    i++; j++
                }
                dp[i + 1][j] >= dp[i][j + 1] -> i++
                else -> j++
            }
        }

        // A line is placed when enough of it was heard: two words, or one word for a short line,
        // or one long word (short common words match all over the place).
        val anchors = arrayOfNulls<Long>(lines.size)
        for ((li, ms) in matched.withIndex()) {
            if (ms.isEmpty()) continue
            val count = wordsOf(lines[li]).size
            val longWord = ms.any { (idx, _) -> wordsOf(lines[li])[idx].length >= 5 }
            if (ms.size >= 2 || count <= 2 || longWord) {
                val (idx, t) = ms.first()
                anchors[li] = (t - idx * WORD_MS).coerceAtLeast(0)
            }
        }
        // Keep only anchors that go forward in time; one that jumps back is a bad match.
        var last = -1L
        for (li in anchors.indices) {
            val a = anchors[li] ?: continue
            if (a <= last) anchors[li] = null else last = a
        }
        val placed = anchors.count { it != null }
        if (placed < maxOf(2, lines.size / 5)) return null

        // Fill the gaps in proportion to word counts.
        val wordCount = lines.map { maxOf(1, wordsOf(it).size) }
        val times = LongArray(lines.size)
        val firstAnchor = anchors.indexOfFirst { it != null }
        val lastAnchor = anchors.indexOfLast { it != null }
        for (li in lines.indices) anchors[li]?.let { times[li] = it }
        // Before the first heard line: step back a line's words at a time.
        for (li in firstAnchor - 1 downTo 0) {
            times[li] = (times[li + 1] - wordCount[li] * WORD_MS - MIN_GAP_MS).coerceAtLeast(0)
        }
        // After the last heard line: step forward the same way, within the song.
        for (li in lastAnchor + 1 until lines.size) {
            val t = times[li - 1] + wordCount[li - 1] * WORD_MS + MIN_GAP_MS
            times[li] = if (durationMs > 0) t.coerceAtMost(durationMs - 1_000) else t
        }
        var a = firstAnchor
        while (a < lastAnchor) {
            val b = (a + 1..lastAnchor).first { anchors[it] != null }
            if (b > a + 1) {
                val span = times[b] - times[a]
                val weights = (a until b).map { wordCount[it] }
                val total = weights.sum().toFloat()
                var acc = 0
                for (li in a + 1 until b) {
                    acc += wordCount[li - 1]
                    times[li] = times[a] + (span * (acc / total)).toLong()
                }
            }
            a = b
        }
        // Always in order, with room between lines.
        for (li in 1 until times.size) {
            if (times[li] < times[li - 1] + MIN_GAP_MS) times[li] = times[li - 1] + MIN_GAP_MS
        }
        return lines.indices.map { TimedLine(times[it], lines[it], anchors[it] != null) }
    }
}
