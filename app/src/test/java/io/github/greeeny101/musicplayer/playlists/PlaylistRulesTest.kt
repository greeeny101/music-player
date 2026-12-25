package io.github.greeeny101.musicplayer.playlists

import io.github.greeeny101.musicplayer.data.PlaylistSongEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PlaylistRulesTest {

    @Test
    fun `songs with no year get the song list's year, and years already there stay`() {
        val years = mapOf(("Roy Orbison" to "Crying") to 1961, ("Coldplay" to "Amazing Day") to 2015)
        val entries = listOf(
            PlaylistSongEntity(1, 0, "find:a", title = "Crying", artist = "Roy Orbison"),
            PlaylistSongEntity(1, 1, "find:b", title = "Amazing Day", artist = "Coldplay", year = 2016),
            PlaylistSongEntity(1, 2, "find:c", title = "Unknown Song", artist = "Nobody"),
            PlaylistSongEntity(1, 3, "42"),
        )
        val filled = PlaylistRules.fillYears(entries) { artist, title -> years[artist to title] }!!
        assertEquals(listOf(1961, 2016, null, null), filled.map { it.year })
        assertEquals(entries.map { it.songId }, filled.map { it.songId })
    }

    @Test
    fun `importing again keeps videos found and Not on YouTube marks, but a video in the file wins`() {
        val before = listOf(
            PlaylistSongEntity(3, 0, "find:found", videoId = "abc"),
            PlaylistSongEntity(3, 1, "find:missing", kind = PlaylistEntries.NOT_ON_YOUTUBE),
            PlaylistSongEntity(3, 2, "find:replaced", videoId = "old"),
            PlaylistSongEntity(3, 3, "find:waiting"),
        )
        val rows = listOf(
            PlaylistSongEntity(3, 0, "find:new"),
            PlaylistSongEntity(3, 1, "find:waiting"),
            PlaylistSongEntity(3, 2, "find:replaced", videoId = "new", startSec = 30),
            PlaylistSongEntity(3, 3, "find:missing"),
            PlaylistSongEntity(3, 4, "find:found", year = 1984),
        )
        val kept = PlaylistRules.keepFound(rows, before).associateBy { it.songId }
        assertEquals("abc", kept.getValue("find:found").videoId)
        assertEquals(1984, kept.getValue("find:found").year)
        assertEquals(PlaylistEntries.NOT_ON_YOUTUBE, kept.getValue("find:missing").kind)
        assertEquals("new", kept.getValue("find:replaced").videoId)
        assertEquals(30, kept.getValue("find:replaced").startSec)
        assertNull(kept.getValue("find:waiting").videoId)
        assertNull(kept.getValue("find:waiting").kind)
        assertNull(kept.getValue("find:new").videoId)
        assertEquals(rows.map { it.songId }, PlaylistRules.keepFound(rows, before).map { it.songId })
    }

    @Test
    fun `a video chosen in a playlist also goes to the same song in the song list, unless the list has another one`() {
        val songList = listOf(
            PlaylistSongEntity(9, 0, "find:toto|africa", title = "Africa", artist = "Toto"),
            PlaylistSongEntity(9, 1, "find:abba|sos", title = "SOS (Remastered)", artist = "ABBA", kind = PlaylistEntries.NOT_ON_YOUTUBE),
            PlaylistSongEntity(9, 2, "yt:bad", title = "Venus", artist = "Bananarama", videoId = "bad"),
            PlaylistSongEntity(9, 3, "yt:good", title = "Maria", artist = "Blondie", videoId = "good"),
            PlaylistSongEntity(9, 4, "yt:long@90", title = "Fame", artist = "Irene Cara", videoId = "long", startSec = 90),
        )
        fun chosen(song: PlaylistSongEntity) = PlaylistRules.alsoChosen(song, songList)

        // The same song to find, by its id or only by its names; "Not on YouTube" counts as having no video.
        assertEquals(listOf("find:toto|africa"), chosen(PlaylistSongEntity(1, 0, "find:toto|africa", title = "Africa", artist = "Toto")))
        assertEquals(listOf("find:abba|sos"), chosen(PlaylistSongEntity(1, 0, "yt:x", title = "SOS", artist = "Abba", videoId = "x")))
        // The list plays the very video that was replaced.
        assertEquals(listOf("yt:bad"), chosen(PlaylistSongEntity(1, 0, "yt:bad", title = "Venus (Official Video)", artist = "Bananarama", videoId = "bad")))
        // The list has another video for the song, or plays another part of the same one.
        assertEquals(emptyList<String>(), chosen(PlaylistSongEntity(1, 0, "yt:other", title = "Maria", artist = "Blondie", videoId = "other")))
        assertEquals(emptyList<String>(), chosen(PlaylistSongEntity(1, 0, "yt:long@30", title = "Flashdance", artist = "Irene Cara", videoId = "long", startSec = 30)))
        // A song with no names only matches by its id or video, not every song with none.
        assertEquals(emptyList<String>(), chosen(PlaylistSongEntity(1, 0, "yt:y", videoId = "y")))
    }

    @Test
    fun `filling years reports no change when nothing matched`() {
        val entries = listOf(PlaylistSongEntity(1, 0, "find:c", title = "Unknown Song", artist = "Nobody"))
        assertNull(PlaylistRules.fillYears(entries) { _, _ -> null })
    }

    @Test
    fun `day of the year is month times 100 plus day`() {
        assertEquals(1201, PlaylistRules.dayOf(LocalDate.of(2026, 12, 1)))
        assertEquals(106, PlaylistRules.dayOf(LocalDate.of(2027, 1, 6)))
    }

    @Test
    fun `dates within one year include both ends`() {
        assertTrue(PlaylistRules.inDates(1201, 1231, 1201))
        assertTrue(PlaylistRules.inDates(1201, 1231, 1225))
        assertTrue(PlaylistRules.inDates(1201, 1231, 1231))
        assertFalse(PlaylistRules.inDates(1201, 1231, 1130))
        assertFalse(PlaylistRules.inDates(1201, 1231, 101))
    }

    @Test
    fun `dates can cross New Year`() {
        assertTrue(PlaylistRules.inDates(1215, 106, 1215))
        assertTrue(PlaylistRules.inDates(1215, 106, 1231))
        assertTrue(PlaylistRules.inDates(1215, 106, 101))
        assertTrue(PlaylistRules.inDates(1215, 106, 106))
        assertFalse(PlaylistRules.inDates(1215, 106, 107))
        assertFalse(PlaylistRules.inDates(1215, 106, 1214))
        assertFalse(PlaylistRules.inDates(1215, 106, 701))
    }

    @Test
    fun `no dates means never`() {
        assertFalse(PlaylistRules.inDates(null, null, 1225))
        assertFalse(PlaylistRules.inDates(1201, null, 1225))
    }

    @Test
    fun `reorder keeps songs not on the tablet at their places`() {
        // x and y are saved but not on the tablet now, so staff only see a b c.
        val saved = listOf("a", "x", "b", "y", "c")
        assertEquals(listOf("c", "x", "a", "y", "b"), PlaylistRules.reorder(saved, listOf("c", "a", "b")))
    }

    @Test
    fun `reorder with every song visible is the new order`() {
        assertEquals(listOf("b", "a", "c"), PlaylistRules.reorder(listOf("a", "b", "c"), listOf("b", "a", "c")))
    }

    @Test
    fun `move takes a song from one place to another`() {
        assertEquals(listOf("b", "c", "a"), PlaylistRules.move(listOf("a", "b", "c"), 0, 2))
        assertEquals(listOf("c", "a", "b"), PlaylistRules.move(listOf("a", "b", "c"), 2, 0))
        assertEquals(listOf("a", "b", "c"), PlaylistRules.move(listOf("a", "b", "c"), 1, 5))
    }

    @Test
    fun `day labels`() {
        assertEquals("1 Dec", PlaylistRules.dayLabel(1201))
        assertEquals("6 Jan", PlaylistRules.dayLabel(106))
        assertEquals(29, PlaylistRules.daysIn(2))
        assertEquals(30, PlaylistRules.daysIn(11))
    }
}
