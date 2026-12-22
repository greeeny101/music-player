package io.github.greeeny101.musicplayer.playlists

import io.github.greeeny101.musicplayer.playlists.PlaylistSort.Column
import io.github.greeeny101.musicplayer.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistSortTest {

    private fun song(title: String, year: Int? = null, seconds: Int = 200) =
        Track(id = title, title = title, artist = "A", durationSec = seconds, year = year)

    private val songs = listOf(song("Cars", 1979, 230), song("Africa", 1982, 295), song("Zombie", 1994, 306), song("Hello", null, 250))
    private val from = mapOf("Cars" to 1, "Africa" to 0, "Zombie" to 3, "Hello" to 1)
    private fun sorted(sort: PlaylistSort) = sort.sort(songs) { from.getValue(it.title) }.map { it.title }

    @Test
    fun `opens in the playlist's own order, and only that order can be dragged`() {
        val sort = PlaylistSort()
        assertSame(songs, sort.sort(songs) { 0 })
        assertTrue(sort.inPlaylistOrder)
        assertEquals(listOf("Hello", "Zombie", "Africa", "Cars"), sorted(sort.tap(Column.PLACE)))
        assertFalse(sort.tap(Column.PLACE).inPlaylistOrder)
        assertFalse(sort.tap(Column.TITLE).inPlaylistOrder)
    }

    @Test
    fun `title, year and time sort like the Library, tapping again reverses`() {
        val byTitle = PlaylistSort().tap(Column.TITLE)
        assertEquals(listOf("Africa", "Cars", "Hello", "Zombie"), sorted(byTitle))
        assertEquals(listOf("Zombie", "Hello", "Cars", "Africa"), sorted(byTitle.tap(Column.TITLE)))
        // A song with no year stays at the end either way round.
        assertEquals(listOf("Cars", "Africa", "Zombie", "Hello"), sorted(PlaylistSort(Column.YEAR)))
        assertEquals(listOf("Zombie", "Africa", "Cars", "Hello"), sorted(PlaylistSort(Column.YEAR, descending = true)))
        assertEquals(listOf("Cars", "Hello", "Africa", "Zombie"), sorted(PlaylistSort(Column.TIME)))
    }

    @Test
    fun `genre sorts A to Z with songs that have none last, tapping again reverses`() {
        val genres = listOf(
            song("Cars").copy(genre = "New Wave & Synth-pop"),
            song("Africa").copy(genre = "Rock"),
            song("Zombie").copy(genre = "Indie & Alternative"),
            song("Hello"),
            song("Thriller").copy(genre = "Pop", genreOverride = "Funk & Disco"),
        )
        val byGenre = PlaylistSort().tap(Column.GENRE)
        assertEquals(listOf("Thriller", "Zombie", "Cars", "Africa", "Hello"), byGenre.sort(genres) { 0 }.map { it.title })
        assertEquals(listOf("Africa", "Cars", "Zombie", "Thriller", "Hello"), byGenre.tap(Column.GENRE).sort(genres) { 0 }.map { it.title })
        assertFalse(byGenre.inPlaylistOrder)
    }

    @Test
    fun `plays from groups the songs, keeping the playlist's order in each group`() {
        assertEquals(listOf("Africa", "Cars", "Hello", "Zombie"), sorted(PlaylistSort(Column.FROM)))
        assertEquals(listOf("Zombie", "Cars", "Hello", "Africa"), sorted(PlaylistSort(Column.FROM, descending = true)))
    }
}
