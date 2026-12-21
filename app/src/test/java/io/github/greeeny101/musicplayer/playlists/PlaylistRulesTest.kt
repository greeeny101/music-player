package io.github.greeeny101.musicplayer.playlists

import io.github.greeeny101.musicplayer.model.Playlist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PlaylistRulesTest {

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
