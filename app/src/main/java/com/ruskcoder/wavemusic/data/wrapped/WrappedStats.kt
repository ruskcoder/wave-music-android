package com.ruskcoder.wavemusic.data.wrapped

import com.ruskcoder.wavemusic.data.ArtistRef
import com.ruskcoder.wavemusic.data.Song
import com.ruskcoder.wavemusic.data.plays.Listen
import com.ruskcoder.wavemusic.ui.player.artistSpans
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.util.Locale

data class TopSong(val song: Song, val plays: Int, val minutes: Int, val firstAt: LocalDateTime, val topMonth: String)

data class TopArtist(val name: String, val id: String?, val plays: Int, val minutes: Int, val songs: List<Song>)

data class TopAlbum(val id: String?, val name: String, val artist: String, val plays: Int, val songs: List<Song>)

data class TopQueue(val name: String, val plays: Int, val covers: List<String>)

/**
 * The listener's other half: the same person at the other end of the day. Stands in for a match
 * with another listener, which would need everyone's plays in one place.
 */
data class Twin(
    val night: Boolean,
    val minutes: Int,
    val plays: Int,
    val usualHour: Int,
    val topArtist: TopArtist,
    /** The main half's favourite artist, to set beside the twin's. */
    val yourArtist: TopArtist,
    val sharedSongs: Int,
    val song: TopSong,
)

/** One stop of the time machine: a month, or a week while there aren't two months yet. */
data class Era(val label: String, val title: String, val song: TopSong, val minutes: Int)

