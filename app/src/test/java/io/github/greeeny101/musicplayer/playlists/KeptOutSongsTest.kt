package io.github.greeeny101.musicplayer.playlists

import io.github.greeeny101.musicplayer.library.RemovedForGood
import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.YouTubeVideo
import io.github.greeeny101.musicplayer.model.youTubeTrack
import org.junit.Assert.assertEquals
import org.junit.Test

class KeptOutSongsTest {

    private fun tablet(id: String, artist: String, title: String) =
        Track(id = id, title = title, artist = artist, durationSec = 200, uri = "content://media/$id")

    private fun list(id: String, songs: List<Track>, keptOut: Boolean = false, songList: Boolean = false, from: Int? = null, to: Int? = null) =
        Playlist(
            id = id, name = id, trackIds = songs.map { it.id }, videos = songs.filter { it.isYouTube }.associateBy { it.id },
            keptOut = keptOut, isSongList = songList, joinFrom = from, joinTo = to,
        )

    private val wham = tablet("1", "Wham!", "Last Christmas")
    private val slade = tablet("2", "Slade", "Merry Xmas Everybody")
    private val mariah = youTubeTrack(YouTubeVideo("yXQViqx6GMY"), "All I Want for Christmas Is You", "Mariah Carey")
    private val library = listOf(wham, slade)
    private val christmas = list("Christmas", listOf(wham, slade, mariah), keptOut = true)

    private fun of(playlist: Playlist, vararg others: Playlist, removed: RemovedForGood = RemovedForGood()) =
        KeptOutSongs.of(playlist, listOf(playlist) + others, library, removed)

    @Test
    fun `an ordinary playlist holds nothing back`() {
        assertEquals(emptyList<Track>(), of(list("Party", library)).songs)
    }

    @Test
    fun `a kept-out playlist holds back its songs, from the tablet and YouTube`() {
        val found = of(christmas, list("Song list", listOf(wham), songList = true))
        assertEquals(listOf(wham, slade, mariah), found.songs)
        assertEquals("the song list isn't one of the playlists", 0, found.elsewhere)
    }

    @Test
    fun `songs another kept-out playlist has stay out anyway`() {
        val found = of(christmas, list("Xmas 80s", listOf(youTubeTrack(YouTubeVideo("E8gmARGvPlI"), "Last Christmas", "Wham!")), keptOut = true))
        assertEquals(listOf(slade, mariah), found.songs)
    }

    @Test
    fun `its dates make no difference, as they end`() {
        assertEquals(3, of(list("Christmas", listOf(wham, slade, mariah), keptOut = true, from = 101, to = 1231)).songs.size)
    }

    @Test
    fun `songs already removed for good don't count`() {
        val removed = RemovedForGood(listOf(RemovedForGood.Entry(1, "Slade", "Merry Xmas Everybody", 0)))
        assertEquals(listOf(wham, mariah), of(christmas, removed = removed).songs)
    }

    @Test
    fun `counts the songs ordinary playlists would lose, whichever copy they have`() {
        val party = list("Party", listOf(slade, youTubeTrack(YouTubeVideo("E8gmARGvPlI"), "Last Christmas (Remastered)", "Wham!")))
        assertEquals(2, of(christmas, party).elsewhere)
    }
}
