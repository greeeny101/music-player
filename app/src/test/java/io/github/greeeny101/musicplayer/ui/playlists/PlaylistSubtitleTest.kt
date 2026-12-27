package io.github.greeeny101.musicplayer.ui.playlists

import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.upload.Uploads
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistSubtitleTest {

    private val playlist = Playlist("1", "Friday Disco", trackIds = List(277) { "$it" }, arriving = 23)

    @Test
    fun `songs still to come from a phone are counted and said`() {
        assertEquals("300 songs · 23 still arriving from a phone", playlistSubtitle(playlist, Uploads.Status("1", sent = 19, of = 42)))
        assertEquals("300 songs · 23 not sent from the phone yet", playlistSubtitle(playlist))
        assertEquals("277 songs", playlistSubtitle(playlist.copy(arriving = 0)))
        assertEquals("1 song", playlistSubtitle(Playlist("1", "One", trackIds = listOf("a"))))
    }

    @Test
    fun `the last songs join a moment after they arrive`() {
        assertEquals("300 songs · the last ones are arriving from a phone", playlistSubtitle(playlist, Uploads.Status("1", sent = 42, of = 42)))
    }

    @Test
    fun `a Private YouTube playlist nobody can check says so`() {
        val list = Playlist(id = "1", name = "Owner's 90s", trackIds = listOf("1", "2"), youTubeListId = "PLabc")
        assertEquals("2 songs · a YouTube playlist", playlistSubtitle(list))
        assertEquals("2 songs · Private on YouTube: sign in", playlistSubtitle(list, signInNeeded = true))
    }
}
