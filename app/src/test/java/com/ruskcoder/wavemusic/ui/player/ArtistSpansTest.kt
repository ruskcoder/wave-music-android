package com.ruskcoder.wavemusic.ui.player

import com.ruskcoder.wavemusic.data.ArtistRef
import org.junit.Assert.assertEquals
import org.junit.Test

class ArtistSpansTest {
    private fun spans(text: String, vararg artists: ArtistRef) =
        artistSpans(text, artists.toList()).map { text.substring(it.range) to it.artist.id }

    @Test fun eachLinkedArtistGetsItsOwnSpan() = assertEquals(
        listOf("Drake" to "1", "Future" to "2", "Tems" to "3"),
        spans("Drake, Future & Tems", ArtistRef("1", "Drake"), ArtistRef("2", "Future"), ArtistRef("3", "Tems")),
    )

    @Test fun commaInsideANameStaysWhole() = assertEquals(
        listOf("Tyler, The Creator" to "1", "Kali Uchis" to "2"),
        spans("Tyler, The Creator, Kali Uchis", ArtistRef("1", "Tyler, The Creator"), ArtistRef("2", "Kali Uchis")),
    )

    @Test fun shortNameDoesNotMatchInsideAnother() = assertEquals(
        listOf("Kanye" to "1", "Ye" to "2", "Ye Ali" to "3"),
        spans("Kanye, Ye, Ye Ali", ArtistRef("1", "Kanye"), ArtistRef("2", "Ye"), ArtistRef("3", "Ye Ali")),
    )

    @Test fun unlinkedArtistsAreFoundByName() {
        assertEquals(listOf("A" to "1", "Bob" to null), spans("A & Bob", ArtistRef("1", "A")))
        assertEquals(listOf("Bob" to null, "A" to "1"), spans("Bob & A", ArtistRef("1", "A")))
        assertEquals(listOf("A" to null, "B" to null), spans("A, B"))
        assertEquals(listOf("Simon & Garfunkel" to null), spans("Simon & Garfunkel"))
        assertEquals(emptyList<Any>(), spans(""))
    }

    @Test fun oneArtistSpelledDifferentlyKeepsItsLink() =
        assertEquals(listOf("Beyonce" to "1"), spans("Beyonce", ArtistRef("1", "Beyoncé")))
}
