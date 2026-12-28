package io.github.greeeny101.musicplayer.playlists

import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.YouTubeVideo
import io.github.greeeny101.musicplayer.model.youTubeTrack
import io.github.greeeny101.musicplayer.playlists.SavedVideos.Names
import io.github.greeeny101.musicplayer.youtube.TabletMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedVideosTest {

    private val nellie = Names("Toy Dolls", "Nellie the Elephant")

    private fun video(id: String, title: String = "Toy Dolls - Nellie the Elephant", channel: String = "Punk Videos", seconds: Int = 200, start: Int = 0, end: Int? = null) =
        youTubeTrack(YouTubeVideo(id.padEnd(11, 'x'), start, end), title, channel, seconds)

    private fun playing(library: List<Track> = emptyList()): (List<PlaylistEntries.Entry>) -> List<String> = { rows ->
        PlaylistEntries.resolve(rows, library.associateBy { it.id }, PlaylistEntries.tabletIndex(library)).trackIds
    }

    private fun entry(id: String, names: Names = nellie) = SavedVideos.entry(video(id), names)!!

    private fun playlist(name: String, vararg videos: Track, keptOut: Boolean = false, songList: Boolean = false, notFound: Set<String> = emptySet()) =
        Playlist(name, name, videos.map { it.id }, keptOut = keptOut, isSongList = songList, videos = videos.associateBy { it.id }, notOnYouTube = notFound)

    @Test
    fun `first guess at the names of messy videos`() {
        fun guess(title: String, channel: String) = TabletMatch.names(title, channel)
        assertEquals("Toy Dolls" to "Nellie The Elephant", guess("Toy Dolls - Nellie The Elephant (Official Video) [HD]", "Punk Videos"))
        assertEquals("The Killers" to "Mr. Brightside", guess("Mr. Brightside", "The Killers - Topic"))
        assertEquals("The Killers" to "Mr. Brightside", guess("Mr. Brightside (Official Music Video)", "TheKillersVEVO"))
        assertEquals("The Killers" to "Mr. Brightside", guess("Mr. Brightside - The Killers", "TheKillersVEVO"))
        assertEquals("ABBA" to "Dancing Queen", guess("ABBA - Dancing Queen (Official Lyric Video)", "AbbaVEVO"))
        assertEquals("Dragon" to "Rain", guess("Dragon - Rain (1983)", "Aussie Hits"))
    }

    @Test
    fun `brackets that belong to the name stay`() {
        assertEquals("Simple Minds" to "Don't You (Forget About Me)", TabletMatch.names("Simple Minds - Don't You (Forget About Me) [Official Video]", "SimpleMindsVEVO"))
        assertEquals("Queen" to "Radio Ga Ga (Live Aid)", TabletMatch.names("Queen - Radio Ga Ga (Live Aid) (HD)", "Queen Official"))
    }

    @Test
    fun `a title that's all tags keeps something`() {
        assertEquals("Someone" to "Official Video", TabletMatch.names("Official Video", "Someone"))
    }

    @Test
    fun `a song already named in a playlist keeps that name`() {
        val saved = playlist("Party", video("a").copy(title = "Nellie the Elephant", artist = "Toy Dolls"))
        assertEquals(nellie, SavedVideos.names(video("a", "NELLIE!! toy dolls", "someone"), listOf(saved)))
    }

    @Test
    fun `a messy name in a playlist isn't reused`() {
        val messy = video("a").copy(title = "The Beatles - Hey Jude (Official Music Video) [Remastered 2015]", artist = "The Beatles")
        assertEquals(Names("The Beatles", "Hey Jude"), SavedVideos.names(video("a", "Hey Jude", "The Beatles"), listOf(playlist("List", messy, songList = true))))
        assertEquals(Names("The Beatles", "Hey Jude"), SavedVideos.names(messy, listOf(playlist("List", messy))))
    }

    @Test
    fun `a part of a video keeps its start and end, and long videos only play by hand`() {
        val part = SavedVideos.entry(video("a", seconds = 3000, start = 60, end = 240), nellie)!!
        assertEquals(listOf(60, 240, null), listOf(part.startSec, part.endSec, part.kind))
        assertEquals(video("a", start = 60, end = 240).id, part.songId)
        assertEquals(PlaylistEntries.WHOLE_VIDEO, SavedVideos.entry(video("a", seconds = 901), nellie)!!.kind)
        assertNull(SavedVideos.entry(video("a", seconds = 900), nellie)!!.kind)
        assertNull(SavedVideos.entry(Track("1", "t", "a", durationSec = 1), nellie))
    }

    @Test
    fun `the same video isn't added twice, another version is`() {
        val rows = listOf(entry("a"))
        assertNull(SavedVideos.add(rows, entry("a", Names("Dolls", "Nellie")), playing()))
        assertEquals(listOf(entry("a"), entry("b")), SavedVideos.add(rows, entry("b"), playing()))
    }

    @Test
    fun `a song whose tablet copy is in the playlist isn't added`() {
        val library = listOf(Track("7", "Nellie the Elephant", "Toy Dolls", durationSec = 200, uri = "content://7"))
        assertNull(SavedVideos.add(listOf(PlaylistEntries.Entry("7")), entry("a"), playing(library)))
        assertEquals(1, SavedVideos.add(emptyList(), entry("a"), playing(library))!!.size)
    }

    @Test
    fun `a song that wasn't found on YouTube gets the video, in its place`() {
        val missing = PlaylistEntries.Entry(PlaylistMatcher.findId("Toy Dolls", "Nellie the Elephant"), "Nellie the Elephant", "Toy Dolls", 1984, kind = PlaylistEntries.NOT_ON_YOUTUBE)
        val other = PlaylistEntries.Entry("yt:other", "Other", "Other", videoId = "other")
        val rows = SavedVideos.add(listOf(missing, other), entry("a"), playing())!!
        assertEquals(listOf(missing.copy(videoId = entry("a").videoId, kind = null), other), rows)
        // And then it's there already.
        assertNull(SavedVideos.add(rows, entry("a"), playing()))
    }

    @Test
    fun `songs still arriving from a phone are kept`() {
        val arriving = PlaylistEntries.Entry(PlaylistEntries.UPLOAD + "1:a", "A", "B")
        assertEquals(arriving, SavedVideos.add(listOf(arriving), entry("a"), playing())!!.first())
    }

    @Test
    fun `saved songs are found by any words, once each, and not from the song list`() {
        val a = video("a").copy(title = "Nellie the Elephant", artist = "Toy Dolls")
        val b = video("b").copy(title = "Nellie", artist = "Mandy Miller")
        val c = video("c").copy(title = "Nellie the Elephant", artist = "List")
        val gone = video("d").copy(title = "Nellie gone", artist = "X")
        val find = a.copy(id = "find:x", video = null)
        val lists = listOf(playlist("Party", a, gone, find, notFound = setOf(gone.id)), playlist("Kids", a, b, keptOut = true), playlist("Song list", c, songList = true))
        val all = SavedVideos.all(lists)
        assertEquals(listOf(a.id to "Party", b.id to "Kids"), all.map { it.track.id to it.playlist })
        assertEquals(listOf(a.id), SavedVideos.matching(all, "nellie dolls").map { it.track.id })
        assertEquals(2, SavedVideos.matching(all, "NELLIE").size)
        assertTrue(SavedVideos.matching(all, "").isEmpty())
    }

    @Test
    fun `a song in two playlists shows its tidy name`() {
        val messy = video("a").copy(title = "Nellie the Elephant (Official Video)")
        val tidy = video("a").copy(title = "Nellie the Elephant", artist = "Toy Dolls")
        assertEquals("Mine", SavedVideos.all(listOf(playlist("Import", messy), playlist("Mine", tidy))).single().playlist)
    }
}
