package io.github.greeeny101.musicplayer.playlists

import io.github.greeeny101.musicplayer.data.PlaylistSongEntity
import io.github.greeeny101.musicplayer.playlists.YouTubePlaylists.Item
import io.github.greeeny101.musicplayer.playlists.YouTubePlaylists.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubePlaylistsTest {

    private fun item(n: Int, title: String = "Artist $n - Song $n", channel: String = "Channel $n", seconds: Int? = 200, status: Status = Status.OK) =
        Item(vid(n), title, channel, seconds, status)

    /** An 11-character video id. */
    private fun vid(n: Int) = "video%05d".format(n).padEnd(11, 'x')

    private val noYears: (String, String) -> Int? = { _, _ -> null }

    @Test
    fun `each video becomes a song with its artist and title`() {
        val c = YouTubePlaylists.convert(
            listOf(
                item(1, "a-ha - Take On Me (Official Video) [Remastered in 4K]"),
                item(2, "Mr. Brightside", channel = "The Killers - Topic"),
            ),
            2026, noYears,
        )
        val (first, second) = c.entries
        assertEquals("a-ha" to "Take On Me", first.artist to first.title)
        assertEquals("yt:${vid(1)}", first.songId)
        assertEquals(vid(1), first.videoId)
        assertEquals(YouTubePlaylists.watchLink(vid(1)), first.path)
        assertNull(first.kind)
        assertEquals("The Killers" to "Mr. Brightside", second.artist to second.title)
    }

    @Test
    fun `the song list's year, and its way round, win`() {
        // "Title - Artist" upload: the song list knows it the other way round.
        val c = YouTubePlaylists.convert(listOf(item(1, "Wonderwall - Oasis")), 2026) { artist, title ->
            if (artist == "Oasis" && title == "Wonderwall") 1995 else null
        }
        val song = c.entries.single()
        assertEquals("Oasis" to "Wonderwall", song.artist to song.title)
        assertEquals(1995, song.year)
    }

    @Test
    fun `a year in brackets is used when the song list doesn't know the song`() {
        assertEquals(1984, YouTubePlaylists.yearInTitle("Wham! - Last Christmas (1984)", 2026))
        assertEquals(1982, YouTubePlaylists.yearInTitle("Toto - Africa [1982] (Official HD Video)", 2026))
        assertNull(YouTubePlaylists.yearInTitle("Prince - 1999", 2026))
        assertNull(YouTubePlaylists.yearInTitle("Song (2099)", 2026))
        assertNull(YouTubePlaylists.yearInTitle("Song (1066)", 2026))
        assertEquals(1984, YouTubePlaylists.convert(listOf(item(1, "Wham! - Last Christmas (1984)")), 2026, noYears).entries.single().year)
    }

    @Test
    fun `long videos only play by hand`() {
        val c = YouTubePlaylists.convert(listOf(item(1, seconds = 15 * 60), item(2, seconds = 15 * 60 + 1), item(3, seconds = null)), 2026, noYears)
        assertEquals(listOf(null, PlaylistEntries.WHOLE_VIDEO, null), c.entries.map { it.kind })
        assertEquals(1, c.longVideos)
    }

    @Test
    fun `videos that can't play here are left out and counted, repeats kept once`() {
        val c = YouTubePlaylists.convert(
            listOf(
                item(1),
                item(2, status = Status.PRIVATE_OR_DELETED),
                item(3, status = Status.PRIVATE_OR_DELETED),
                item(4, status = Status.NOT_EMBEDDABLE),
                item(5, status = Status.BLOCKED_HERE),
                item(1),
                item(6),
            ),
            2026, noYears,
        )
        assertEquals(listOf(vid(1), vid(6)), c.entries.map { it.videoId })
        assertEquals(mapOf(Status.PRIVATE_OR_DELETED to 2, Status.NOT_EMBEDDABLE to 1, Status.BLOCKED_HERE to 1), c.leftOut)
        assertEquals(1, c.repeats)
    }

    @Test
    fun `a change is what's new and what's gone since last time`() {
        val change = YouTubePlaylists.change(listOf(vid(1), vid(2), vid(3)), listOf(vid(4), vid(1), vid(3), vid(5), vid(4)))
        assertEquals(listOf(vid(4), vid(5)), change.added)
        assertEquals(setOf(vid(2)), change.removed)
        // Only reordered on YouTube: no change.
        assertTrue(YouTubePlaylists.change(listOf(vid(1), vid(2)), listOf(vid(2), vid(1))).isEmpty)
        assertEquals("3 new, 1 removed", YouTubePlaylists.changeText(3, 1))
        assertEquals("1 removed", YouTubePlaylists.changeText(0, 1))
    }

    @Test
    fun `an update keeps the tablet's order and edits`() {
        val entries = YouTubePlaylists.convert((1..4).map { item(it) }, 2026, noYears).entries
        val imported = entries.mapIndexed { i, e -> PlaylistSongEntity.of(e, 7, i) }
        // On the tablet: song 2 taken out, song 4 moved to the top, a tablet song added; song 3's video went and
        // became a song to find (its watch link still says which video it was).
        val song3 = imported[2].copy(songId = "find:artist 3|song 3", videoId = null)
        val edited = listOf(imported[3], imported[0], song3, PlaylistSongEntity(7, 3, "tablet-song"))
        // On YouTube: song 3 removed, songs 2 (taken out on the tablet) and 5 added.
        val now = YouTubePlaylists.convert(listOf(1, 2, 4, 5).map { item(it) }, 2026, noYears).entries
        val change = YouTubePlaylists.change((1..4).map(::vid), listOf(1, 2, 4, 5).map(::vid))
        val after = YouTubePlaylists.applyUpdate(edited, now.filter { it.videoId in change.added }, change.removed)
        assertEquals(listOf("yt:${vid(4)}", "yt:${vid(1)}", "tablet-song", "yt:${vid(5)}"), after.map { it.songId })
        assertEquals(listOf(0, 1, 2, 3), after.map { it.position })
    }
}
