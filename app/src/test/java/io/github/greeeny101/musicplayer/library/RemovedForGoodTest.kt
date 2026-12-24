package io.github.greeeny101.musicplayer.library

import io.github.greeeny101.musicplayer.library.RemovedForGood.Entry
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.TrackSource
import io.github.greeeny101.musicplayer.model.UNKNOWN_ARTIST
import io.github.greeeny101.musicplayer.model.YouTubeVideo
import io.github.greeeny101.musicplayer.model.youTubeTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class RemovedForGoodTest {

    private fun tablet(id: String, artist: String, title: String) = Track(id = id, title = title, artist = artist, durationSec = 200)

    private fun video(id: String, channel: String, title: String) = youTubeTrack(YouTubeVideo(id), title, channel)

    private fun entry(id: Long, artist: String, title: String, songId: String? = null) = Entry(id, artist, title, removedAt = 0, songId = songId)

    private val woodenHeart = entry(1, "Elvis Presley", "Wooden Heart", "7")
    private val list = RemovedForGood(listOf(woodenHeart))

    @Test
    fun `an empty list matches nothing`() {
        assertFalse(RemovedForGood().matches(tablet("7", "Elvis Presley", "Wooden Heart")))
        assertEquals(emptyList<Entry>(), RemovedForGood().entriesFor(tablet("7", "Elvis Presley", "Wooden Heart")))
    }

    @Test
    fun `every copy and version of the song goes`() {
        assertTrue(list.matches(tablet("7", "Elvis Presley", "Wooden Heart")))
        assertTrue(list.matches(tablet("99", "elvis presley", "Wooden Heart (Remastered)")))
        assertTrue(list.matches(tablet("99", "Elvis Presley", "Wooden Heart - Live")))
        assertTrue(list.matches(video("abc", "Elvis Presley", "Wooden Heart")))
    }

    @Test
    fun `other songs stay`() {
        assertFalse(list.matches(tablet("8", "Elvis Presley", "Suspicious Minds")))
        assertFalse(list.matches(tablet("9", "Joe Dowell", "Wooden Heart")))
        assertFalse(list.matches(video("abc", "Elvis Presley", "Suspicious Minds")))
    }

    @Test
    fun `the same file still matches after its tags change`() {
        assertTrue(list.matches(tablet("7", "Elvis", "Track 07")))
    }

    @Test
    fun `a search result or pasted link is read from its title and channel`() {
        assertTrue(list.matches(video("abc", "ElvisPresleyVEVO", "Elvis Presley - Wooden Heart (Official Audio)")))
        assertTrue(list.matches(video("abc", "Some Fan", "Elvis Presley - Wooden Heart")))
        assertFalse(list.matches(video("abc", "Some Fan", "Elvis Presley - Suspicious Minds")))
    }

    @Test
    fun `removing a video takes out the tablet's copy too`() {
        val gone = RemovedForGood(listOf(entry(1, "ElvisPresleyVEVO", "Elvis Presley - Wooden Heart (Official Audio)", "yt:abc")))
        assertTrue(gone.matches(tablet("7", "Elvis Presley", "Wooden Heart")))
        assertTrue(gone.matches(video("abc", "ElvisPresleyVEVO", "Elvis Presley - Wooden Heart (Official Audio)")))
        assertFalse(gone.matches(tablet("8", "Elvis Presley", "Suspicious Minds")))
    }

    @Test
    fun `a song still to be found on YouTube matches by name`() {
        val toFind = Track(id = "find:1", title = "Wooden Heart", artist = "Elvis Presley", durationSec = 0, source = TrackSource.YOUTUBE)
        assertTrue(list.matches(toFind))
    }

    @Test
    fun `songs with no artist only match by their id`() {
        val gone = RemovedForGood(listOf(entry(1, UNKNOWN_ARTIST, "Track 1", "7")))
        assertTrue(gone.matches(tablet("7", UNKNOWN_ARTIST, "Track 1")))
        assertFalse(gone.matches(tablet("8", UNKNOWN_ARTIST, "Track 1")))
    }

    @Test
    fun `entries for a song are all it's listed as, once each`() {
        val live = entry(2, "Elvis Presley", "Wooden Heart (Live)", "12")
        val both = RemovedForGood(listOf(live, woodenHeart))
        assertEquals(listOf(woodenHeart, live), both.entriesFor(tablet("7", "Elvis Presley", "Wooden Heart")).sortedBy { it.id })
    }

    @Test
    fun `two copies of a song make one entry, and listed ones none`() {
        val venus = tablet("1", "Bananarama", "Venus")
        val venusLive = tablet("2", "Bananarama", "Venus (Live)")
        val listed = tablet("7", "Elvis Presley", "Wooden Heart")
        assertEquals(listOf(venus), list.notListed(listOf(venus, listed, venusLive, venus)))
        // Without an artist there's no telling whether they're the same song.
        val unknown = listOf(tablet("3", UNKNOWN_ARTIST, "Track 1"), tablet("4", UNKNOWN_ARTIST, "Track 1"))
        assertEquals(unknown, list.notListed(unknown))
    }

    @Test
    fun `the day it was removed, with the year once that's past`() {
        val at = LocalDate.of(2026, 12, 23).atTime(20, 30).toInstant(ZoneOffset.UTC).toEpochMilli()
        val e = Entry(1, "Elvis Presley", "Wooden Heart", at)
        assertEquals("23 Dec", e.day(LocalDate.of(2026, 12, 31), ZoneOffset.UTC))
        assertEquals("23 Dec 2026", e.day(LocalDate.of(2027, 1, 1), ZoneOffset.UTC))
    }

    @Test
    fun `the question names one song, or counts them`() {
        val at = LocalDate.of(2026, 12, 23).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val e = Entry(1, "Elvis Presley", "Wooden Heart", at)
        assertEquals("Wooden Heart · Elvis Presley was removed for good on 23 Dec.", RemovedForGood.describe(listOf(e), LocalDate.of(2026, 12, 24)))
        assertEquals("These 2 songs were removed for good.", RemovedForGood.describe(listOf(e, e.copy(id = 2)), LocalDate.of(2026, 12, 24)))
    }
}
