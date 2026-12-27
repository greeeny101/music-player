package io.github.greeeny101.musicplayer.playback

import io.github.greeeny101.musicplayer.model.QueueItem
import io.github.greeeny101.musicplayer.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayedSongsTest {

    private var key = 1L

    private fun song(id: String, request: Boolean = false) =
        QueueItem(key++, Track(id = id, title = id, artist = "Artist $id", durationSec = 200), request)

    private fun played(vararg ids: String, size: Int = 50) = PlayedSongs(size).apply { ids.forEach { add(song(it)) } }

    private val christmas = { track: Track -> track.id.startsWith("xmas") }

    private fun PlayedSongs.goBack() = back()?.track?.id

    @Test
    fun `goes back through the songs in the order they played`() {
        val songs = played("a", "b")
        assertEquals("b", songs.goBack())
        assertEquals("a", songs.goBack())
        assertNull(songs.goBack())
    }

    @Test
    fun `passes over kept-out songs from before the source changed, picked by hand too`() {
        val songs = played("a", "b")
        songs.add(song("xmas1", request = true))
        songs.add(song("xmas2"))
        songs.passOver(current = null, leftOut = christmas)
        songs.add(song("c"))
        assertEquals("c", songs.goBack())
        assertEquals("b", songs.goBack())
        assertEquals("a", songs.goBack())
        assertNull(songs.goBack())
    }

    @Test
    fun `the song playing when the source changed is passed over once it has ended`() {
        val songs = played("a")
        val playing = song("xmas1")
        songs.passOver(playing, christmas)
        assertTrue(songs.isPassedOver(playing))
        songs.add(playing)
        assertEquals("a", songs.goBack())
    }

    @Test
    fun `one asked for after the source changed is gone back to`() {
        val songs = played("a", "xmas1")
        songs.passOver(current = null, leftOut = christmas)
        val asked = song("xmas1", request = true)
        assertFalse(songs.isPassedOver(asked))
        songs.add(asked)
        songs.add(song("b"))
        assertEquals("b", songs.goBack())
        assertEquals(asked, songs.back())
        assertEquals("a", songs.goBack())
    }

    @Test
    fun `back to the kept-out playlist, its songs can be gone back to again`() {
        val songs = played("a", "xmas1", "b")
        songs.passOver(current = null, leftOut = christmas)
        assertEquals("b", songs.goBack())
        songs.passOver(current = null) { false }
        assertEquals("xmas1", songs.goBack())
    }

    @Test
    fun `the mix still sees songs passed over`() {
        val songs = played("a", "xmas1")
        songs.passOver(current = null, leftOut = christmas)
        assertEquals(listOf("a", "xmas1"), songs.last(10).map { it.track.id })
    }

    @Test
    fun `only so many are remembered, and songs removed for good are forgotten`() {
        val songs = played("a", "b", "c", "d", size = 3)
        assertEquals(listOf("b", "c", "d"), songs.last(10).map { it.track.id })
        songs.remove { it.id == "c" }
        assertEquals("d", songs.goBack())
        assertEquals("b", songs.goBack())
        assertNull(songs.goBack())
    }
}
