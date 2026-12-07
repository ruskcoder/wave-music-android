package com.ruskcoder.wavemusic.data.spotify

import com.ruskcoder.wavemusic.data.scrobble.Scrobbler
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotifyTest {
    private fun song(title: String, artist: String = "Daft Punk", seconds: Int = 200, explicit: Boolean = false, video: Boolean = false) =
        MatchSong(title, listOf(artist), null, seconds * 1000L, explicit, video)

    private fun level(a: MatchSong, b: MatchSong) = SongMatcher.score(a, b).level

    @Test fun sameRecording() = assertEquals(MatchLevel.Sure, level(song("One More Time"), song("One More Time", seconds = 202)))

    @Test fun decorationIsIgnored() {
        assertEquals(MatchLevel.Sure, level(song("Get Lucky (feat. Pharrell Williams & Nile Rodgers)"), song("Get Lucky")))
        assertEquals(MatchLevel.Sure, level(song("Aerodynamic - Remastered 2021"), song("Aerodynamic")))
        // The uploader isn't the artist here, so it can't be more than a guess.
        assertEquals(MatchLevel.Likely, level(song("Daft Punk - Aerodynamic (Official Audio)", "Some Uploader"), song("Aerodynamic")))
        assertEquals(MatchLevel.Sure, level(song("Déjà Vu", "Beyoncé"), song("Deja Vu", "Beyonce")))
    }

    @Test fun otherVersionsDontMatch() {
        listOf("One More Time (Live)", "One More Time - Remix", "One More Time (Sped Up)", "One More Time (Karaoke Version)", "One More Time sped up").forEach {
            assertEquals(it, MatchLevel.No, level(song(it), song("One More Time")))
        }
        assertEquals(MatchLevel.Sure, level(song("One More Time (Live)"), song("One More Time - Live")))
    }

    @Test fun wordsInTitlesArentVersions() {
        assertEquals(MatchLevel.Sure, level(song("Live Forever", "Oasis"), song("Live Forever", "Oasis")))
        assertEquals(emptySet<String>(), SongMatcher.split("Live and Let Die").second)
    }

    @Test fun differentSongs() {
        assertEquals(MatchLevel.No, level(song("Hello", "Adele"), song("Hello", "Lionel Richie")))
        assertEquals(MatchLevel.No, level(song("One More Time"), song("One More Time", seconds = 320)))
        assertEquals(MatchLevel.No, level(song("Around the World"), song("Voyager")))
    }

    @Test fun doubtfulIsOnlyLikely() {
        assertEquals(MatchLevel.Likely, level(song("One More Time"), song("One More Time", seconds = 212)))
        assertEquals(MatchLevel.Likely, level(song("One More Time", explicit = true), song("One More Time")))
    }

    @Test fun anotherScript() = assertEquals(MatchLevel.Sure, level(song("夜に駆ける", "YOASOBI"), song("夜に駆ける", "YOASOBI")))

    @Test fun playlistPage() {
        val page = SpotifyParser.playlist(
            JSONObject(
                """{"playlistV2":{"__typename":"Playlist","name":"Mix","uri":"spotify:playlist:p","format":"blend",
                "ownerV2":{"data":{"name":"Me","username":"me"}},"currentUserCapabilities":{"canEditItems":true},
                "images":{"items":[{"sources":[{"url":"big","width":640},{"url":"mid","width":300}]}]},
                "content":{"totalCount":3,"items":[
                {"uid":"u1","itemV2":{"data":{"uri":"spotify:track:t1","name":"Song","trackDuration":{"totalMilliseconds":1000},
                "artists":{"items":[{"profile":{"name":"A"}}]},"albumOfTrack":{"name":"Al","coverArt":{"sources":[{"url":"c","width":64}]}},
                "contentRating":{"label":"EXPLICIT"}}}},
                {"uid":"u2","itemV2":{"data":{"uri":"spotify:episode:e","name":"Talk"}}}]}}}""",
            ),
            0, "me",
        )
        assertEquals(1, page.tracks.size)
        val t = page.tracks.single()
        assertEquals(listOf("t1", "u1", "Al", "c"), listOf(t.id, t.uid, t.album, t.art))
        assertTrue(t.explicit && page.editable && page.owned)
        assertEquals("mid", page.art)
        // Counts what was sent, episodes too, so no song is skipped.
        assertEquals(2, page.nextOffset)
    }

    @Test fun likedSongsTakeTheUriBesideTheTrack() {
        val page = SpotifyParser.liked(
            JSONObject("""{"me":{"library":{"tracks":{"totalCount":1,"items":[{"track":{"_uri":"spotify:track:x","data":{"name":"N","duration":{"totalMilliseconds":5}}}}]}}}}"""),
            0,
        )
        assertEquals("x", page.tracks.single().id)
        assertEquals(null, page.nextOffset)
    }

    @Test fun signedOutHasNoProfile() = assertEquals(null, SpotifyParser.profile(JSONObject("""{"me":{"profile":null}}""")))

    @Test fun sessionCookie() {
        assertTrue(SpotifyAccount.hasSession("sp_t=1; sp_dc=abc"))
        assertFalse(SpotifyAccount.hasSession("sp_t=1; sp_dc="))
        assertFalse(SpotifyAccount.hasSession(null))
    }

    @Test fun playbackServicesAreBlocked() {
        assertTrue(SpotifySession.blocked("gew1-spclient.spotify.com", "/connect-state/v1/devices/x"))
        assertTrue(SpotifySession.blocked("gew1-spclient.spotify.com", "/gabo-receiver-service/v3/events"))
        assertTrue(SpotifySession.blocked("dealer.spotify.com", "/"))
        assertTrue(SpotifySession.blocked("notspotify.com", "/"))
        assertFalse(SpotifySession.blocked("api-partner.spotify.com", "/pathfinder/v2/query"))
    }

    @Test fun scrobbleRules() {
        assertTrue(Scrobbler.counts(100_000, 200_000))
        assertFalse(Scrobbler.counts(99_000, 200_000))
        assertTrue(Scrobbler.counts(240_000, 900_000))
        assertFalse(Scrobbler.counts(30_000, 30_000))
        assertEquals("f3b9bca0e6b3d0ba14d0cb3c0c4ca4a8".length, Scrobbler.signature(mapOf("b" to "2", "a" to "1"), "s").length)
        assertEquals(Scrobbler.signature(mapOf("b" to "2", "a" to "1"), "s"), Scrobbler.signature(mapOf("a" to "1", "b" to "2"), "s"))
    }
}
