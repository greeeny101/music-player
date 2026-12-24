package io.github.greeeny101.musicplayer.ui.playlists

import io.github.greeeny101.musicplayer.model.Playlist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** The kept-out tag's words (decided 2026-12-23), including dates that cross New Year. */
class KeptOutLabelTest {

    private fun playlist(keptOut: Boolean, from: Int? = null, to: Int? = null) =
        Playlist(id = "p", name = "Christmas", trackIds = emptyList(), keptOut = keptOut, joinFrom = from, joinTo = to)

    @Test
    fun `a playlist in Everything has no tag`() {
        assertNull(keptOutLabel(playlist(keptOut = false), LocalDate.of(2026, 12, 24)))
    }

    @Test
    fun `kept out with no dates`() {
        val label = keptOutLabel(playlist(keptOut = true), LocalDate.of(2026, 12, 24))!!
        assertEquals("KEPT OUT", label.tag)
        assertEquals(false, label.inDates)
    }

    @Test
    fun `outside its dates it says when it joins`() {
        val label = keptOutLabel(playlist(keptOut = true, from = 1201, to = 1231), LocalDate.of(2026, 11, 20))!!
        assertEquals("KEPT OUT · JOINS 1 DEC", label.tag)
        assertEquals("Kept out of Everything, joins it 1 Dec to 31 Dec", label.spoken)
        assertEquals(false, label.inDates)
    }

    @Test
    fun `within its dates it says until when`() {
        val label = keptOutLabel(playlist(keptOut = true, from = 1201, to = 1231), LocalDate.of(2026, 12, 24))!!
        assertEquals("IN EVERYTHING UNTIL 31 DEC", label.tag)
        assertEquals(true, label.inDates)
    }

    @Test
    fun `dates that cross New Year`() {
        val christmas = playlist(keptOut = true, from = 1215, to = 106)
        assertEquals("IN EVERYTHING UNTIL 6 JAN", keptOutLabel(christmas, LocalDate.of(2027, 1, 3))!!.tag)
        assertEquals("KEPT OUT · JOINS 15 DEC", keptOutLabel(christmas, LocalDate.of(2027, 1, 7))!!.tag)
    }
}
