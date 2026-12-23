package io.github.greeeny101.musicplayer.playlists

import io.github.greeeny101.musicplayer.playlists.Imports.Line.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The words an import shows, the same on the tablet and on a phone (step 6f). */
class ImportsTest {

    private fun entries(n: Int) = List(n) { PlaylistEntries.Entry(songId = "find:$it") }

    private fun Imports.Summary.texts(kind: Kind) = lines.filter { it.kind == kind }.map { it.text }

    @Test
    fun `a playlist file's summary says where its songs play from`() {
        val result = PlaylistMatcher.Result(entries(112), onTablet = 30, fromFile = 0, fromSongList = 44, toFind = 38, repeats = 2)
        val s = Imports.fileSummary("Party", "7", result, replaced = false, lookedForBefore = 0)
        assertEquals("Imported \"Party\"", s.title)
        assertEquals(112, s.songs)
        assertEquals(listOf("112 songs"), s.texts(Kind.COUNT))
        assertEquals(
            listOf("30 songs on this tablet", "44 songs from your song list's YouTube videos", "38 songs to find on YouTube when they come up"),
            s.texts(Kind.ITEM),
        )
        assertTrue(s.texts(Kind.ITEM_NOTE).single().startsWith("Each is searched for once, using up to 60 of the day's searches"))
        assertEquals(listOf("2 songs were already in it (the same song twice, or another version of it), so each is in it once."), s.texts(Kind.NOTE))
    }

    @Test
    fun `replacing a file keeps what was looked for before, and says so`() {
        val result = PlaylistMatcher.Result(entries(10), onTablet = 5, fromFile = 2, fromSongList = 0, toFind = 3, repeats = 0)
        val s = Imports.fileSummary("Party", "7", result, replaced = true, lookedForBefore = 3)
        assertEquals("Updated \"Party\"", s.title)
        assertTrue(s.replaced)
        assertEquals(
            listOf("5 songs on this tablet", "2 songs from YouTube links in the file", "3 songs already looked for on YouTube, kept as before"),
            s.texts(Kind.ITEM),
        )
        // Nothing left to find, so no word about searches.
        assertTrue(s.texts(Kind.ITEM_NOTE).isEmpty())
    }

    @Test
    fun `a YouTube playlist's summary lists what was left out`() {
        val converted = YouTubePlaylists.Converted(
            entries(48),
            longVideos = 1,
            leftOut = mapOf(YouTubePlaylists.Status.PRIVATE_OR_DELETED to 2, YouTubePlaylists.Status.BLOCKED_HERE to 1),
            repeats = 1,
        )
        val s = Imports.youTubeSummary("Friday", "9", converted, onTablet = 12, replaced = false)
        assertEquals("Imported \"Friday\"", s.title)
        assertEquals(listOf("48 songs"), s.texts(Kind.COUNT))
        assertEquals(
            listOf("12 on this tablet", "36 from YouTube", "1 long video (over 15 minutes): it only plays when chosen"),
            s.texts(Kind.ITEM),
        )
        assertEquals(listOf("Left out: 2 private or deleted, 1 blocked in this country"), s.texts(Kind.TEXT))
        assertEquals("1 video was in it twice, so it's in it once.", s.texts(Kind.NOTE).first())
    }

    @Test
    fun `none on the tablet leaves that line out`() {
        val converted = YouTubePlaylists.Converted(entries(1), longVideos = 0, leftOut = emptyMap(), repeats = 0)
        val s = Imports.youTubeSummary("One", "1", converted, onTablet = 0, replaced = true)
        assertEquals("Replaced \"One\"", s.title)
        assertEquals(listOf("1 song"), s.texts(Kind.COUNT))
        assertEquals(listOf("1 from YouTube"), s.texts(Kind.ITEM))
        assertTrue(s.texts(Kind.TEXT).isEmpty())
    }

    @Test
    fun `the name question says what replacing does`() {
        val file = Imports.Step.Clash("3", "Friday", 1_204, sameList = false, fromFile = true)
        assertEquals("\"Friday\" is already on this tablet", file.title)
        assertTrue(file.text.startsWith("Replace its songs with the file's 1,204 songs, or keep both?"))
        val youTube = file.copy(songs = 1, fromFile = false)
        assertTrue(youTube.text.startsWith("Replace its songs with the YouTube playlist's 1 song, or keep both?"))
        val again = Imports.Step.Clash("3", "Friday", 48, sameList = true, fromFile = false)
        assertEquals("This playlist is already on the tablet", again.title)
        assertTrue(again.text.startsWith("It was imported before as \"Friday\". Update it from YouTube?"))
        assertFalse(again.text.contains("keep both"))
    }
}
