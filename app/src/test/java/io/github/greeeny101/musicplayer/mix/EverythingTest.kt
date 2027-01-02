package io.github.greeeny101.musicplayer.mix

import io.github.greeeny101.musicplayer.library.RemovedForGood
import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.TrackSource
import io.github.greeeny101.musicplayer.model.YouTubeVideo
import io.github.greeeny101.musicplayer.model.youTubeTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EverythingTest {

    private fun tablet(id: String, artist: String, title: String) =
        Track(id = id, title = title, artist = artist, durationSec = 200, uri = "content://media/$id")

    private fun video(videoId: String, artist: String, title: String) =
        youTubeTrack(YouTubeVideo(videoId), title, artist)

    private fun toFind(id: String, artist: String, title: String) =
        Track(id = id, title = title, artist = artist, durationSec = 0, source = TrackSource.YOUTUBE)

    /** A playlist as PlaylistRepository makes it: tablet song ids plus its YouTube songs. */
    private fun playlist(
        id: String,
        tabletIds: List<String> = emptyList(),
        videos: List<Track> = emptyList(),
        songList: Boolean = false,
        added: Boolean = false,
        keptOut: Boolean = false,
        joinFrom: Int? = null,
        joinTo: Int? = null,
        byHandOnly: Set<String> = emptySet(),
        notOnYouTube: Set<String> = emptySet(),
    ) = Playlist(
        id = id,
        name = id,
        trackIds = tabletIds + videos.map { it.id },
        videos = videos.associateBy { it.id },
        isSongList = songList,
        isAdded = added,
        keptOut = keptOut,
        joinFrom = joinFrom,
        joinTo = joinTo,
        byHandOnly = byHandOnly,
        notOnYouTube = notOnYouTube,
    )

    private val venus = tablet("1", "Bananarama", "Venus")
    private val tooShy = tablet("2", "Kajagoogoo", "Too Shy")
    private val takeOnMe = video("djV11Xbc914", "a-ha", "Take On Me")
    private val library = listOf(venus, tooShy)

    private fun ids(pool: Everything.Pool) = pool.songs.map { it.id }

    @Test
    fun `without a song list it's every song on the tablet`() {
        assertEquals(listOf("1", "2"), ids(Everything.build(library, emptyList(), today = 1223)))
    }

    @Test
    fun `the song list plus the tablet's other songs, each once`() {
        // The song list plays Venus from the tablet (resolved to its id), Take On Me from YouTube.
        val list = playlist("list", tabletIds = listOf("1"), videos = listOf(takeOnMe), songList = true)
        assertEquals(listOf("1", takeOnMe.id, "2"), ids(Everything.build(library, listOf(list), today = 1223)))
    }

    @Test
    fun `a second tablet copy of a song in the list isn't added again`() {
        // The song list plays Venus from one copy; the companion's copy of it (in Music/Library) isn't extra.
        val companionCopy = tablet("9", "Bananarama", "Venus (Remastered)")
        val list = playlist("list", tabletIds = listOf("1"), videos = listOf(takeOnMe), songList = true)
        assertEquals(listOf("1", takeOnMe.id, "2"), ids(Everything.build(library + companionCopy, listOf(list), today = 1223)))
    }

    @Test
    fun `a tablet song whose list entry is left out still plays as a tablet song`() {
        // A whole-video entry with a tablet copy is by-hand only in the list; the tablet song itself still counts.
        val list = playlist("list", tabletIds = listOf("1"), songList = true, byHandOnly = setOf("1"))
        assertEquals(listOf("1", "2"), ids(Everything.build(library, listOf(list), today = 1223)))
    }

    @Test
    fun `whole-video mixes and songs not on YouTube are left out, songs to find stay`() {
        val mixVideo = video("mix12345678", "Various", "80s Megamix")
        val gone = toFind("find:gone", "Nobody", "Lost Song")
        val later = toFind("find:later", "Somebody", "Found Later")
        val list = playlist(
            "list",
            videos = listOf(takeOnMe, mixVideo, gone, later),
            songList = true,
            byHandOnly = setOf(mixVideo.id),
            notOnYouTube = setOf(gone.id),
        )
        assertEquals(listOf(takeOnMe.id, "find:later", "1", "2"), ids(Everything.build(library, listOf(list), today = 1223)))
    }

    @Test
    fun `other playlists add nothing by themselves`() {
        val party = playlist("party", videos = listOf(video("party123456", "Someone", "Party Song")))
        assertEquals(listOf("1", "2"), ids(Everything.build(library, listOf(party), today = 1223)))
    }

    @Test
    fun `kept-out songs leave Everything, by id and by artist and title`() {
        val lastChristmas = tablet("3", "Wham!", "Last Christmas")
        val mariah = tablet("4", "Mariah Carey", "All I Want for Christmas Is You")
        val listCopy = video("listUpload1", "Wham!", "Last Christmas (Remastered)")
        val listMistletoe = video("listUpload2", "Cliff Richard", "Mistletoe & Wine")
        val list = playlist("list", videos = listOf(takeOnMe, listCopy, listMistletoe), songList = true)
        // The Christmas playlist has tablet songs (Mariah only on the tablet, Wham! in the list as a video too)
        // and another upload of a song the song list also has.
        val mistletoe = video("otherUpload", "Cliff Richard", "Mistletoe and Wine")
        val christmas = playlist("xmas", tabletIds = listOf("3", "4"), videos = listOf(mistletoe), keptOut = true)
        val pool = Everything.build(library + lastChristmas + mariah, listOf(list, christmas), today = 1101)
        assertEquals(listOf(takeOnMe.id, "1", "2"), ids(pool))
        assertEquals(setOf(listCopy.id, listMistletoe.id, "4"), pool.keptOut)
    }

    @Test
    fun `any song can be asked about, also one that only the kept-out playlist has`() {
        val onlyThere = video("onlyThere12", "The Pogues", "Fairytale of New York")
        val christmas = playlist("xmas", tabletIds = listOf("2"), videos = listOf(onlyThere), keptOut = true, joinFrom = 1201, joinTo = 1226)
        val november = Everything.build(library, listOf(christmas), today = 1101)
        assertTrue(november.keepsOut(onlyThere))
        assertTrue(november.keepsOut(video("otherUpload", "The Pogues", "Fairytale of New York")))
        assertTrue(november.keepsOut(tooShy))
        assertFalse(november.keepsOut(venus))
        assertFalse(november.keepsOut(video("aRequest123", "Someone", "Asked For")))
        assertFalse(Everything.build(library, listOf(christmas), today = 1210).keepsOut(onlyThere))
    }

    @Test
    fun `a kept-out playlist joins Everything between its dates, across New Year too`() {
        val lastChristmas = tablet("3", "Wham!", "Last Christmas")
        val christmas = playlist("xmas", tabletIds = listOf("3"), keptOut = true, joinFrom = 1215, joinTo = 106)
        val songs = library + lastChristmas
        assertTrue("3" in ids(Everything.build(songs, listOf(christmas), today = 1223)))
        assertTrue("3" in ids(Everything.build(songs, listOf(christmas), today = 103)))
        assertTrue("3" !in ids(Everything.build(songs, listOf(christmas), today = 1101)))
    }

    @Test
    fun `a song in a normal playlist too is still kept out`() {
        val party = playlist("party", tabletIds = listOf("2"))
        val football = playlist("football", tabletIds = listOf("2"), keptOut = true)
        assertEquals(listOf("1"), ids(Everything.build(library, listOf(party, football), today = 1223)))
    }

    @Test
    fun `the song list is never kept out`() {
        val list = playlist("list", tabletIds = listOf("1"), videos = listOf(takeOnMe), songList = true, keptOut = true)
        assertEquals(listOf("1", takeOnMe.id, "2"), ids(Everything.build(library, listOf(list), today = 1223)))
    }

    @Test
    fun `songs removed for good are left out, from the tablet and from YouTube`() {
        val songList = playlist("list", tabletIds = listOf("1"), videos = listOf(takeOnMe), songList = true)
        fun gone(artist: String, title: String) = RemovedForGood(listOf(RemovedForGood.Entry(1, artist, title, removedAt = 0)))

        assertEquals(listOf("yt:djV11Xbc914", "2"), ids(Everything.build(library, listOf(songList), today = 1223, removed = gone("Bananarama", "Venus"))))
        assertEquals(listOf("1", "2"), ids(Everything.build(library, listOf(songList), today = 1223, removed = gone("a-ha", "Take on Me (Live)"))))
        assertEquals(listOf("1"), ids(Everything.build(library, emptyList(), today = 1223, removed = gone("Kajagoogoo", "Too Shy"))))
    }

    // ---- the song list's ids (step 9b): the companion's copy writes the names another way

    private val companionCopy = tablet("9", "AHA", "Take On Me 7inch").copy(listId = "djV11Xbc914", hasIdInFile = true)
    private val compilationCopy = tablet("8", "a-ha", "Take On Me").copy(listId = "djV11Xbc914")

    @Test
    fun `other copies of a song in the list aren't added again, by id`() {
        val list = playlist("list", tabletIds = listOf("9"), songList = true)
        assertEquals(listOf("9", "1", "2"), ids(Everything.build(library + companionCopy + compilationCopy, listOf(list), today = 1223)))
    }

    @Test
    fun `a kept-out song stays out by id, whichever copy or video the playlist has`() {
        val list = playlist("list", tabletIds = listOf("9"), songList = true)
        val christmas = playlist("xmas", videos = listOf(video("djV11Xbc914", "Some Channel", "ta-ke on me lyrics")), keptOut = true)
        val pool = Everything.build(library + companionCopy + compilationCopy, listOf(list, christmas), today = 1101)
        assertEquals(listOf("1", "2"), ids(pool))
    }

    @Test
    fun `a song removed for good is left out by id`() {
        val list = playlist("list", tabletIds = listOf("9"), songList = true)
        val gone = RemovedForGood(listOf(RemovedForGood.Entry(1, "a-ha", "Take On Me", removedAt = 0, listId = "djV11Xbc914")))
        assertEquals(listOf("1", "2"), ids(Everything.build(library + companionCopy, listOf(list), today = 1223, removed = gone)))
    }

    @Test
    fun `YouTube songs staff added are in Everything, each song once`() {
        val list = playlist("list", videos = listOf(takeOnMe), songList = true)
        val dancingQueen = video("xFrGuyw1V8s", "ABBA", "Dancing Queen")
        val sameAsList = video("AAAAAAAAAAA", "a-ha", "Take On Me (Official Video)")
        val sameAsTablet = video("BBBBBBBBBBB", "Bananarama", "Venus")
        val added = playlist("added", videos = listOf(dancingQueen, sameAsList, sameAsTablet), added = true)
        // Venus: only one of the two, never both.
        assertEquals(listOf(takeOnMe.id, dancingQueen.id, sameAsTablet.id, "2"), ids(Everything.build(library, listOf(list, added), today = 1223)))
    }

    @Test
    fun `an added video plays for a song of the list still to find`() {
        val waiting = toFind("find:nickcave|redrighthand", "Nick Cave", "Red Right Hand")
        val found = video("RrxePKps87k", "Nick Cave", "Red Right Hand")
        val list = playlist("list", videos = listOf(waiting), songList = true)
        assertEquals(listOf(found.id, "1", "2"), ids(Everything.build(library, listOf(list, playlist("added", videos = listOf(found), added = true)), today = 1223)))
    }

    @Test
    fun `an added song stays out while a kept-out playlist has it, and a long video only plays by hand`() {
        val lastChristmas = video("E8gmARGvPlI", "Wham!", "Last Christmas")
        val long = video("CCCCCCCCCCC", "DJ", "Two hours of hits")
        val added = playlist("added", videos = listOf(lastChristmas, long), added = true, byHandOnly = setOf(long.id))
        val christmas = playlist("christmas", videos = listOf(video("DDDDDDDDDDD", "Wham!", "Last Christmas")), keptOut = true, joinFrom = 1201, joinTo = 1231)
        assertEquals(listOf("1", "2"), ids(Everything.build(library, listOf(added, christmas), today = 715)))
        assertEquals(listOf(lastChristmas.id, "1", "2"), ids(Everything.build(library, listOf(added, christmas), today = 1223)))
    }

    @Test
    fun `an ordinary playlist's video isn't in Everything`() {
        assertEquals(listOf("1", "2"), ids(Everything.build(library, listOf(playlist("friday", videos = listOf(takeOnMe))), today = 1223)))
    }
}
