package io.github.greeeny101.musicplayer.playback

import io.github.greeeny101.musicplayer.model.QueueItem
import io.github.greeeny101.musicplayer.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RequestsTest {

    private fun song(id: String) = Track(id = id, title = id, artist = "Artist $id", durationSec = 200)

    private var key = 100L

    private fun insert(
        current: String?,
        upNext: List<Pair<String, Boolean>>,
        asked: List<String>,
        atFront: Boolean,
    ): Requests.Outcome = Requests.insert(
        current = current?.let { QueueItem(1, song(it), isRequest = false) },
        upNext = upNext.mapIndexed { i, (id, request) -> QueueItem(10L + i, song(id), request) },
        tracks = asked.map(::song),
        atFront = atFront,
        newKey = { key++ },
    )

    /** Up Next as "id" for random songs and "id R" for requests. */
    private fun Requests.Outcome.shown() = upNext.map { if (it.isRequest) "${it.track.id} R" else it.track.id }

    private val random = listOf("a" to false, "b" to false, "c" to false)

    @Test
    fun `new songs go to the top or the bottom`() {
        assertEquals(listOf("x R", "a", "b", "c"), insert("now", random, listOf("x"), atFront = true).shown())
        val atEnd = insert("now", random, listOf("x"), atFront = false)
        assertEquals(listOf("a", "b", "c", "x R"), atEnd.shown())
        assertEquals(1, atEnd.added)
    }

    @Test
    fun `play next moves a song already in Up Next to the top instead of adding it again`() {
        val result = insert("now", random, listOf("c"), atFront = true)
        assertEquals(listOf("c R", "a", "b"), result.shown())
        assertEquals(1, result.moved)
        assertEquals(0, result.added)
        assertEquals(12L, result.upNext.first().key) // same song, so the player needn't reload it
    }

    @Test
    fun `add to queue marks a song already in Up Next and leaves it in its place`() {
        val result = insert("now", random, listOf("b"), atFront = false)
        assertEquals(listOf("a", "b R", "c"), result.shown())
        assertEquals(1, result.marked)

        val again = insert("now", listOf("a" to false, "b" to true), listOf("b"), atFront = false)
        assertEquals(listOf("a", "b R"), again.shown())
        assertEquals(1, again.unchanged)
    }

    @Test
    fun `the song playing now is marked, not added again`() {
        val result = insert("now", random, listOf("now"), atFront = false)
        assertEquals(listOf("a", "b", "c"), result.shown())
        assertTrue(result.playing)
        assertTrue(result.current!!.isRequest)

        val other = insert("now", random, listOf("x"), atFront = false)
        assertFalse(other.playing)
        assertFalse(other.current!!.isRequest)
    }

    @Test
    fun `several songs keep their order, and none appears twice`() {
        val result = insert("now", random + ("a" to false), listOf("x", "c", "a", "x"), atFront = true)
        assertEquals(listOf("x R", "c R", "a R", "b"), result.shown())
        assertEquals(1, result.added)
        assertEquals(2, result.moved)
    }

    @Test
    fun describesOneSong() {
        val none = Requests.Outcome(current = null, upNext = emptyList())
        assertEquals("Faith will play next", Requests.describe(listOf("Faith"), none.copy(added = 1), next = true, musicPlaying = true))
        assertEquals("Faith added to the end of Up Next", Requests.describe(listOf("Faith"), none.copy(added = 1), next = false, musicPlaying = true))
        assertEquals(
            "Faith was already in Up Next, so it moved to the top",
            Requests.describe(listOf("Faith"), none.copy(moved = 1), next = true, musicPlaying = true),
        )
        assertEquals("Faith is the current song", Requests.describe(listOf("Faith"), none.copy(playing = true), next = true, musicPlaying = false))
    }

    @Test
    fun describesSeveralSongs() {
        val r = Requests.Outcome(current = null, upNext = emptyList(), added = 2, unchanged = 1)
        assertEquals("2 songs added to the end of Up Next, 1 was already there", Requests.describe(listOf("a", "b", "c"), r, next = false, musicPlaying = true))
    }
}
