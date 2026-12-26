package io.github.greeeny101.musicplayer.upload

import io.github.greeeny101.musicplayer.data.PlaylistSongEntity
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.playlists.PlaylistEntries
import io.github.greeeny101.musicplayer.upload.UploadMatch.Answer
import io.github.greeeny101.musicplayer.upload.UploadMatch.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadPlaylistTest {

    private fun song(name: String, size: Long = 100) = UploadMatch.Song("Mix/$name.mp3", size)

    private val songs = listOf(song("a"), song("b"), song("c"), song("d"))
    private val answers = listOf(
        Answer(Kind.SEND, "A", "One"),
        Answer(Kind.HERE, "B", "Two", tabletId = "20"),
        Answer(Kind.REPEAT, "A", "One"),
        Answer(Kind.UNSURE, "d", null),
    )
    private val a = UploadPlaylist.mark(songs[0])
    private val d = UploadPlaylist.mark(songs[3])

    private fun rows(entries: List<PlaylistEntries.Entry>) = entries.mapIndexed { i, e -> PlaylistSongEntity.of(e, 1, i) }

    @Test
    fun `every ticked song is in the playlist, in order, the ones to come under a mark`() {
        val entries = UploadPlaylist.entries(songs, answers, setOf(0, 1, 2, 3))
        assertEquals(listOf(a, "20", d), entries.map { it.songId })
        assertEquals(listOf("A", "B", "d"), entries.map { it.title })
        assertTrue(a.startsWith(PlaylistEntries.UPLOAD))
        assertEquals(listOf("20"), UploadPlaylist.entries(songs, answers, setOf(1)).map { it.songId })
    }

    @Test
    fun `a mark is one file's`() {
        assertEquals(a, UploadPlaylist.mark(song("a")))
        assertNotEquals(a, UploadPlaylist.mark(song("a", size = 101)))
        assertNotEquals(a, d)
    }

    @Test
    fun `adding leaves out songs the playlist has, also under another saved id`() {
        val entries = UploadPlaylist.entries(songs, answers, setOf(0, 1, 3))
        assertEquals(listOf(d), UploadPlaylist.notIn(rows(entries.take(1)), listOf("20"), entries).map { it.songId })
    }

    @Test
    fun `carrying on keeps the order and gives what came last time its tablet copy`() {
        val before = rows(UploadPlaylist.entries(songs, answers, setOf(0, 1, 3)))
        // "a" had arrived without the playlist noticing; "d" is still to come.
        val now = listOf(Answer(Kind.HERE, "A", "One", tabletId = "10"), answers[1], answers[2], answers[3])
        val entries = UploadPlaylist.entries(songs, now, setOf(0, 1, 3))
        assertEquals(listOf("10", "20", d), UploadPlaylist.resume(before, listOf("20"), entries).map { it.songId })
    }

    @Test
    fun `carrying on without a song takes it out, and a new one goes at the end`() {
        val before = rows(UploadPlaylist.entries(songs, answers, setOf(0, 1)))
        val entries = UploadPlaylist.entries(songs, answers, setOf(1, 3))
        assertEquals(listOf("20", d), UploadPlaylist.resume(before, listOf("20"), entries).map { it.songId })
    }

    @Test
    fun `carrying on leaves staff's own changes alone`() {
        val staffs = PlaylistSongEntity.of(PlaylistEntries.Entry("77"), 1, 0)
        val before = listOf(staffs) + rows(UploadPlaylist.entries(songs, answers, setOf(0)))
        assertEquals(listOf("77", a), UploadPlaylist.resume(before, listOf("77"), UploadPlaylist.entries(songs, answers, setOf(0))).map { it.songId })
    }

    @Test
    fun `songs left out last time start without a tick`() {
        val before = rows(UploadPlaylist.entries(songs, answers, setOf(0, 1)))
        assertEquals(setOf(2, 3), UploadPlaylist.leftOut(songs, answers, before, listOf("20")))
    }

    @Test
    fun `a song that arrived just before the app was closed is found by its file`() {
        val rows = rows(UploadPlaylist.entries(songs, answers, setOf(0, 1, 3)))
        val library = listOf(
            Track("50", "A", "One", durationSec = 60, uri = "content://50", fileName = "a.mp3", sizeBytes = 100),
            Track("51", "Another song", "Two", durationSec = 60, uri = "content://51", fileName = "d.mp3", sizeBytes = 100),
        )
        val waiting = rows.filter { it.songId.startsWith(PlaylistEntries.UPLOAD) }
        // Not "d": the tablet's d.mp3 is another song of the same size.
        assertEquals(mapOf(a to "50"), UploadPlaylist.arrivedUnnoticed(waiting, library))
    }

    @Test
    fun `files keep their folders on the tablet, always inside Uploads`() {
        assertEquals("Music/MusicPlayer/Uploads/", UploadStore.safeFolder("01 Venus.mp3"))
        assertEquals("Music/MusicPlayer/Uploads/80s Hits/CD 1/", UploadStore.safeFolder("80s Hits/CD 1/01 Venus.mp3"))
        assertEquals("Music/MusicPlayer/Uploads/etc/", UploadStore.safeFolder("../../etc/./x.mp3"))
        assertEquals("AC_DC - What_.mp3", UploadStore.safeName("AC/DC - What?.mp3"))
        assertEquals("hidden.mp3", UploadStore.safeName(".hidden.mp3"))
        val long = UploadStore.safeName("x".repeat(300) + ".flac")
        assertTrue(long.length <= 120 && long.endsWith(".flac"))
    }
}
