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
        assertEquals(Decade.FIFTIES, SongInfoRules.decadeIn("Fifties Rock"))
        assertEquals(Decade.FIFTIES, SongInfoRules.decadeIn("1950s Rock 'n' Roll"))
        assertEquals(Decade.FIFTIES, SongInfoRules.decadeIn("40s Swing"))
        assertEquals(Decade.SIXTIES, SongInfoRules.decadeIn("60s Gold"))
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

    // ------------------------------------------------------------------ earliest year wins (song list, online)

    @Test
    fun `the song list fills in songs with no decade`() {
        val r = SongInfoRules.choose(null, DecadeSource.NONE, null, listYear = 1986, onlineYear = null)
        assertEquals(Decade.EIGHTIES, r.decade)
        assertEquals(1986, r.year)
        assertEquals(YearSource.SONG_LIST, r.source)
    }

    @Test
    fun `an earlier list year moves a song out of a compilation's decade`() {
        // A 1979 song on an "80s Top Hits" compilation.
        val r = SongInfoRules.choose(Decade.EIGHTIES, DecadeSource.NAME, null, listYear = 1979, onlineYear = null)
        assertEquals(Decade.SEVENTIES, r.decade)
        assertEquals(1979, r.year)
    }

    @Test
    fun `a later list year is a re-release and loses`() {
        // Thriller is listed as 2008, on an 80s compilation.
        val r = SongInfoRules.choose(Decade.EIGHTIES, DecadeSource.NAME, null, listYear = 2008, onlineYear = null)
        assertEquals(Decade.EIGHTIES, r.decade)
        assertNull(r.year)
        // Against a year tag, the earlier one wins either way.
        assertEquals(1982, SongInfoRules.choose(Decade.EIGHTIES, DecadeSource.YEAR_TAG, 1982, 1992, null).year)
        assertEquals(1979, SongInfoRules.choose(Decade.EIGHTIES, DecadeSource.YEAR_TAG, 1982, 1979, null).year)
    }

    @Test
    fun `a list year in the same decade is shown`() {
        val r = SongInfoRules.choose(Decade.EIGHTIES, DecadeSource.NAME, null, listYear = 1984, onlineYear = null)
        assertEquals(Decade.EIGHTIES, r.decade)
        assertEquals(1984, r.year)
    }

    @Test
    fun `online years only fill gaps`() {
        assertEquals(Decade.NINETIES, SongInfoRules.choose(null, DecadeSource.NONE, null, null, onlineYear = 1994).decade)
        assertEquals(YearSource.ONLINE, SongInfoRules.choose(null, DecadeSource.NONE, null, null, 1994).source)
        // A folder-name decade is never overridden by the lookup.
        assertEquals(Decade.EIGHTIES, SongInfoRules.choose(Decade.EIGHTIES, DecadeSource.NAME, null, null, 1994).decade)
        assertNull(SongInfoRules.choose(null, DecadeSource.NONE, null, null, null).decade)
    }
}
