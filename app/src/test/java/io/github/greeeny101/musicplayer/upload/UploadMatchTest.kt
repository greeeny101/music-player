package io.github.greeeny101.musicplayer.upload

import io.github.greeeny101.musicplayer.data.SongListEntry
import io.github.greeeny101.musicplayer.library.SongMatch
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.UNKNOWN_ARTIST
import io.github.greeeny101.musicplayer.upload.UploadMatch.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadMatchTest {

    private fun here(id: String, title: String, artist: String, seconds: Int, file: String = "$id.mp3", size: Long = 1000, listId: String? = null, inFile: Boolean = false) =
        Track(id, title, artist, durationSec = seconds, uri = "content://$id", fileName = file, sizeBytes = size, listId = listId, hasIdInFile = inFile)

    private fun phone(path: String, title: String? = null, artist: String? = null, seconds: Int? = null, size: Long = 5000, listId: String? = null) =
        UploadMatch.Song(path, size, title, artist, seconds, listId)

    private fun kinds(library: List<Track>, vararg songs: UploadMatch.Song) = UploadMatch(library).check(songs.toList()).map { it.kind }

    private val venus = here("1", "Venus", "Bananarama", 218)

    @Test
    fun `a song the tablet hasn't got is sent`() {
        val answer = UploadMatch(listOf(venus)).check(listOf(phone("Mix/a.mp3", "Alive and Kicking", "Simple Minds", 320))).single()
        assertEquals(Kind.SEND, answer.kind)
        assertEquals("Alive and Kicking" to "Simple Minds", answer.title to answer.artist)
        assertNull(answer.tabletId)
    }

    @Test
    fun `the same song at about the same length is here, however its names are written`() {
        val answer = UploadMatch(listOf(venus)).check(listOf(phone("Mix/a.mp3", "VENUS (Remastered)", "bananarama", 226))).single()
        assertEquals(Kind.HERE, answer.kind)
        assertEquals("1", answer.tabletId)
        assertEquals("Venus", answer.title)
    }

    @Test
    fun `more than 10 seconds apart is a different version, and says by how much`() {
        val library = listOf(venus)
        assertEquals(listOf(Kind.HERE), kinds(library, phone("a.mp3", "Venus", "Bananarama", 228)))
        val longer = UploadMatch(library).check(listOf(phone("a.mp3", "Venus (Extended)", "Bananarama", 290))).single()
        assertEquals(Kind.OTHER_VERSION to 72, longer.kind to longer.longerBy)
        assertEquals("Venus (Extended)", longer.title)
        assertNull(longer.tabletId)
        val shorter = UploadMatch(library).check(listOf(phone("a.mp3", "Venus", "Bananarama", 200))).single()
        assertEquals(-18, shorter.longerBy)
    }

    @Test
    fun `with several versions on the tablet, the one of the same length counts`() {
        val live = here("2", "Venus (Live)", "Bananarama", 300)
        val answers = UploadMatch(listOf(venus, live)).check(listOf(phone("a.mp3", "Venus", "Bananarama", 302), phone("b.mp3", "Venus", "Bananarama", 260)))
        assertEquals(listOf("2", null), answers.map { it.tabletId })
        assertEquals(-40, answers[1].longerBy)
    }

    @Test
    fun `the companion's copy is used when the tablet has two`() {
        val companions = here("9", "Venus", "Bananarama", 221, listId = "vid12345678", inFile = true)
        assertEquals("9", UploadMatch(listOf(venus, companions)).check(listOf(phone("a.mp3", "Venus", "Bananarama", 218))).single().tabletId)
    }

    @Test
    fun `the song list's id inside the file is certain`() {
        val companions = here("9", "Venus", "Bananarama", 221, listId = "vid12345678", inFile = true)
        val answer = UploadMatch(listOf(companions)).check(listOf(phone("a.mp3", "Another name", "Someone", 100, listId = "vid12345678"))).single()
        assertEquals(Kind.HERE to "9", answer.kind to answer.tabletId)
    }

    @Test
    fun `names that match the song list find the tablet's copy by its id`() {
        val copy = here("9", "Mr. Brightside", "Killers", 222, listId = "vid12345678")
        val list = SongMatch.keys("The Killers", "Mr Brightside").associateWith { SongListEntry(it, 2004, null, listIds = "vid12345678") }
        assertEquals(Kind.HERE, UploadMatch(listOf(copy), list).check(listOf(phone("a.mp3", "Mr Brightside", "The Killers", 222))).single().kind)
    }

    @Test
    fun `the very same file is here, even with no names in it`() {
        val untagged = here("5", "Track 07", UNKNOWN_ARTIST, 60, file = "Track 07.mp3", size = 777)
        val answer = UploadMatch(listOf(untagged)).check(listOf(phone("Mix/track 07.mp3", size = 777))).single()
        assertEquals(Kind.HERE to "5", answer.kind to answer.tabletId)
        assertNull(answer.artist)
        assertEquals(listOf(Kind.UNSURE), kinds(listOf(untagged), phone("Mix/Track 07.mp3", size = 778)))
    }

    @Test
    fun `another song with the same file name and size isn't the same file`() {
        val one = here("5", "Kill Song", "Someone", 60, file = "1.mp3", size = 777)
        val other = phone("Mix/1.mp3", "Drop Song", "Someone Else", 60, size = 777)
        assertEquals(listOf(Kind.SEND), kinds(listOf(one), other))
        assertEquals(listOf(Kind.SEND, Kind.SEND), kinds(emptyList(), other, phone("Mix/CD2/1.mp3", "Third Song", "Someone Else", 60, size = 777)))
        val greek = here("6", "\u0396\u03ae\u03c4\u03b1", "X", 60, file = "2.mp3", size = 888)
        assertEquals(listOf(Kind.HERE), kinds(listOf(greek), phone("Mix/2.mp3", "\u0396\u03ae\u03c4\u03b1", "X", size = 888)))
    }

    @Test
    fun `a file whose name was changed when it was saved is still known`() {
        val saved = here("5", "What", UNKNOWN_ARTIST, 60, file = UploadStore.safeName("What? 1:2.mp3"), size = 777)
        assertEquals(listOf(Kind.HERE), kinds(listOf(saved), phone("Mix/What? 1:2.mp3", size = 777)))
    }

    @Test
    fun `no names or no length can't be told, and is sent`() {
        val answers = UploadMatch(listOf(venus)).check(listOf(phone("Mix/Track 01.mp3", seconds = 218), phone("Mix/b.mp3", "Venus", "Bananarama")))
        assertEquals(listOf(Kind.UNSURE, Kind.UNSURE), answers.map { it.kind })
        assertTrue(answers.all { it.kind.toSend })
        assertEquals("Track 01", answers[0].title)
    }

    @Test
    fun `an untagged file's name says what it is`() {
        assertEquals(listOf(Kind.HERE), kinds(listOf(venus), phone("Mix/006. Bananarama - Venus.mp3", seconds = 218)))
    }

    @Test
    fun `a song twice on the phone goes once`() {
        assertEquals(
            listOf(Kind.SEND, Kind.REPEAT, Kind.SEND, Kind.HERE, Kind.REPEAT),
            kinds(
                listOf(venus),
                phone("Mix/1.mp3", "Gold", "Spandau Ballet", 240),
                phone("Mix/old/1 again.mp3", "Gold", "Spandau Ballet", 238, size = 6000),
                phone("Mix/2.mp3", "Gold (12\" Mix)", "Spandau Ballet", 430, size = 9000), // another version: both go
                phone("Mix/3.mp3", "Venus", "Bananarama", 218),
                phone("Mix/4.mp3", "Venus", "Bananarama", 219, size = 6000),
            ),
        )
    }

    @Test
    fun `untagged songs with the same name on two discs both go, unless they're the same file`() {
        assertEquals(
            listOf(Kind.UNSURE, Kind.UNSURE, Kind.REPEAT),
            kinds(emptyList(), phone("Mix/CD1/Track 01.mp3", size = 10), phone("Mix/CD2/Track 01.mp3", size = 20), phone("Mix/CD3/Track 01.mp3", size = 10)),
        )
    }

    @Test
    fun `songs that only play from YouTube aren't on the tablet`() {
        val video = venus.copy(id = "yt:abc", uri = null)
        assertEquals(listOf(Kind.SEND), kinds(listOf(video), phone("a.mp3", "Venus", "Bananarama", 218)))
    }
}
