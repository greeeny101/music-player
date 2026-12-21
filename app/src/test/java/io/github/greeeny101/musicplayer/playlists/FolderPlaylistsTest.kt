package io.github.greeeny101.musicplayer.playlists

import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.TrackSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FolderPlaylistsTest {

    private fun song(id: String, folder: String, file: String = "$id.mp3") =
        Track(id = id, title = id, artist = "A", durationSec = 200, folder = folder, fileName = file)

    @Test
    fun `the folder right inside Music Playlists names the playlist`() {
        assertEquals("Christmas", FolderPlaylists.folderName("/Music/Playlists/Christmas"))
        assertEquals("Christmas", FolderPlaylists.folderName("/Music/Playlists/Christmas/Classics"))
        assertEquals("City songs", FolderPlaylists.folderName("/music/playlists/City songs"))
    }

    @Test
    fun `other folders aren't playlists`() {
        assertNull(FolderPlaylists.folderName("/Music/Playlists"))
        assertNull(FolderPlaylists.folderName("/Music/Library/ABBA/ABBA - Arrival"))
        assertNull(FolderPlaylists.folderName("/Music/VA - 80s Top Hits - (2025)"))
        assertNull(FolderPlaylists.folderName("/Download/Playlists/Christmas"))
        assertNull(FolderPlaylists.folderName("/"))
    }

    @Test
    fun `songs are grouped by folder, subfolders included, in folder and file order`() {
        val library = listOf(
            song("3", "/Music/Playlists/Christmas", "03 - Three.mp3"),
            song("1", "/Music/Playlists/Christmas", "01 - One.mp3"),
            song("sub", "/Music/Playlists/Christmas/Classics", "01 - Old.mp3"),
            song("city", "/Music/Playlists/City songs"),
            song("other", "/Music/Library/Someone"),
        )
        val folders = FolderPlaylists.songsByFolder(library)
        assertEquals(setOf("christmas", "city songs"), folders.keys)
        assertEquals(listOf("1", "3", "sub"), folders.getValue("christmas").trackIds)
        assertEquals("Christmas", folders.getValue("christmas").name)
    }

    @Test
    fun `the same folder on the tablet and a card is one playlist, whatever the case`() {
        // Android's media list gives the same relative folder for each storage.
        val library = listOf(
            song("tablet", "/Music/Playlists/Christmas"),
            song("card", "/Music/Playlists/christmas"),
        )
        val folders = FolderPlaylists.songsByFolder(library)
        assertEquals(1, folders.size)
        assertEquals(setOf("tablet", "card"), folders.getValue("christmas").trackIds.toSet())
    }

    @Test
    fun `YouTube songs are never in a folder`() {
        val video = Track(id = "yt:x", title = "x", artist = "c", durationSec = 0, folder = "/Music/Playlists/X", source = TrackSource.YOUTUBE)
        assertEquals(emptyMap<String, FolderPlaylists.Folder>(), FolderPlaylists.songsByFolder(listOf(video)))
    }

    @Test
    fun `only folders not made before get a playlist`() {
        val folders = FolderPlaylists.songsByFolder(
            listOf(song("a", "/Music/Playlists/Christmas"), song("b", "/Music/Playlists/Football"), song("c", "/Music/Playlists/Abba")),
        )
        // Christmas already has one; Football's was deleted, which is remembered by its key.
        val made = FolderPlaylists.toCreate(folders, knownKeys = setOf("christmas", "football"))
        assertEquals(listOf("Abba"), made.map { it.name })
    }

    @Test
    fun `a name already used gets a note`() {
        assertEquals("Christmas", FolderPlaylists.playlistName("Christmas", listOf("Friday night")))
        assertEquals("Christmas (folder)", FolderPlaylists.playlistName("Christmas", listOf("christmas")))
        assertEquals("Christmas (folder 2)", FolderPlaylists.playlistName("Christmas", listOf("Christmas", "Christmas (folder)")))
    }
}
