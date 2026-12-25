package com.ruskcoder.wavemusic.data.wrapped

import com.ruskcoder.wavemusic.data.ArtistRef
import com.ruskcoder.wavemusic.data.Song
import com.ruskcoder.wavemusic.data.plays.Listen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class WrappedStatsTest {
    private fun song(id: String, title: String, artist: String, artistId: String? = null) =
        Song(id, title, artist, 200, artists = listOf(ArtistRef(artistId, artist)))

    private fun listen(s: Song, at: LocalDateTime, queue: String? = null, min: Int = 3, counted: Boolean = true) =
        Listen(s, at.toEpochSecond(ZoneOffset.ofHours(-6)) * 1000, -360, min * 60_000L, counted, queue)

    private val noon = LocalDateTime.of(2026, 12, 3, 12, 0)

    @Test fun nothingCountedIsNoWrapped() {
        assertNull(WrappedStats.of(listOf(listen(song("a", "A", "X"), noon, counted = false)), 2026))
    }

    @Test fun audioAndVideoAreOneSong() {
        val s = WrappedStats.of(listOf(listen(song("a", "Hey", "X", "UC1"), noon), listen(song("b", "Hey (Official Video)", "x"), noon.plusHours(1))), 2026)!!
        assertEquals(1, s.songCount)
        assertEquals(2, s.songs[0].plays)
        assertEquals(1, s.artistCount)
        assertEquals("UC1", s.artists[0].id)
    }

    @Test fun skipsCountTowardsMinutesOnly() {
        val s = WrappedStats.of(listOf(listen(song("a", "A", "X"), noon), listen(song("b", "B", "Y"), noon, counted = false, min = 1)), 2026)!!
        assertEquals(4, s.minutes)
        assertEquals(1, s.plays)
    }

    @Test fun timesAreLocalToWhereItWasPlayed() {
        val s = WrappedStats.of(listOf(listen(song("a", "A", "X"), noon)), 2026)!!
        assertEquals(noon, s.firstAt)
        assertEquals(12, s.peakHour)
    }

    @Test fun onlyRealPlaylistsAreListed() {
        val a = song("a", "A", "X")
        val s = WrappedStats.of(listOf(listen(a, noon, "Gym"), listen(a, noon, "History"), listen(a, noon, "A radio"), listen(a, noon, "X"), listen(a, noon)), 2026)!!
        assertEquals(listOf("Gym"), s.queues.map { it.name })
    }

    @Test fun twinIsTheQuieterHalfOfTheDay() {
        val day = (0 until 8).map { listen(song("a", "A", "X"), noon.plusDays(it.toLong())) }
        val night = (0 until 6).map { listen(song("b", "B", "Y"), noon.plusDays(it.toLong()).withHour(23)) }
        val t = WrappedStats.of(day + night, 2026)!!.twin!!
        assertEquals(true, t.night)
        assertEquals("Y", t.topArtist.name)
        assertEquals("X", t.yourArtist.name)
        assertEquals(23, t.usualHour)
        assertEquals(0, t.sharedSongs)
        assertNull(WrappedStats.of(day, 2026)!!.twin)
    }

    @Test fun weeksUntilThereAreTwoMonths() {
        val a = song("a", "A", "X")
        assertEquals(listOf("Week 1", "Week 2"), WrappedStats.of(listOf(listen(a, noon), listen(a, noon.plusDays(8))), 2026)!!.eras.map { it.label })
        assertEquals(2, WrappedStats.of(listOf(listen(a, noon.minusMonths(1)), listen(a, noon)), 2026)!!.eras.size)
        assertEquals(0, WrappedStats.of(listOf(listen(a, noon)), 2026)!!.eras.size)
    }

    @Test fun ageComesFromTheMiddleOfThePlays() {
        val age = ListeningAge.of(listOf(2024 to 9, 2009 to 10, 1975 to 2), 2026)!!
        assertEquals(18, age.top)
        assertEquals(33, age.whole)
        assertEquals("late 2000s", age.era)
        assertNull(ListeningAge.of(listOf(2024 to 9), 2026))
    }

    @Test fun everyCreditedArtistCountsOnce() {
        val duet = Song("a", "A", "Arijit Singh, Neeti Mohan, Kumaar", 200, artists = listOf(ArtistRef("UC1", "Arijit Singh")))
        val plain = Song("b", "B", "Neeti Mohan, Arijit Singh, Arijit Singh", 200)
        val s = WrappedStats.of(listOf(listen(duet, noon), listen(plain, noon.plusHours(1))), 2026)!!
        assertEquals(mapOf("Arijit Singh" to 2, "Neeti Mohan" to 2, "Kumaar" to 1), s.artists.associate { it.name to it.plays })
        assertEquals("UC1", s.artists.first { it.name == "Arijit Singh" }.id)
        assertEquals(3, s.artistCount)
    }

    @Test fun oneUnlinkedNameHoldingSeveralIsSplit() {
        val joined = Song("a", "A", "Pritam, Kumaar", 200, artists = listOf(ArtistRef(null, "Pritam, Kumaar")))
        assertEquals(listOf("Pritam", "Kumaar"), WrappedStats.credits(joined).map { it.name })
    }

    @Test fun aNameWithItsOwnCommaStaysWhole() {
        val tyler = ArtistRef("UC2", "Tyler, The Creator")
        val linked = Song("a", "A", "Tyler, The Creator", 200, artists = listOf(tyler))
        val plain = Song("b", "B", "Tyler, The Creator, Kali Uchis", 200)
        val s = WrappedStats.of(listOf(listen(linked, noon), listen(plain, noon.plusHours(1))), 2026)!!
        assertEquals(mapOf("Tyler, The Creator" to 2, "Kali Uchis" to 1), s.artists.associate { it.name to it.plays })
    }
}
