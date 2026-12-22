package io.github.greeeny101.musicplayer.playlists

import io.github.greeeny101.musicplayer.model.Decade
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.YouTubeVideo
import io.github.greeeny101.musicplayer.playlists.PlaylistEntries.Entry
import io.github.greeeny101.musicplayer.library.SongMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistEntriesTest {

    private val venus = Track(id = "1", title = "Venus", artist = "Bananarama", durationSec = 218, uri = "content://1")
    private val library = mapOf(venus.id to venus)
    private val index = PlaylistEntries.tabletIndex(library.values)

    private fun video(id: String, title: String, artist: String, year: Int? = null, start: Int? = null, end: Int? = null, kind: String? = null) =
        Entry(
            songId = PlaylistEntries.videoSongId(YouTubeVideo(id, start ?: 0, end)),
            title = title,
            artist = artist,
            year = year,
            videoId = id,
            startSec = start,
            endSec = end,
            kind = kind,
        )

    @Test
    fun `a tablet song plays from the tablet`() {
        val r = PlaylistEntries.resolve(listOf(Entry("1")), library, index)
        assertEquals(listOf("1"), r.trackIds)
        assertTrue(r.videos.isEmpty())
    }

    @Test
    fun `a video whose song is on the tablet plays the tablet's copy`() {
        val entry = video("abcdefghijk", "Venus (Official Video)", "Bananarama", 1986)
        val r = PlaylistEntries.resolve(listOf(entry), library, index)
        assertEquals(listOf("1"), r.trackIds)
        // Remembered, so taking it out of the playlist finds the saved entry.
        assertEquals(mapOf("1" to entry.songId), r.savedIds)
    }

    @Test
    fun `other songs play their video, with the list's year`() {
        val r = PlaylistEntries.resolve(listOf(video("gGdGFtwCNBE", "Mr Brightside", "The Killers", 2004)), library, index)
        val id = r.trackIds.single()
        val track = r.videos.getValue(id)
        assertTrue(track.isYouTube)
        assertEquals("Mr Brightside", track.title)
        assertEquals("The Killers", track.artist)
        assertEquals(Decade.TWO_THOUSANDS, track.decade)
    }

    @Test
    fun `a mix segment plays its part and knows its length`() {
        val r = PlaylistEntries.resolve(listOf(video("aaaaaaaaaaa", "Song", "Artist", start = 120, end = 330)), library, index)
        val track = r.videos.getValue(r.trackIds.single())
        assertEquals(YouTubeVideo("aaaaaaaaaaa", 120, 330), track.video)
        assertEquals(210, track.durationSec)
    }

    @Test
    fun `whole videos are only played by hand`() {
        val r = PlaylistEntries.resolve(listOf(video("bbbbbbbbbbb", "90s mix", "", kind = PlaylistEntries.WHOLE_VIDEO)), library, index)
        assertEquals(r.trackIds.toSet(), r.byHandOnly)
    }

    @Test
    fun `songs to find are YouTube songs with no video yet, and each song shows once`() {
        val entries = listOf(
            Entry("find:someone|something", title = "Something", artist = "Someone", year = 1983),
            Entry("1"),
            video("ccccccccccc", "Venus", "Bananarama"),
            Entry("999"), // deleted from the tablet, nothing else known
        )
        val r = PlaylistEntries.resolve(entries, library, index)
        assertEquals(listOf("find:someone|something", "1"), r.trackIds)
        val toFind = r.videos.getValue("find:someone|something")
        assertTrue(toFind.toFind)
        assertEquals(Decade.EIGHTIES, toFind.decade)
        assertEquals(1, r.toFind)
    }

    @Test
    fun `a found video plays, and a song not on YouTube is listed but marked`() {
        val entries = listOf(
            Entry("find:a|one", title = "One", artist = "A", videoId = "eeeeeeeeeee"),
            Entry("find:b|two", title = "Two", artist = "B", kind = PlaylistEntries.NOT_ON_YOUTUBE),
        )
        val r = PlaylistEntries.resolve(entries, library, index)
        assertEquals(listOf("yt:eeeeeeeeeee", "find:b|two"), r.trackIds)
        assertEquals(mapOf("yt:eeeeeeeeeee" to "find:a|one"), r.savedIds)
        assertEquals(setOf("find:b|two"), r.notOnYouTube)
        assertEquals(0, r.toFind)
    }

    @Test
    fun `songs that play from YouTube get the song list's genre`() {
        val genres = mapOf(
            SongMatch.keys("Madonna", "Into The Groove").first() to "Pop",
            SongMatch.keys("Wham!", "Club Tropicana").first() to "Pop",
            SongMatch.keys("Bananarama", "Venus").first() to "Dance & Electronic",
        )
        val r = PlaylistEntries.resolve(
            listOf(
                video("52iW3lcpK5M", "Into The Groove", "Madonna", 1985),
                Entry(songId = "find:wham club tropicana", title = "Club Tropicana", artist = "Wham!"),
                video("zzzzzzzzzzz", "Some Song", "Nobody"),
                video("abcdefghijk", "Venus", "Bananarama"),
            ),
            library, index, genres,
        )
        val byTitle = r.videos.values.associateBy { it.title }
        assertEquals("Pop", byTitle.getValue("Into The Groove").genre)
        assertEquals("Pop", byTitle.getValue("Club Tropicana").genre)
        assertNull(byTitle.getValue("Some Song").genre)
        // Venus plays the tablet's copy, which has its own genre.
        assertTrue("1" in r.trackIds)
    }

    @Test
    fun `decade comes from the year`() {
        val r = PlaylistEntries.resolve(listOf(video("ddddddddddd", "Song", "Artist", 1977)), library, index)
        assertEquals(Decade.SEVENTIES, r.videos.values.single().decade)
    }
}
