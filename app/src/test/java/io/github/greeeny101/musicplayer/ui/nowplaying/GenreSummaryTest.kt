package io.github.greeeny101.musicplayer.ui.nowplaying

import io.github.greeeny101.musicplayer.library.Genres
import org.junit.Assert.assertEquals
import org.junit.Test

class GenreSummaryTest {
    private val all = Genres.ordered(emptyList())

    @Test
    fun `says what is skipped`() {
        assertEquals("All playing", genreSummary(all, emptySet()))
        assertEquals("All playing", genreSummary(emptyList(), emptySet()))
        assertEquals("Skipping Hip-Hop", genreSummary(all, setOf("Hip-Hop")))
        assertEquals("2 skipped: Hip-Hop, Country & Folk", genreSummary(all, setOf("Country & Folk", "Hip-Hop")))
        assertEquals("All skipped", genreSummary(all, all.toSet()))
    }

    @Test
    fun `says what plays when it is only a few`() {
        assertEquals("Only Rock", genreSummary(all, all.toSet() - "Rock"))
        assertEquals("Only Rock, Hard Rock & Metal", genreSummary(all, all.toSet() - "Rock" - "Hard Rock & Metal"))
        assertEquals("14 skipped", genreSummary(all, all.drop(4).toSet()).substringBefore(":"))
    }

    @Test
    fun `skipped genres that aren't in the list don't count`() {
        assertEquals("All playing", genreSummary(all, setOf("Old name")))
    }
}
