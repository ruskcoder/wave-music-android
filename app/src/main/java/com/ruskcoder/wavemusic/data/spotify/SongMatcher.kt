package com.ruskcoder.wavemusic.data.spotify

import java.text.Normalizer
import kotlin.math.abs

/** What's compared when looking for the same recording on the other service. */
data class MatchSong(
    val title: String,
    val artists: List<String>,
    val album: String?,
    val durationMs: Long,
    val explicit: Boolean,
    val isVideo: Boolean = false,
)

/** [Sure]: safe to write to an account. [Likely]: fine to play. [No]: a different song. */
enum class MatchLevel { Sure, Likely, No }

data class MatchScore(val level: MatchLevel, val score: Double)

/**
 * Decides whether a YouTube song and a Spotify track are the same recording, from title, artists,
 * length and version words (live, remix, sped up...). YouTube gives no ISRC to compare.
 */
object SongMatcher {
    private val VERSIONS = mapOf(
        "live" to "live", "remix" to "remix", "rmx" to "remix", "mix" to "remix", "sped" to "sped", "nightcore" to "sped",
        "slowed" to "slowed", "reverb" to "slowed", "cover" to "cover", "karaoke" to "karaoke", "instrumental" to "instrumental",
        "acoustic" to "acoustic", "unplugged" to "acoustic", "stripped" to "acoustic", "demo" to "demo", "8d" to "8d",
        "mashup" to "mashup", "acapella" to "acapella", "extended" to "extended", "edit" to "edit", "orchestral" to "orchestral",
    )
    private val SAME_RECORDING = Regex("""original mix|album mix|single mix|stereo mix|mono mix""")
    private val BRACKETS = Regex("""\(([^)]*)\)|\[([^\]]*)]""")
    private val FEAT = Regex("""\s(?:feat\.?|ft\.?|featuring)\s.*$""")
    private val ARTIST_BREAK = Regex("""\s*[,&;]\s*|\s+(?:x|and|feat\.?|ft\.?)\s+""", RegexOption.IGNORE_CASE)

    fun plain(text: String): String = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFKD)
        .replace(Regex("""\p{M}+"""), "").replace("&", " and ")
        .replace(Regex("""['’`]"""), "").replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()

    /** The title's own words, and the versions it names in brackets or after a dash. */
    fun split(title: String): Pair<String, Set<String>> {
        val asides = BRACKETS.findAll(title).map { m -> m.groupValues[1].ifEmpty { m.groupValues[2] } }.toMutableList()
        var core = title.replace(BRACKETS, " ")
        val dash = core.lastIndexOf(" - ")
        if (dash > 0 && isAside(core.substring(dash + 3))) {
            asides += core.substring(dash + 3)
            core = core.substring(0, dash)
        }
        core = FEAT.replace(" ${core.trim().lowercase()}", "")
        val versions = asides.flatMap { plain(it).replace(SAME_RECORDING, "").split(' ') }.mapNotNull { VERSIONS[it] }.toMutableSet()
        // Outside brackets, only wording that ordinary titles don't use.
        val bare = plain(core)
        if (Regex("""\bsped up\b|\bnightcore\b""").containsMatchIn(bare)) versions += "sped"
        if (Regex("""\bkaraoke\b""").containsMatchIn(bare)) versions += "karaoke"
        return bare.ifEmpty { plain(title) } to versions
    }

    private fun isAside(tail: String) = plain(tail).split(' ').any {
        it in VERSIONS || it.startsWith("remaster") || it in setOf("version", "official", "single", "lyrics", "bonus", "deluxe")
    }

    private fun similar(a: String, b: String): Double {
        if (a == b) return 1.0
        val x = a.split(' ').toSet()
        val y = b.split(' ').toSet()
        return x.intersect(y).size.toDouble() / x.union(y).size
    }

    private fun names(artists: List<String>): Set<String> = artists.flatMap { it.split(ARTIST_BREAK) + it }
        .map { plain(it).removeSuffix(" topic").removeSuffix("vevo").trim() }.filter { it.isNotEmpty() }.toSet()

    /** Uploads are often titled "Artist - Song". */
    private fun withoutArtist(title: String, names: Set<String>): String =
        names.sortedByDescending { it.length }.firstOrNull { title.startsWith("$it ") }?.let { title.removePrefix("$it ") } ?: title

    fun score(a: MatchSong, b: MatchSong): MatchScore {
        val (titleA, versionsA) = split(a.title)
        val (titleB, versionsB) = split(b.title)
        val namesA = names(a.artists)
        val namesB = names(b.artists)
        val artist = namesA.intersect(namesB).isNotEmpty()
        val title = maxOf(similar(titleA, titleB), similar(withoutArtist(titleA, namesB), titleB), similar(titleA, withoutArtist(titleB, namesA)))
        val known = a.durationMs > 0 && b.durationMs > 0
        val apart = abs(a.durationMs - b.durationMs)
        // An upload by someone else can still name the artist in its title.
        val named = namesB.any { " $it " in " $titleA " } || namesA.any { " $it " in " $titleB " }
        // An edit or extended cut can be the nearest there is; any other version is another song.
        val differs = (versionsA - versionsB) + (versionsB - versionsA)
        val no = title < 0.5 || differs.any { it != "edit" && it != "extended" } || (known && apart > 30_000) ||
            (!artist && (!named || title < 0.99 || !known || apart > 2_000))
        if (no) return MatchScore(MatchLevel.No, title * 0.4)
        var score = 0.5 * title + (if (artist) 0.25 else 0.0)
        score += if (known) 0.25 * (1 - (apart / 15_000.0).coerceAtMost(1.0)) else 0.1
        if (a.album != null && b.album != null && similar(plain(a.album), plain(b.album)) > 0.6) score += 0.05
        if (a.explicit != b.explicit) score -= 0.06
        if (a.isVideo != b.isVideo) score -= 0.04
        val sure = title >= 0.85 && artist && known && apart <= 4_000 && differs.isEmpty() && a.explicit == b.explicit
        return MatchScore(if (sure) MatchLevel.Sure else if (score >= 0.6) MatchLevel.Likely else MatchLevel.No, score)
    }
}
