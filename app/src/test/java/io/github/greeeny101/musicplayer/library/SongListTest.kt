package io.github.greeeny101.musicplayer.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SongListTest {

    private fun row(artist: String?, title: String?, year: Int?, cover: String? = null) = SongList.Row(artist, title, year, cover)

    @Test
    fun `a song listed twice keeps the earliest year`() {
        val entries = SongList.entries(
            listOf(
                row("Michael Jackson", "Thriller", 2008, "https://example.org/thriller-2008"),
                row("Michael Jackson", "Thriller", 1982),
            ),
            thisYear = 2026,
        ).associateBy { it.key }
        val thriller = SongList.find(entries, "Michael Jackson", "Thriller")!!
        assertEquals(1982, thriller.year)
        assertEquals("https://example.org/thriller-2008", thriller.coverUrl) // the only cover there is
    }

    @Test
    fun `songs with nothing useful, or odd years, are left out`() {
        val entries = SongList.entries(
            listOf(
                row("Somebody", "Nothing", null),
                row(null, "No artist", 1990),
                row("Time Traveller", "Future", 2999),
                row("Prince", "Kiss", 1986, "not a link"),
            ),
            thisYear = 2026,
        ).associateBy { it.key }
        assertNull(SongList.find(entries, "Somebody", "Nothing"))
        assertNull(SongList.find(entries, "Time Traveller", "Future"))
        assertEquals(1986, SongList.find(entries, "Prince", "Kiss")?.year)
        assertNull(SongList.find(entries, "Prince", "Kiss")?.coverUrl)
    }

    @Test
    fun `a featured artist on the tablet still finds the list's song`() {
        val entries = SongList.entries(listOf(row("Mike Oldfield", "Moonlight Shadow", 1983)), thisYear = 2026).associateBy { it.key }
        assertEquals(1983, SongList.find(entries, "Mike Oldfield feat. Maggie Reilly", "Moonlight Shadow")?.year)
    }

    @Test
    fun `a song's YouTube video is kept, a whole video before part of a mix`() {
        val entries = SongList.entries(
            listOf(
                SongList.Row("a-ha", "Take On Me", null, null, videoId = "mixmixmix01", videoStart = 0, videoEnd = 229),
                SongList.Row("a-ha", "Take On Me", 1985, null, videoId = "djV11Xbc914"),
                SongList.Row("Toto", "Africa", null, null, videoId = "mixmixmix01", videoStart = 229, videoEnd = 520),
                SongList.Row("Nobody", "Bad Id", null, null, videoId = null),
            ),
            thisYear = 2026,
        ).associateBy { it.key }
        val takeOnMe = SongList.find(entries, "a-ha", "Take On Me")!!
        assertEquals("djV11Xbc914", takeOnMe.videoId)
        assertNull(takeOnMe.videoEnd)
        assertEquals(1985, takeOnMe.year)
        // Only a part of a mix: it plays just that part.
        val africa = SongList.find(entries, "Toto", "Africa")!!
        assertEquals(229, africa.videoStart)
        assertEquals(520, africa.videoEnd)
        assertNull(SongList.find(entries, "Nobody", "Bad Id"))
    }
}
