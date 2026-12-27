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
        assertEquals("New Wave & Synth-pop", SongList.find(entries, null, "Depeche Mode", "Enjoy The Silence")!!.genre)
        assertEquals("Party & Novelty", SongList.find(entries, null, "Black Lace", "Agadoo")!!.genre)
        assertNull(SongList.find(entries, null, "A-ha", "Take On Me")!!.genre)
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
        val thriller = SongList.find(entries, null, "Michael Jackson", "Thriller")!!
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
        assertNull(SongList.find(entries, null, "Somebody", "Nothing"))
        assertNull(SongList.find(entries, null, "Time Traveller", "Future"))
        assertEquals(1986, SongList.find(entries, null, "Prince", "Kiss")?.year)
        assertNull(SongList.find(entries, null, "Prince", "Kiss")?.coverUrl)
    }

    @Test
    fun `a featured artist on the tablet still finds the list's song`() {
        val entries = SongList.entries(listOf(row("Mike Oldfield", "Moonlight Shadow", 1983)), thisYear = 2026).associateBy { it.key }
        assertEquals(1983, SongList.find(entries, null, "Mike Oldfield feat. Maggie Reilly", "Moonlight Shadow")?.year)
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
        val takeOnMe = SongList.find(entries, null, "a-ha", "Take On Me")!!
        assertEquals("djV11Xbc914", takeOnMe.videoId)
        assertNull(takeOnMe.videoEnd)
        assertEquals(1985, takeOnMe.year)
        // Only a part of a mix: it plays just that part.
        val africa = SongList.find(entries, null, "Toto", "Africa")!!
        assertEquals(229, africa.videoStart)
        assertEquals(520, africa.videoEnd)
        assertNull(SongList.find(entries, null, "Nobody", "Bad Id"))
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

    private fun listed(id: String, artist: String, title: String, year: Int? = null) = SongList.Row(artist, title, year, null, id = id)

    @Test
    fun `a song is found by its id first, then by artist and title`() {
        val index = SongList.index(
            SongList.entries(listOf(listed("djV11Xbc914", "a-ha", "Take On Me", 1984), listed("amazon:B1", "P!nk", "Get the Party Started", 2001)), 2026),
        )
        assertEquals(1984, SongList.find(index, "djV11Xbc914", "AHA", "Take On Me 7inch")!!.year)
        // The id wins over names that would find another song.
        assertEquals(2001, SongList.find(index, "amazon:B1", "a-ha", "Take On Me")!!.year)
        // An id the list doesn't have (any more): by name.
        assertEquals("djV11Xbc914", SongList.find(index, "goneFromList", "A-ha", "Take on Me")!!.listId)
        assertNull(SongList.find(index, "goneFromList", "Pink", "Get the Party Started"))
    }

    @Test
    fun `a song listed twice is found by either id, and known by the first`() {
        val index = SongList.index(
            SongList.entries(
                listOf(listed("p3tH4Ksu50o", "Paul Young", "Every Time You Go Away (Radio Edit)", 1985), listed("other", "Paul Young", "Every Time You Go Away", 1983)),
                2026,
            ),
        )
        for (id in listOf("p3tH4Ksu50o", "other")) {
            val entry = SongList.find(index, id, null, null)!!
            assertEquals("p3tH4Ksu50o", entry.listId)
            assertEquals(1983, entry.year)
        }
    }

    @Test
    fun `a song with only an id counts, and one that could break the saved ids is ignored`() {
        val entries = SongList.entries(listOf(listed("tablet:0123456789", "Black Lace", "Agadoo"), listed("not an id", "Prince", "Kiss", 1986)), 2026)
        assertEquals("tablet:0123456789", SongList.find(SongList.index(entries), null, "Black Lace", "Agadoo")!!.listId)
        assertNull(SongList.find(SongList.index(entries), null, "Prince", "Kiss")!!.listId)
    }

    @Test
    fun `two songs that share only the main artist keep their own ids`() {
        val rows = listOf(listed("queen", "Queen", "Under Pressure"), listed("both", "Queen & David Bowie", "Under Pressure"))
        for (order in listOf(rows, rows.reversed())) {
            val index = SongList.index(SongList.entries(order, 2026))
            assertEquals("both", SongList.find(index, "both", null, null)!!.listId)
            assertEquals("both", SongList.find(index, null, "Queen & David Bowie", "Under Pressure")!!.listId)
        }
    }

    // ---------------------------------------------------------------- files on a tablet

    @Test
    fun `files on a tablet get the details of their song, in the list or not`() {
        val rows = listOf(
            SongList.Row("a-ha", "Take on Me", 1985, null, videoId = "djV11Xbc914", genre = "Pop", id = "djV11Xbc914", tabletFiles = listOf("aa", "bb")),
            SongList.Row("Cher", "Believe", 1998, null, id = "tablet:1"),
        )
        val apart = listOf(SongList.Row("Sailor", "Girls Girls Girls", 1976, null, genre = "Pop", tabletFiles = listOf("cc")), SongList.Row(null, null, 1970, null, tabletFiles = listOf("dd")))
        val entries = SongList.entries(rows, 2026)
        val songs = SongList.tabletSongs(SongList.Contents(rows, 1, apart), entries, 2026)
        assertEquals(listOf("aa", "bb", "cc"), songs.map { it.fileId })
        assertEquals(listOf("djV11Xbc914", "djV11Xbc914", null), songs.map { it.listId })
        assertEquals(listOf(1985, 1985, 1976), songs.map { it.year })
        // The other's song never becomes a song of the list.
        assertEquals(2, SongList.playlistEntries(rows, 2026).size)
    }
}
