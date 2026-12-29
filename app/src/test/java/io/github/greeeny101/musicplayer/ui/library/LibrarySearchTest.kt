package io.github.greeeny101.musicplayer.ui.library

import io.github.greeeny101.musicplayer.model.Track
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySearchTest {
    private val song = Track(id = "1", title = "Merry Christmas, Happy Holidays", artist = "*NSYNC", album = "Home for Christmas", durationSec = 250)

    @Test
    fun `words from the title, artist and album in any order`() {
        for (typed in listOf("", "  ", "nsync", "Happy Holidays", "merry christmas nsync", " nsync  home "))
            assertTrue(typed, matches(song, typed))
    }

    @Test
    fun `every word has to be there`() {
        assertFalse(matches(song, "merry christmas slade"))
    }
}
