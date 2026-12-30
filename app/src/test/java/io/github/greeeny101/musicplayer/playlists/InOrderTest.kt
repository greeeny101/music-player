package io.github.greeeny101.musicplayer.playlists

import io.github.greeeny101.musicplayer.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InOrderTest {
    private fun song(id: String, hidden: Boolean = false, year: Int? = null) =
        Track(id = id, title = id, artist = "A", durationSec = 200, hidden = hidden, year = year)

    private val three = listOf(song("a"), song("b", year = 2009), song("c"))

    @Test
    fun `starts again after the last song`() {
        var cursor = 0
        val played = List(7) {
            val place = InOrder.next(three, cursor, emptySet())!!
            cursor = place + 1
            three[place].id
        }
        assertEquals(listOf("a", "b", "c", "a", "b", "c", "a"), played)
    }

    @Test
    fun `leaves out hidden songs and those already lined up`() {
        val pool = listOf(song("a"), song("b", hidden = true), song("c"), song("d"))
        assertEquals(3, InOrder.next(pool, 1, setOf("c")))
        assertEquals(0, InOrder.next(pool, 4, setOf("c")))
    }

    @Test
    fun `nothing when no song is left`() {
        assertNull(InOrder.next(emptyList(), 5, emptySet()))
        assertNull(InOrder.next(three, 0, setOf("a", "b", "c")))
        assertNull(InOrder.next(listOf(song("a", hidden = true)), 0, emptySet()))
    }
}
