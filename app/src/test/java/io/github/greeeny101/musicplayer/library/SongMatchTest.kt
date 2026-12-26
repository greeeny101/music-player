package io.github.greeeny101.musicplayer.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SongMatchTest {

    private fun sameSong(a: Pair<String, String>, b: Pair<String, String>) =
        SongMatch.keys(a.first, a.second).intersect(SongMatch.keys(b.first, b.second).toSet()).isNotEmpty()

    @Test
    fun `the same song written differently matches`() {
        assertTrue(sameSong("Guns N’ Roses" to "Sweet Child O’ Mine", "Guns N' Roses" to "Sweet Child O' Mine"))
        assertTrue(sameSong("Bananarama" to "Venus (Remastered 2007)", "Bananarama" to "Venus"))
        assertTrue(sameSong("The Police" to "Roxanne", "Police" to "Roxanne"))
        assertTrue(sameSong("Tina Turner & Eros Ramazzotti" to "Cose della vita", "Tina Turner" to "Cose Della Vita"))
        assertTrue(sameSong("Dr. Dre" to "Still D.R.E. ft. Snoop Dogg", "Dr Dre" to "Still DRE"))
        assertTrue(sameSong("Beyoncé" to "Halo", "Beyonce" to "Halo"))
        assertTrue(sameSong("A-ha" to "Take On Me - 2015 Remaster", "a-ha" to "Take on Me"))
    }

    @Test
    fun `different songs don't match`() {
        assertTrue(!sameSong("Bananarama" to "Venus", "Shocking Blue" to "Venus"))
        assertTrue(!sameSong("Toto" to "Africa", "Toto" to "Rosanna"))
    }

    @Test
    fun `hyphens inside names are kept`() {
        // " - Live" is a version, but "Re-Rewind" is part of the title.
        assertEquals("Re-Rewind", SongMatch.baseTitle("Re-Rewind"))
        assertEquals("Africa", SongMatch.baseTitle("Africa - Live"))
        assertEquals("Wherever I Lay My Hat - That's My Home", SongMatch.baseTitle("Wherever I Lay My Hat - That's My Home"))
    }

    @Test
    fun `artist and title from a file name`() {
        assertEquals("Bananarama" to "Venus", SongMatch.fromName("006. Bananarama - Venus"))
        assertEquals("a-ha" to "Take On Me", SongMatch.fromName("a-ha - Take On Me"))
        assertNull(SongMatch.fromName("Jay-Z"))
        assertNull(SongMatch.fromName("Untitled"))
    }

    @Test
    fun `the earliest matching year wins online`() {
        val c = listOf(
            SongMatch.Candidate("Venus", "Bananarama", 100, 1986),
            SongMatch.Candidate("Venus (Hellfire Club mix)", "Bananarama", 95, 1986),
            SongMatch.Candidate("Venus", "Bananarama", 98, 2007), // re-release
            SongMatch.Candidate("Venus", "Shocking Blue", 100, 1969), // a different song
            SongMatch.Candidate("Venus", "Bananarama", 40, 1950), // poor match
        )
        assertEquals(1986, SongMatch.earliestYear("Bananarama", "Venus", c, thisYear = 2026))
        assertNull(SongMatch.earliestYear("Bananarama", "Cruel Summer", c, thisYear = 2026))
    }

    @Test
    fun `a file with no artist is read by its name`() {
        assertEquals("Bananarama" to "Venus", SongMatch.artistAndTitle(null, "006. Bananarama - Venus"))
        assertEquals(null to "Track 07", SongMatch.artistAndTitle(" ", "Track 07"))
        assertEquals("Eurythmics" to "Here - There", SongMatch.artistAndTitle("Eurythmics", "Here - There"))
    }
}
