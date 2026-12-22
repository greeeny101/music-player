package io.github.greeeny101.musicplayer.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SongListTest {

    private fun row(artist: String?, title: String?, year: Int?, cover: String? = null) = SongList.Row(artist, title, year, cover)

    @Test
    fun `genres are kept, the first one given wins, and a song with only a genre counts`() {
        val entries = SongList.entries(
            listOf(
                SongList.Row("Depeche Mode", "Enjoy The Silence", 1990, null, genre = "New Wave & Synth-pop"),
                SongList.Row("Depeche Mode", "Enjoy The Silence", 2004, null, genre = "Dance & Electronic"),
                SongList.Row("Black Lace", "Agadoo", null, null, genre = "Party & Novelty"),
                SongList.Row("A-ha", "Take On Me", 1984, null),
            ),
            thisYear = 2026,
        ).associateBy { it.key }
        assertEquals("New Wave & Synth-pop", SongList.find(entries, "Depeche Mode", "Enjoy The Silence")!!.genre)
        assertEquals("Party & Novelty", SongList.find(entries, "Black Lace", "Agadoo")!!.genre)
        assertNull(SongList.find(entries, "A-ha", "Take On Me")!!.genre)
    }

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

    // ------------------------------------------------------------------ as a playlist (step 6b)

    private fun video(artist: String?, title: String?, year: Int?, id: String?, start: Int? = null, end: Int? = null, kind: String? = null) =
        SongList.Row(artist, title, year, null, id, start, end, kind)

    @Test
    fun `the playlist keeps the file's order, each song once`() {
        val entries = SongList.playlistEntries(
            listOf(
                video("The Killers", "Mr Brightside", 2004, "gGdGFtwCNBE"),
                video("A-ha", "Take On Me", 1985, "djV11Xbc914"),
                video("The Killers", "Mr. Brightside", 2008, "aaaaaaaaaaa"),
            ),
            thisYear = 2026,
        )
        assertEquals(listOf("Mr Brightside", "Take On Me"), entries.map { it.title })
        assertEquals("gGdGFtwCNBE", entries[0].videoId) // the first video stays: both are whole videos
        assertEquals("yt:gGdGFtwCNBE", entries[0].songId)
    }

    @Test
    fun `a whole video beats part of a mix, and the earliest year wins`() {
        val entries = SongList.playlistEntries(
            listOf(
                video("Wham!", "Last Christmas", 1990, "mmmmmmmmmmm", start = 600, end = 840, kind = "mix_segment"),
                video("Wham!", "Last Christmas", 1984, "E8gmARGvPlI", kind = "video"),
            ),
            thisYear = 2026,
        )
        val song = entries.single()
        assertEquals("E8gmARGvPlI", song.videoId)
        assertNull(song.startSec)
        assertEquals(1984, song.year)
        assertEquals("video", song.kind)
    }

    @Test
    fun `songs with no video wait to be found, and mixes with no artist are kept`() {
        val entries = SongList.playlistEntries(
            listOf(
                video("Bananarama", "Venus", 1986, null),
                video(null, "80s Megamix", null, "wwwwwwwwwww", kind = "whole_video"),
                video(null, null, null, null),
            ),
            thisYear = 2026,
        )
        assertEquals(2, entries.size)
        assertEquals("find:bananarama|venus", entries[0].songId)
        assertEquals("yt:wwwwwwwwwww", entries[1].songId)
        assertEquals("whole_video", entries[1].kind)
    }
}
