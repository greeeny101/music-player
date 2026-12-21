package io.github.greeeny101.musicplayer.library

import io.github.greeeny101.musicplayer.library.LibrarySort.Column
import io.github.greeeny101.musicplayer.model.Decade
import io.github.greeeny101.musicplayer.model.Track
import org.junit.Assert.assertEquals
import org.junit.Test

class LibrarySortTest {

    private fun song(
        title: String,
        artist: String = "A",
        year: Int? = null,
        decade: Decade? = null,
        added: Long = 0,
        genre: String? = null,
        seconds: Int = 200,
    ) = Track(id = title, title = title, artist = artist, durationSec = seconds, year = year, guessedDecade = decade, addedAt = added, genre = genre)

    private fun List<Track>.titles() = map { it.title }

    @Test
    fun `title sorts ignoring case`() {
        val songs = listOf(song("cars"), song("Billie Jean"), song("Africa"))
        assertEquals(listOf("Africa", "Billie Jean", "cars"), LibrarySort().sort(songs).titles())
        assertEquals(listOf("cars", "Billie Jean", "Africa"), LibrarySort(Column.TITLE, descending = true).sort(songs).titles())
    }

    @Test
    fun `artist ignores a leading The`() {
        val songs = listOf(
            song("Mr Brightside", "The Killers"),
            song("Locomotion", "Kylie Minogue"),
            song("Roxanne", "The Police"),
            song("This Is the Day", "The The"),
            song("Thriller", "Michael Jackson"),
        )
        assertEquals(
            listOf("Mr Brightside", "Locomotion", "Thriller", "Roxanne", "This Is the Day"),
            LibrarySort(Column.ARTIST).sort(songs).titles(),
        )
        assertEquals("Killers", LibrarySort.artistSortName("The Killers"))
        assertEquals("The The", LibrarySort.artistSortName("The The"))
        assertEquals("Theatre of Hate", LibrarySort.artistSortName("Theatre of Hate"))
    }

    @Test
    fun `same artist sorts by title`() {
        val songs = listOf(song("Thriller", "Michael Jackson"), song("Bad", "Michael Jackson"))
        assertEquals(listOf("Bad", "Thriller"), LibrarySort(Column.ARTIST).sort(songs).titles())
        // Reversing the artists keeps each artist's songs A-Z.
        assertEquals(listOf("Bad", "Thriller"), LibrarySort(Column.ARTIST, descending = true).sort(songs).titles())
    }

    @Test
    fun `year goes by decade then year, with no-year songs last both ways`() {
        val songs = listOf(
            song("Unknown"),
            song("Eighties no year", decade = Decade.EIGHTIES),
            song("1985", year = 1985, decade = Decade.EIGHTIES),
            song("1979", year = 1979, decade = Decade.SEVENTIES),
            song("1982", year = 1982, decade = Decade.EIGHTIES),
        )
        assertEquals(
            listOf("1979", "1982", "1985", "Eighties no year", "Unknown"),
            LibrarySort(Column.YEAR).sort(songs).titles(),
        )
        assertEquals(
            listOf("Eighties no year", "1985", "1982", "1979", "Unknown"),
            LibrarySort(Column.YEAR, descending = true).sort(songs).titles(),
        )
    }

    @Test
    fun `added starts newest first, with unknown dates last`() {
        val songs = listOf(song("Old", added = 1_000), song("Unknown"), song("New", added = 9_000))
        val first = LibrarySort().tap(Column.ADDED)
        assertEquals(LibrarySort(Column.ADDED, descending = true), first)
        assertEquals(listOf("New", "Old", "Unknown"), first.sort(songs).titles())
        assertEquals(listOf("Old", "New", "Unknown"), first.tap(Column.ADDED).sort(songs).titles())
    }

    @Test
    fun `genre sorts A-Z, with no-genre songs last both ways`() {
        val songs = listOf(song("None"), song("Rock song", genre = "Rock"), song("Disco song", genre = "disco"))
        assertEquals(listOf("Disco song", "Rock song", "None"), LibrarySort(Column.GENRE).sort(songs).titles())
        assertEquals(listOf("Rock song", "Disco song", "None"), LibrarySort(Column.GENRE, descending = true).sort(songs).titles())
    }

    @Test
    fun `time starts shortest first`() {
        val songs = listOf(song("Long", seconds = 400), song("Short", seconds = 150), song("Middle", seconds = 240))
        val first = LibrarySort().tap(Column.TIME)
        assertEquals(listOf("Short", "Middle", "Long"), first.sort(songs).titles())
        assertEquals(listOf("Long", "Middle", "Short"), first.tap(Column.TIME).sort(songs).titles())
    }

    @Test
    fun `tapping the same heading reverses it, another heading starts it fresh`() {
        val byArtist = LibrarySort().tap(Column.ARTIST)
        assertEquals(LibrarySort(Column.ARTIST), byArtist)
        assertEquals(LibrarySort(Column.ARTIST, descending = true), byArtist.tap(Column.ARTIST))
        assertEquals(LibrarySort(Column.TITLE), byArtist.tap(Column.ARTIST).tap(Column.TITLE))
    }

    @Test
    fun `saved form reads back, and anything unknown means title order`() {
        val sort = LibrarySort(Column.YEAR, descending = true)
        assertEquals(sort, LibrarySort.decode(sort.encode()))
        assertEquals(LibrarySort(), LibrarySort.decode(null))
        assertEquals(LibrarySort(), LibrarySort.decode("ALBUM:asc"))
    }
}
