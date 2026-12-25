package io.github.greeeny101.musicplayer.library

import io.github.greeeny101.musicplayer.library.SongListChanges.Change
import io.github.greeeny101.musicplayer.library.SongListChanges.Listed
import io.github.greeeny101.musicplayer.library.SongListChanges.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SongListChangesTest {

    private fun listed(artist: String?, title: String, year: Int? = null, genre: String? = null, vararg ids: String) =
        Listed(Song(artist, title), year, genre, ids.toList(), SongMatch.keys(artist, title))

    @Test
    fun `songs added and removed, and years and genres changed`() {
        val changes = SongListChanges.between(
            before = listOf(
                listed("Michael Jackson", "Thriller", 2008, "Pop", "a"),
                listed("Westlife", "Fool Again", 1999, "Pop", "b"),
                listed("Enya", "Orinoco Flow", 1988, null, "c"),
            ),
            after = listOf(
                listed("Michael Jackson", "Thriller", 1982, "Pop", "a"),
                listed("Enya", "Orinoco Flow", 1988, "Country & Folk", "c"),
                listed("Queen", "Radio Ga Ga", 1984, "Rock", "d"),
            ),
        )
        assertEquals(listOf(Song("Queen", "Radio Ga Ga")), changes.added)
        assertEquals(listOf(Song("Westlife", "Fool Again")), changes.removed)
        assertEquals(listOf(Change(Song("Michael Jackson", "Thriller"), "2008", "1982")), changes.years)
        assertEquals(listOf(Change(Song("Enya", "Orinoco Flow"), null, "Country & Folk")), changes.genres)
        assertEquals("+1 song, 1 removed, 1 year and 1 genre changed", changes.summary())
    }

    @Test
    fun `a song whose name was put right, or that got a video, isn't a new song`() {
        val changes = SongListChanges.between(
            before = listOf(
                listed("Summer Nights (From", "Grease", 1978, null, "video1"),
                listed("Erasure", "A Little Respect", 1988, null, "tablet:0123456789"),
            ),
            after = listOf(
                listed("John Travolta & Olivia Newton-John", "Summer Nights", 1978, null, "video1"),
                listed("Erasure", "A Little Respect", 1988, null, "video2"),
            ),
        )
        assertTrue(changes.isEmpty)
        assertEquals("no songs, years or genres changed", changes.summary())
    }

    @Test
    fun `a list imported before songs had ids is compared by name`() {
        val changes = SongListChanges.between(
            before = listOf(listed("The Police", "Roxanne", 1978)),
            after = listOf(listed("Police", "Roxanne (Remastered)", 1978, null, "x")),
        )
        assertTrue(changes.isEmpty)
    }

    @Test
    fun `a duet doesn't take the place of the singer's own song`() {
        val solo = listed("Elton John", "Sorry", 1976, null, "solo")
        val duet = listed("Elton John & Blue", "Sorry", 2002, null, "duet")
        // The duet comes first and could be taken for the solo song by its main artist.
        val changes = SongListChanges.between(before = listOf(solo.copy(ids = emptyList())), after = listOf(duet, solo))
        assertEquals(listOf(duet.song), changes.added)
        assertTrue(changes.removed.isEmpty() && changes.years.isEmpty())
    }

    @Test
    fun `the summary leaves out what didn't change`() {
        val song = Song("A", "B")
        assertEquals("+2 songs", SongListChanges(added = listOf(song, song)).summary())
        assertEquals("3 songs removed", SongListChanges(removed = listOf(song, song, song)).summary())
        assertEquals("2 genres changed", SongListChanges(genres = List(2) { Change(song, null, "Pop") }).summary())
        assertEquals("+1,200 songs, 5 years changed", SongListChanges(List(1200) { song }, years = List(5) { Change(song, "1990", null) }).summary())
    }

    @Test
    fun `an update is the same after saving and reading it`() {
        val update = SongListUpdate(
            at = 1_766_650_000_000,
            source = SongListUpdate.Source.GITHUB,
            songs = 3916,
            changes = SongListChanges(
                added = listOf(Song(null, "80s mix"), Song("Queen", "Radio Ga Ga")),
                removed = listOf(Song("Westlife", "Fool Again")),
                years = listOf(Change(Song("Enya", "Orinoco Flow"), null, "1988")),
                genres = listOf(Change(Song("Blondie", "Heart of Glass"), "Pop", null)),
            ),
        )
        assertEquals(update, SongListUpdate.fromText(update.toText()))
        val nothing = update.copy(changes = SongListChanges())
        assertEquals(nothing, SongListUpdate.fromText(nothing.toText()))
        val first = update.copy(source = SongListUpdate.Source.BY_HAND, changes = null)
        assertEquals(first, SongListUpdate.fromText(first.toText()))
        assertEquals("3,916 songs", first.summary())
    }

    @Test
    fun `odd names and files don't break it`() {
        val odd = SongListUpdate(1, SongListUpdate.Source.GITHUB, 1, SongListChanges(added = listOf(Song("A\tB", "C\nD"))))
        assertEquals(listOf(Song("A B", "C D")), SongListUpdate.fromText(odd.toText())!!.changes!!.added)
        assertNull(SongListUpdate.fromText(""))
        assertNull(SongListUpdate.fromText("something else"))
        assertNull(SongListUpdate.fromText("list\tx\tGITHUB\t1\tchanges"))
    }
}
