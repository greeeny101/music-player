package io.github.greeeny101.musicplayer.library

import io.github.greeeny101.musicplayer.model.Decade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The cases are the owner's real folders (December 2026). */
class SongInfoRulesTest {

    private fun analyse(album: String?, albumArtist: String?, folder: String, year: Int?, genre: String?) =
        SongInfoRules.analyse(album, albumArtist, folder, year, genre, thisYear = 2026)

    @Test
    fun `80s compilation tagged 2025 counts as 80s, from its name`() {
        val r = analyse(
            album = "80s Top Hits",
            albumArtist = "VA",
            folder = "Music/VA - 80s Top Hits - (2025)/VA - 80s Top Hits 2025/",
            year = 2025,
            genre = "Dance.Pop,Rock,Slow,80s",
        )
        assertEquals(Decade.EIGHTIES, r.decade)
        assertEquals(DecadeSource.NAME, r.source)
        assertNull("2025 is the compilation's year, not the song's", r.year)
        assertEquals("Dance Pop", r.genre)
    }

    @Test
    fun `an ordinary album keeps its year tag`() {
        val r = analyse("Out of the Blue", "Electric Light Orchestra", "Music/Electric_Light_Orchestra_-_Out_Of_The_Blue_(1977)/", 1977, "Rock")
        assertEquals(Decade.SEVENTIES, r.decade)
        assertEquals(DecadeSource.YEAR_TAG, r.source)
        assertEquals(1977, r.year)
    }

    @Test
    fun `best-ofs and compilations without a decade in the name get no decade`() {
        val queen = analyse("Greatest Hits I II & III", "Queen", "Music/Queen_-_Greatest_Hits_I_II_en_III_The_Platinum_Collection_flac/CD1/", 2000, "Rock")
        assertNull(queen.decade)
        assertEquals(DecadeSource.NONE, queen.source)
        assertNull(queen.year)

        val rockHeaven = analyse("Welcome To Rock Heaven Vol. 198", "VA", "Music/VA - Welcome To Rock Heaven Vol_ 198 (2025)/", 2025, "Rock")
        assertNull(rockHeaven.decade)

        // "1973-1980" spans two decades, so it isn't used.
        val disco = analyse("NOW That's What I Call An Era - Disco", "Various Artists", "Music/VA- NOW That_s What I Call An Era - Disco_ 1973-1980(2025)/", 2025, "Disco")
        assertNull(disco.decade)
        assertEquals("Disco", disco.genre)
    }

    @Test
    fun `a decade word in the genre tag is used when names have none`() {
        val r = analyse("Party", null, "Music/Party/", null, "Pop;70s")
        assertEquals(Decade.SEVENTIES, r.decade)
        assertEquals(DecadeSource.GENRE_TAG, r.source)
        assertEquals("Pop", r.genre)
    }

    @Test
    fun `a folder decade wins over a year that disagrees, and that year isn't shown`() {
        val r = analyse("Some Album", "Some Band", "Music/80s/Some Band/", 1979, null)
        assertEquals(Decade.EIGHTIES, r.decade)
        assertNull(r.year)
    }

    @Test
    fun `years in the future or nonsense are ignored`() {
        assertNull(analyse("Album", "Band", "Music/Band/", 2031, null).decade)
        assertNull(analyse("Album", "Band", "Music/Band/", 0, null).decade)
    }

    @Test
    fun `decade names`() {
        assertEquals(Decade.SEVENTIES, SongInfoRules.decadeIn("The Best of the 1970s"))
        assertEquals(Decade.EIGHTIES, SongInfoRules.decadeIn("Eighties Anthems"))
        assertEquals(Decade.EIGHTIES, SongInfoRules.decadeIn("80's Love Songs"))
        assertEquals(Decade.TWO_THOUSANDS, SongInfoRules.decadeIn("2000s Club Classics"))
        assertEquals(Decade.TWO_THOUSANDS, SongInfoRules.decadeIn("00s Party Anthems"))
        assertEquals(Decade.TWENTY_TENS, SongInfoRules.decadeIn("Hits of the 2010s"))
        assertEquals(Decade.SIXTIES, SongInfoRules.decadeIn("Fifties Rock"))
        assertNull("two decades", SongInfoRules.decadeIn("70s & 80s Hits"))
        assertNull(SongInfoRules.decadeIn("Welcome To Rock Heaven Vol_ 198 (2025)"))
        assertNull(SongInfoRules.decadeIn("Disco_ 1973-1980(2025)"))
        assertNull(SongInfoRules.decadeIn(null))
    }

    @Test
    fun `compilation detection`() {
        assertTrue(SongInfoRules.isCompilation("Anything", "Various Artists", null))
        assertTrue(SongInfoRules.isCompilation("Dignity - The Best Of Deacon Blue", "Deacon Blue", null))
        assertTrue(SongInfoRules.isCompilation(null, null, "Music/VA-Nu_Disco_Waves_Vol._13-16BIT-WEB-FLAC-2026-ROSiN/"))
        assertFalse(SongInfoRules.isCompilation("Out of the Blue", "Electric Light Orchestra", "Music/ELO/"))
    }

    @Test
    fun `genre tags are tidied to one genre`() {
        assertEquals("Dance Pop", SongInfoRules.cleanGenre("Dance.Pop,Rock,Slow,80s"))
        assertEquals("Hip-Hop", SongInfoRules.cleanGenre("hip hop"))
        assertEquals("Rock", SongInfoRules.cleanGenre("ROCK"))
        assertEquals("Pop", SongInfoRules.cleanGenre("POP"))
        assertEquals("R&B", SongInfoRules.cleanGenre("R&B/Soul"))
        assertEquals("Soul", SongInfoRules.cleanGenre("Slow;80s;Soul"))
        assertEquals("Synth-pop", SongInfoRules.cleanGenre("Synth-pop"))
        assertNull(SongInfoRules.cleanGenre("(13)"))
        assertNull(SongInfoRules.cleanGenre("Slow"))
        assertNull(SongInfoRules.cleanGenre(" "))
        assertNull(SongInfoRules.cleanGenre(null))
    }
}
