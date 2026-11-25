package dev.wave.music.data

/**
 * A song or video. [videoId] is the YouTube video it plays. [artist] is the display line;
 * [artists] and [album] carry IDs for "Go to artist / album" when the song came from YouTube Music.
 * [thumbnailUrl] is square album art when known; otherwise the video thumbnail is used.
 */
data class Song(
    val videoId: String,
    val title: String,
    val artist: String,
    val durationSec: Int,
    val thumbnailUrl: String? = null,
    val artists: List<ArtistRef> = emptyList(),
    val album: AlbumRef? = null,
    val isVideo: Boolean = false,
    /** YouTube Music's per-entry ID inside a playlist; needed to remove the entry again. */
    val setVideoId: String? = null,
)

data class ArtistRef(val id: String?, val name: String)
data class AlbumRef(val id: String, val name: String)

data class Playlist(
    val id: String,
    val name: String,
    val songs: List<Song>,
) {
    val totalSec: Int get() = songs.sumOf { it.durationSec }
}

/**
 * Placeholder library until playlists are real. The video IDs are real official music videos,
 * so tapping a song plays it. Durations are approximate.
 */
object SampleLibrary {

    private val rickroll = Song("dQw4w9WgXcQ", "Never Gonna Give You Up", "Rick Astley", 213)
    private val despacito = Song("kJQP7kiw5Fk", "Despacito", "Luis Fonsi, Daddy Yankee", 282)
    private val shapeOfYou = Song("JGwWNGJdvx8", "Shape of You", "Ed Sheeran", 264)
    private val uptownFunk = Song("OPf0YbXqDm0", "Uptown Funk", "Mark Ronson, Bruno Mars", 271)
    private val bohemian = Song("fJ9rUzIMcZQ", "Bohemian Rhapsody", "Queen", 360)
    private val countingStars = Song("hT_nvWreIhg", "Counting Stars", "OneRepublic", 284)
    private val seeYouAgain = Song("RgKAFK5djSk", "See You Again", "Wiz Khalifa, Charlie Puth", 238)
    private val hello = Song("YQHsXMglC9A", "Hello", "Adele", 367)
    private val faded = Song("60ItHLz5WEA", "Faded", "Alan Walker", 213)
    private val thinkingOutLoud = Song("lp-EO5I60KA", "Thinking Out Loud", "Ed Sheeran", 297)
    private val shakeItOff = Song("nfWlot6h_JM", "Shake It Off", "Taylor Swift", 242)
    private val blankSpace = Song("e-ORhEE9VVg", "Blank Space", "Taylor Swift", 273)
    private val perfect = Song("2Vv-BfVoq4g", "Perfect", "Ed Sheeran", 280)
    private val someoneLikeYou = Song("hLQl3WQQoQ0", "Someone Like You", "Adele", 285)
    private val gangnam = Song("9bZkp7q19f0", "Gangnam Style", "PSY", 253)
    private val roar = Song("CevxZvSJLk8", "Roar", "Katy Perry", 270)
    private val sugar = Song("09R8_2nJtjg", "Sugar", "Maroon 5", 302)
    private val wakaWaka = Song("pRpeEdMmmQ0", "Waka Waka", "Shakira", 211)
    private val blindingLights = Song("4NRXx6U8ABQ", "Blinding Lights", "The Weeknd", 262)
    private val numb = Song("kXYiU_JCYtU", "Numb", "Linkin Park", 188)
    private val happy = Song("ZbZSe6N_BXs", "Happy", "Pharrell Williams", 240)
    private val hymn = Song("YykjpeuMNEk", "Hymn for the Weekend", "Coldplay", 260)
    private val loveTheWay = Song("uelHwf8o7_U", "Love The Way You Lie", "Eminem, Rihanna", 267)
    private val believer = Song("7wtfhZwyrcc", "Believer", "Imagine Dragons", 217)
    private val thunder = Song("fKopy74weus", "Thunder", "Imagine Dragons", 187)
    private val newRules = Song("k2qgadSvNyU", "New Rules", "Dua Lipa", 225)
    private val radioactive = Song("ktvTqknDobU", "Radioactive", "Imagine Dragons", 252)
    private val letHerGo = Song("RBumgq5yVrA", "Let Her Go", "Passenger", 255)

    val playlists: List<Playlist> = listOf(
        Playlist(
            "liked", "Liked songs",
            listOf(blindingLights, perfect, faded, hymn, seeYouAgain, believer, someoneLikeYou, uptownFunk),
        ),
        Playlist(
            "best", "best",
            listOf(
                uptownFunk, shapeOfYou, despacito, countingStars, blindingLights, sugar, hymn, believer,
                faded, newRules, seeYouAgain, roar, happy, thunder,
            ),
        ),
        Playlist("drive", "late night drive", listOf(blindingLights, faded, numb, radioactive, hymn, letHerGo)),
        Playlist("gym", "gym", listOf(believer, thunder, numb, radioactive, loveTheWay, uptownFunk, roar)),
        Playlist("focus", "focus", listOf(faded, hymn, letHerGo, perfect, thinkingOutLoud)),
        Playlist("pop", "pop hits", listOf(shapeOfYou, shakeItOff, blankSpace, newRules, roar, sugar, happy)),
        Playlist("throwbacks", "throwbacks", listOf(rickroll, gangnam, wakaWaka, bohemian, loveTheWay, numb)),
        Playlist("ballads", "ballads", listOf(hello, someoneLikeYou, perfect, thinkingOutLoud, letHerGo, seeYouAgain)),
        Playlist("party", "party", listOf(gangnam, despacito, uptownFunk, wakaWaka, happy, shakeItOff, sugar)),
        Playlist("rainy", "rainy days", listOf(someoneLikeYou, hello, letHerGo, faded)),
        Playlist("road", "road trip", listOf(countingStars, happy, wakaWaka, uptownFunk, bohemian, believer)),
    )

    fun find(id: String): Playlist? = playlists.firstOrNull { it.id == id }
}

/** "3h 1m 8s", "24m 5s". */
fun formatTotal(sec: Int): String {
    val h = sec / 3600
    val m = sec % 3600 / 60
    val s = sec % 60
    return if (h > 0) "${h}h ${m}m ${s}s" else "${m}m ${s}s"
}

/** "3:33". */
fun formatDuration(sec: Int): String = "%d:%02d".format(sec / 60, sec % 60)