data class WrappedStats(
    val year: Int,
    val minutes: Int,
    val plays: Int,
    val first: Song,
    val firstAt: LocalDateTime,
    val songCount: Int,
    val artistCount: Int,
    val albumCount: Int,
    val songs: List<TopSong>,
    val artists: List<TopArtist>,
    val albums: List<TopAlbum>,
    val queues: List<TopQueue>,
    val queueCount: Int,
    val peakHour: Int,
    val twin: Twin?,
    val eras: List<Era>,
) {
    /** Covers for the countdown's wall, most played first. */
    val covers: List<String> get() = songs.mapNotNull { it.song.thumbnailUrl }.distinct()

    companion object {
        /** Lists the app names itself rather than ones someone made. */
        private val NOT_PLAYLISTS = setOf("", "queue", "history", "search", "search results", "test playback", "home", "downloads", "your top songs", "wrapped")

        private val EXTRAS = Regex("""\s*[(\[][^)\]]*(official|video|audio|lyric|visuali[sz]er|remaster|\bhd\b|\b4k\b)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE)

        fun of(all: List<Listen>, year: Int): WrappedStats? {
            val listens = all.filter { it.counted && it.song.title.isNotBlank() }.sortedBy { it.startedAtMs }
            if (listens.isEmpty()) return null
            val first = listens.first()
            val songs = topSongs(listens)
            val artists = topArtists(listens)
            val albums = listens.filter { it.song.album != null }.groupBy { it.song.album!!.name.lowercase() + "|" + mainArtist(it.song).lowercase() }
            val queues = listens.filter { isPlaylist(it.queueName, it.song) }.groupBy { it.queueName!!.trim() }
            return WrappedStats(
                year = year,
                minutes = minutes(all),
                plays = listens.size,
                first = first.song,
                firstAt = first.at,
                songCount = songs.size,
                artistCount = artists.size,
                albumCount = albums.size,
                songs = songs,
                artists = artists,
                albums = albums.values.sortedByDescending { it.size }.take(5).map { ls ->
                    val s = ls.last().song
                    TopAlbum(s.album!!.id, s.album.name, mainArtist(s), ls.size, topSongs(ls).map { it.song })
                },
                queues = queues.entries.sortedByDescending { it.value.size }.take(3).map { (name, ls) ->
                    TopQueue(name, ls.size, topSongs(ls).mapNotNull { it.song.thumbnailUrl }.distinct().take(4))
                },
                queueCount = queues.size,
                peakHour = peakHour(listens),
                twin = twin(listens),
                eras = eras(listens),
            )
        }

        private val Listen.at: LocalDateTime
            get() = LocalDateTime.ofEpochSecond(Math.floorDiv(startedAtMs, 1000L) + tzOffsetMin * 60L, 0, ZoneOffset.UTC)

        private fun minutes(ls: List<Listen>) = (ls.sumOf { it.heardMs } / 60_000).toInt()

        internal fun mainArtist(s: Song): String = s.artists.firstOrNull()?.name ?: s.artist.substringBefore(" • ").substringBefore(", ").substringBefore(" & ").trim()

        /** A song's audio and video are different IDs on YouTube but one song here. */
        internal fun songKey(s: Song): String = s.title.replace(EXTRAS, "").trim().lowercase() + "|" + mainArtist(s).lowercase()

        private fun isPlaylist(name: String?, s: Song): Boolean {
            val n = name?.trim()?.lowercase() ?: return false
            return n !in NOT_PLAYLISTS && !n.endsWith("radio") && n != s.title.lowercase() && n != s.album?.name?.lowercase() && n != mainArtist(s).lowercase()
        }

        private fun topSongs(ls: List<Listen>): List<TopSong> = ls.groupBy { songKey(it.song) }.values.map { g ->
            // The upload played most often stands for the song.
            val song = g.groupBy { it.song.videoId }.maxBy { it.value.size }.value.last().song
            val month = g.groupBy { it.at.month }.maxBy { it.value.size }.key
            TopSong(song, g.size, minutes(g), g.first().at, month.getDisplayName(TextStyle.FULL, Locale.getDefault()))
        }.sortedWith(compareByDescending<TopSong> { it.plays }.thenByDescending { it.minutes }.thenBy { it.firstAt })

        /** Everyone a song names, each once: YouTube often links only some of them, or none. */
        internal fun credits(s: Song, whole: List<ArtistRef> = emptyList()): List<ArtistRef> {
            val line = s.artist.substringBefore(" • ")
            // A linked name can itself be several run together; one with a comma of its own stays.
            val linked = s.artists.filter { it.name.isNotBlank() && (it.id != null || ',' !in it.name) }
            val named = artistSpans(line, linked + whole.filter { line.contains(it.name, ignoreCase = true) }).map { it.artist }
            return (linked + named).map { ArtistRef(it.id, it.name.trim()) }.filter { it.name.isNotEmpty() }.sortedBy { it.id == null }.distinctBy { it.name.lowercase() }
                .ifEmpty { listOf(ArtistRef(null, mainArtist(s))).filter { it.name.isNotEmpty() } }
        }

        private fun topArtists(ls: List<Listen>): List<TopArtist> {
            val by = LinkedHashMap<String, MutableList<Listen>>()
            val names = HashMap<String, String>()
            val ids = HashMap<String, String>()
            // Names that have a comma of their own ("Tyler, The Creator"), as linked by YouTube somewhere.
            val whole = ls.flatMap { it.song.artists }.filter { it.id != null && ',' in it.name }.distinctBy { it.name.lowercase() }
            ls.forEach { l ->
                credits(l.song, whole).distinctBy { it.name.lowercase() }.forEach { (id, name) ->
                    val key = name.lowercase()
                    by.getOrPut(key) { ArrayList() }.add(l)
                    names.putIfAbsent(key, name)
                    if (id != null) ids.putIfAbsent(key, id)
                }
            }
            return by.map { (k, g) -> TopArtist(names.getValue(k), ids[k], g.size, minutes(g), topSongs(g).map { it.song }) }
                .sortedWith(compareByDescending<TopArtist> { it.minutes }.thenByDescending { it.plays }.thenBy { it.name })
        }

        private fun peakHour(ls: List<Listen>): Int = ls.groupingBy { it.at.hour }.eachCount().entries.sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenBy { it.key }).first().key

        private fun twin(ls: List<Listen>): Twin? {
            val (night, day) = ls.partition { it.at.hour >= 18 || it.at.hour < 5 }
            val other = if (night.size <= day.size) night else day
            val main = if (night.size <= day.size) day else night
            if (other.size < 5) return null
            val songs = topSongs(other)
            val mine = topSongs(main).associateBy { songKey(it.song) }
            // Their song: played most by them over you, so it isn't just the top song again.
            val song = songs.maxBy { it.plays * 2 - (mine[songKey(it.song)]?.plays ?: 0) * 3 }
            val artist = topArtists(other).firstOrNull() ?: return null
            val ours = topArtists(main).firstOrNull { it.name != artist.name } ?: return null
            return Twin(other === night, minutes(other), other.size, peakHour(other), artist, ours, songs.count { songKey(it.song) in mine }, song)
        }

        private fun eras(ls: List<Listen>): List<Era> {
            val months = ls.groupBy { it.at.toLocalDate().withDayOfMonth(1) }.toSortedMap()
            if (months.size >= 2) {
                return months.map { (d, g) ->
                    val name = d.month.getDisplayName(TextStyle.FULL, Locale.getDefault())
                    Era(d.month.getDisplayName(TextStyle.SHORT, Locale.getDefault()), name, topSongs(g).first(), minutes(g))
                }
            }
            val start = ls.first().at.toLocalDate()
            val weeks = ls.groupBy { java.time.temporal.ChronoUnit.DAYS.between(start, it.at.toLocalDate()) / 7 }.toSortedMap()
            if (weeks.size < 2) return emptyList()
            return weeks.map { (w, g) -> Era("Week ${w + 1}", "Week ${w + 1}", topSongs(g).first(), minutes(g)) }
        }
    }
}

/** The year whose taste the songs match: the listener would have been 16 when they came out. */
data class ListeningAge(val top: Int, val whole: Int, val era: String) {
    companion object {
        /** [years] are release years, most played first, each with its plays. */
        fun of(years: List<Pair<Int, Int>>, now: Int): ListeningAge? {
            if (years.size < 3) return null
            val sorted = years.sortedBy { it.first }
            val half = sorted.sumOf { it.second } / 2.0
            var seen = 0
            val middle = sorted.first { seen += it.second; seen >= half }.first
            fun age(year: Int) = (now - year + 16).coerceIn(16, 100)
            val part = when (middle % 10) { in 0..3 -> "early"; in 4..6 -> "mid"; else -> "late" }
            return ListeningAge(age(years.first().first), age(middle), "$part ${middle / 10 * 10}s")
        }
    }
}
