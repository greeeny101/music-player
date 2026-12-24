package io.github.greeeny101.musicplayer.playlists

import io.github.greeeny101.musicplayer.library.SongMatch
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.YouTubeVideo
import io.github.greeeny101.musicplayer.playlists.PlaylistFiles.Song
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistMatcherTest {

    private fun song(id: String, artist: String, title: String, folder: String = "Music/", file: String = "$artist - $title.mp3") =
        Track(id = id, title = title, artist = artist, durationSec = 200, folder = folder, fileName = file)

    private val library = listOf(
        song("venus", "Bananarama", "Venus", "Music/80s/"),
        song("venus2", "Bananarama", "Venus", "Music/Other/", "Bananarama - Venus.mp3"),
        song("shy", "Kajagoogoo", "Too Shy", "Music/VA/", "06 - Kajagoogoo - Too Shy.mp3"),
        song("bowie", "David Bowie", "Starman", "Music/Bowie/"),
    )

    private val songList = mapOf(
        SongMatch.keys("Toto", "Africa").first() to PlaylistMatcher.ListSong(1982, YouTubeVideo("toto1234567")),
        SongMatch.keys("Queen", "Bicycle Race").first() to PlaylistMatcher.ListSong(1978, null),
    )

    private val matcher = PlaylistMatcher(library, songList)

    @Test
    fun `a path finds the song with the most folders in common`() {
        val r = matcher.match(listOf(Song("x", path = "/storage/emulated/0/Music/Other/Bananarama - Venus.mp3")))
        assertEquals("venus2", r.entries.single().songId)
    }

    @Test
    fun `a file name alone is enough when only one song has it`() {
        val r = matcher.match(listOf(Song("x", path = "C:/Users/Me/Music/06 - Kajagoogoo - Too Shy.mp3")))
        assertEquals("shy", r.entries.single().songId)
    }

    @Test
    fun `artist and title find tablet songs, ignoring version words`() {
        val r = matcher.match(
            listOf(
                Song("Starman (2012 Remaster)", "David Bowie"),
                Song("Too Shy (Live At Wembley Stadium / July 1986) [Explicit]", "Kajagoogoo"),
            ),
        )
        assertEquals(listOf("bowie", "shy"), r.entries.map { it.songId })
        assertEquals(2, r.onTablet)
    }

    @Test
    fun `then the file's own video, then the song list's video, then a song to find`() {
        val r = matcher.match(
            listOf(
                Song("Billie Jean", "Michael Jackson", video = YouTubeVideo("mj123456789", 229, 522)),
                Song("Africa", "Toto"),
                Song("Bicycle Race", "Queen"),
            ),
        )
        assertEquals(
            listOf("yt:mj123456789@229-522", "yt:toto1234567", "find:queen|bicyclerace"),
            r.entries.map { it.songId },
        )
        assertEquals(1982, r.entries[1].year)
        assertEquals(1978, r.entries[2].year)
        assertEquals(listOf(0, 1, 1, 1), listOf(r.onTablet, r.fromFile, r.fromSongList, r.toFind))
    }

    @Test
    fun `a song list video is named the song list's way, since that's the version that plays`() {
        val list = mapOf(
            SongMatch.keys("Amy Macdonald", "Mr Rock & Roll").first() to
                PlaylistMatcher.ListSong(2007, YouTubeVideo("amy12345678"), "Mr Rock & Roll", "Amy Macdonald"),
        )
        val entry = PlaylistMatcher(emptyList(), list).match(listOf(Song("Mr Rock & Roll (Live At Barrowland Ballroom)", "Amy Macdonald"))).entries.single()
        assertEquals("Mr Rock & Roll", entry.title)
    }

    @Test
    fun `a song twice is kept once, at its first place`() {
        val r = matcher.match(
            listOf(
                Song("Fireball", "Pitbull"),
                Song("Venus", "Bananarama"),
                Song("Fireball", "Pitbull"),
                Song("Venus (Single Version)", "Bananarama"),
            ),
        )
        assertEquals(listOf("find:pitbull|fireball", "venus"), r.entries.map { it.songId })
        assertEquals(2, r.repeats)
    }

    @Test
    fun `a text line may be title - artist`() {
        val r = matcher.match(listOf(Song(title = "Toto", artist = "Africa", eitherWay = true)))
        val entry = r.entries.single()
        assertEquals("yt:toto1234567", entry.songId)
        assertEquals("Toto" to "Africa", entry.artist to entry.title)
    }

    @Test
    fun `an imported song finds the tablet's copy by the song list's id for it`() {
        val copy = song("pink", "Pink", "Get The Party Started").copy(listId = "amazon:B1", hasIdInFile = true)
        val africa = song("africa", "TOTO", "Africa 1982").copy(listId = "toto1234567", hasIdInFile = true)
        val list = mapOf(
            SongMatch.keys("P!nk", "Get the Party Started").first() to PlaylistMatcher.ListSong(2001, null, listId = "amazon:B1"),
            SongMatch.idKey("toto1234567") to PlaylistMatcher.ListSong(1982, YouTubeVideo("toto1234567"), listId = "toto1234567"),
        )
        val r = PlaylistMatcher(listOf(copy, africa), list).match(
            listOf(
                Song("Get the Party Started", "P!nk"),
                // A link to the list's video, under any name.
                Song("some video", null, video = YouTubeVideo("toto1234567")),
            ),
        )
        assertEquals(listOf("pink", "africa"), r.entries.map { it.songId })
        assertEquals(2, r.onTablet)
    }
}
