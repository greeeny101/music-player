package io.github.greeeny101.musicplayer.playlists

import io.github.greeeny101.musicplayer.model.Decade
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.YouTubeVideo
import io.github.greeeny101.musicplayer.playlists.PlaylistEntries.Entry
import io.github.greeeny101.musicplayer.data.SongListEntry
import io.github.greeeny101.musicplayer.library.SongList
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
        fun listed(artist: String, title: String, genre: String) = SongListEntry(SongMatch.keys(artist, title).first(), null, null, genre = genre)
        val list = SongList.index(
            listOf(
                listed("Madonna", "Into The Groove", "Pop"),
                listed("Wham!", "Club Tropicana", "Pop"),
                listed("Bananarama", "Venus", "Dance & Electronic"),
            ),
        )
        val r = PlaylistEntries.resolve(
            listOf(
                video("52iW3lcpK5M", "Into The Groove", "Madonna", 1985),
                Entry(songId = "find:wham club tropicana", title = "Club Tropicana", artist = "Wham!"),
                video("zzzzzzzzzzz", "Some Song", "Nobody"),
                video("abcdefghijk", "Venus", "Bananarama"),
            ),
            library, index, list,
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

    // ---- the song list's ids (step 9b)

    private fun copy(id: String, artist: String, title: String, listId: String?, inFile: Boolean = true) =
        Track(id = id, title = title, artist = artist, durationSec = 200, uri = "content://$id", listId = listId, hasIdInFile = inFile)

    private fun resolve(entries: List<Entry>, tablet: List<Track>, list: List<SongList.Row> = emptyList()) =
        PlaylistEntries.resolve(entries, tablet.associateBy { it.id }, PlaylistEntries.tabletIndex(tablet), SongList.index(SongList.entries(list, 2026)))

    @Test
    fun `a video plays the tablet's copy that carries its id, whatever the names`() {
        val copy = copy("9", "AHA", "Take On Me 7inch", "djV11Xbc914")
        assertEquals(listOf("9"), resolve(listOf(video("djV11Xbc914", "Take On Me", "a-ha")), listOf(copy)).trackIds)
        // Part of a mix has its own id: another part's copy isn't it.
        val part = copy("10", "x", "y", "vbK7SmzjK8g@229")
        assertEquals(listOf("10"), resolve(listOf(video("vbK7SmzjK8g", "Beat It", "Michael Jackson", start = 229, end = 522)), listOf(part)).trackIds)
        assertEquals(listOf("yt:vbK7SmzjK8g@0-229"), resolve(listOf(video("vbK7SmzjK8g", "Take On Me", "a-ha", start = 0, end = 229)), listOf(part)).trackIds)
    }

    @Test
    fun `the id is tried before the names, so the companion's copy plays`() {
        val compilation = copy("1", "a-ha", "Take On Me", "djV11Xbc914", inFile = false)
        val companion = copy("9", "a-ha", "Take on Me", "djV11Xbc914")
        assertEquals(listOf("9"), resolve(listOf(video("djV11Xbc914", "Take On Me", "a-ha")), listOf(compilation, companion)).trackIds)
        // By name as well, for a song that has no video.
        assertEquals(listOf("9"), resolve(listOf(Entry("find:aha|takeonme", "Take On Me", "a-ha")), listOf(compilation, companion)).trackIds)
        // A playlist's own tablet song stays the one it is.
        assertEquals(listOf("1"), resolve(listOf(Entry("1")), listOf(compilation, companion)).trackIds)
    }

    @Test
    fun `a song with no video finds its copy through the song list`() {
        val row = SongList.Row("P!nk", "Get the Party Started", 2001, null, genre = "Pop", id = "amazon:B1")
        val entry = Entry("find:pnk|getthepartystarted", "Get the Party Started", "P!nk")
        assertEquals(listOf("9"), resolve(listOf(entry), listOf(copy("9", "Pink", "Get The Party Started", "amazon:B1")), listOf(row)).trackIds)
        // Not on the tablet: it still knows which song of the list it is.
        val online = resolve(listOf(entry), emptyList(), listOf(row)).videos.values.single()
        assertEquals("amazon:B1", online.listId)
        assertEquals("Pop", online.genre)
    }

    @Test
    fun `a song listed twice plays a copy with either id`() {
        val rows = listOf(
            SongList.Row("Wham!", "Wake Me Up Before You Go-Go", 1984, null, id = "rVcvRthDx0w@1370"),
            SongList.Row("Wham!", "Wake Me Up Before You Go Go", 1994, null, id = "ELflyACZXQQ"),
        )
        // The scan knows either copy by the list's first id for the song.
        val index = SongList.index(SongList.entries(rows, 2026))
        for (inFile in listOf("rVcvRthDx0w@1370", "ELflyACZXQQ")) {
            val copy = copy("9", "Wham", "Wake Me Up", SongList.find(index, inFile, "Wham", "Wake Me Up")!!.listId)
            assertEquals(listOf("9"), resolve(listOf(video("ELflyACZXQQ", "Wake Me Up Before You Go Go", "Wham!")), listOf(copy), rows).trackIds)
        }
    }

    @Test
    fun `without a copy or an id, names match as before`() {
        val r = resolve(listOf(video("abcdefghijk", "Venus (Official Video)", "Bananarama")), listOf(venus))
        assertEquals(listOf("1"), r.trackIds)
    }

    @Test
    fun `songs still to come from a phone are only counted`() {
        val coming = Entry(PlaylistEntries.UPLOAD + "5000:Mix/Venus.mp3", title = "Venus", artist = "Bananarama")
        val r = PlaylistEntries.resolve(listOf(coming, Entry("1")), library, index)
        // Not the tablet's Venus: the phone's is another version, and on its way.
        assertEquals(listOf("1"), r.trackIds)
        assertEquals(1, r.arriving)
        assertTrue(r.videos.isEmpty())
        assertEquals(0, r.toFind)
    }
}
