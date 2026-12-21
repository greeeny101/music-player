package io.github.greeeny101.musicplayer.playlists

import io.github.greeeny101.musicplayer.data.PlaylistSongEntity
import io.github.greeeny101.musicplayer.model.Playlist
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
    fun `kept out songs stay out even when also in a normal playlist`() {
        val lists = listOf(
            Playlist("1", "Christmas", listOf("a", "b"), keptOut = true, joinFrom = 1201, joinTo = 1231),
            Playlist("2", "City", listOf("c"), keptOut = true),
            Playlist("3", "Friday", listOf("b", "d")),
        )
        assertEquals(setOf("a", "b", "c"), PlaylistRules.keptOutSongs(lists, 701))
        // In December Christmas joins Everything; the football songs stay out all year.
        assertEquals(setOf("c"), PlaylistRules.keptOutSongs(lists, 1210))
    }

    @Test
    fun `nothing kept out when no playlist is`() {
        assertEquals(emptySet<String>(), PlaylistRules.keptOutSongs(listOf(Playlist("1", "A", listOf("a"))), 101))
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
