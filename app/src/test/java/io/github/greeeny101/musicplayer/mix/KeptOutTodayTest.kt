package io.github.greeeny101.musicplayer.mix

import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.YouTubeVideo
import io.github.greeeny101.musicplayer.model.youTubeTrack
import org.junit.Assert.assertEquals
import org.junit.Test

class KeptOutTodayTest {

    private fun tablet(id: String, artist: String, title: String) =
        Track(id = id, title = title, artist = artist, durationSec = 200, uri = "content://media/$id")

    private val venus = tablet("1", "Bananarama", "Venus")
    private val nsync = tablet("2", "*NSYNC", "Merry Christmas, Happy Holidays")
    private val library = listOf(venus, nsync)

    private fun playlist(id: String, songs: List<String>, keptOut: Boolean, from: Int? = null, to: Int? = null) =
        Playlist(id = id, name = id, trackIds = songs, keptOut = keptOut, joinFrom = from, joinTo = to)

    @Test
    fun `only a kept-out playlist's songs, in an ordinary playlist too`() {
        val lists = listOf(playlist("xmas", listOf("2"), keptOut = true), playlist("party", listOf("1", "2"), keptOut = false))
        assertEquals(setOf("2"), KeptOutToday.ids(library, lists, today = 1228))
    }

    @Test
    fun `none between its dates, and again after them`() {
        val lists = listOf(playlist("xmas", listOf("2"), keptOut = true, from = 1201, to = 1231))
        assertEquals(emptySet<String>(), KeptOutToday.ids(library, lists, today = 1231))
        assertEquals(setOf("2"), KeptOutToday.ids(library, lists, today = 101))
    }

    @Test
    fun `a second copy the song list already covers is kept out too`() {
        val copy = tablet("3", "*NSYNC", "Merry Christmas, Happy Holidays")
        val video = youTubeTrack(YouTubeVideo("abcdefghijk"), nsync.title, nsync.artist)
        val list = Playlist(id = "list", name = "list", trackIds = listOf(video.id), videos = mapOf(video.id to video), isSongList = true)
        assertEquals(setOf("2", "3"), KeptOutToday.ids(library + copy, listOf(list, playlist("xmas", listOf("2"), keptOut = true)), today = 1228))
    }

    @Test
    fun `nothing without a kept-out playlist`() {
        assertEquals(emptySet<String>(), KeptOutToday.ids(library, listOf(playlist("party", listOf("1"), keptOut = false)), today = 1228))
    }
}
