package io.github.greeeny101.musicplayer.youtube

import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.YouTubeVideo
import io.github.greeeny101.musicplayer.model.youTubeTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TabletMatchTest {

    private fun song(id: String, artist: String, title: String, hidden: Boolean = false) =
        Track(id = id, title = title, artist = artist, durationSec = 200, uri = "content://media/$id", hidden = hidden)

    private val library = listOf(
        song("1", "The Killers", "Mr. Brightside"),
        song("2", "ABBA", "Dancing Queen"),
        song("3", "Adele", "Hello"),
        song("4", "a-ha", "Take On Me (2016 Remaster)"),
        song("5", "Tina Turner & Eros Ramazzotti", "Cose Della Vita"),
        song("6", "Earth, Wind & Fire", "September"),
    )
    private val match = TabletMatch(library)

    private fun video(title: String, channel: String) = youTubeTrack(YouTubeVideo("abcdefghijk"), title, channel)

    private fun found(title: String, channel: String) = match.find(video(title, channel))?.id

    @Test
    fun `a search result is the song only if artist and title match`() {
        val results = listOf(
            video("Fireball (Cover) - Some Singer", "Some Singer"),
            video("Pitbull - Fireball ft. John Ryan (Official Video)", "PitbullVEVO"),
            video("Fireball", "Pitbull - Topic"),
        )
        assertEquals(results[1], TabletMatch.firstMatching(results, "Pitbull", "Fireball"))
        assertEquals(results[2], TabletMatch.firstMatching(results.drop(2), "Pitbull", "Fireball [Explicit]"))
        assertNull(TabletMatch.firstMatching(results.take(1), "Pitbull", "Fireball"))
        // No artist known: the title alone.
        assertEquals(results[1], TabletMatch.firstMatching(results.drop(1), null, "Fireball"))
    }

    @Test
    fun `finds the song from Artist - Title`() {
        assertEquals("1", found("The Killers - Mr. Brightside (Official Music Video) [4K]", "TheKillersVEVO"))
        assertEquals("2", found("ABBA - Dancing Queen (Official Lyric Video)", "ABBA"))
        assertEquals("4", found("a-ha - Take On Me (Official Video) [Remastered in 4K]", "a-ha"))
        assertEquals("6", found("Earth, Wind & Fire - September (Official HD Video)", "Earth, Wind & Fire"))
    }

    @Test
    fun `finds the song from the channel when the title has no artist`() {
        assertEquals("1", found("Mr. Brightside", "The Killers - Topic"))
        assertEquals("1", found("Mr Brightside (Official Video)", "TheKillersVEVO"))
        assertEquals("2", found("Dancing Queen", "ABBA Official"))
    }

    @Test
    fun `reads Title - Artist and Title pipe Artist`() {
        assertEquals("1", found("Mr Brightside - The Killers", "Some Uploader"))
        assertEquals("3", found("Hello | Adele", "Lyrics Channel"))
        assertEquals("5", found("Tina Turner - Cose della vita", "Music Archive"))
    }

    @Test
    fun `live and remix videos still match, so staff are asked`() {
        assertEquals("1", found("The Killers - Mr. Brightside (Live At Wembley Stadium)", "The Killers"))
    }

    @Test
    fun `a cover by someone else or another song doesn't match`() {
        assertNull(found("Hello - Lionel Richie", "LionelRichieVEVO"))
        assertNull(found("Mr. Brightside (cover)", "Pub Band Covers"))
        assertNull(found("The Killers - Somebody Told Me", "TheKillersVEVO"))
    }

    @Test
    fun `prefers a song that isn't hidden`() {
        val m = TabletMatch(listOf(song("h", "ABBA", "Dancing Queen", hidden = true), song("v", "ABBA", "Dancing Queen")))
        assertEquals("v", m.find(video("ABBA - Dancing Queen", "ABBA"))?.id)
    }

    @Test
    fun `tidies YouTube titles`() {
        assertEquals("Mr. Brightside - The Killers", TabletMatch.tidy("Mr. Brightside (Official Video) | The Killers"))
        assertEquals("Hello", TabletMatch.tidy("\"Hello\" Official Music Video HD"))
        assertEquals("TheKillers", TabletMatch.channelArtist("TheKillersVEVO"))
        assertEquals("The Killers", TabletMatch.channelArtist("The Killers - Topic"))
    }

    @Test
    fun `finds a number one by artist and title`() {
        assertEquals("1", match.findSong("The Killers", "Mr. Brightside")?.id)
        assertEquals("4", match.findSong("A-ha", "Take On Me")?.id)
        // A double A-side matches either song.
        assertEquals("2", match.findSong("ABBA", "Knowing Me, Knowing You / Dancing Queen")?.id)
        assertEquals(null, match.findSong("Adele", "Someone Like You"))
    }

    @Test
    fun `the very video a tablet copy was made for is found, whatever it's called`() {
        val copy = song("7", "AHA", "Take On Me 7inch").copy(listId = "abcdefghijk", hasIdInFile = true)
        val withCopy = TabletMatch(library + copy)
        assertEquals("7", withCopy.find(video("best of 80s!!", "someone"))?.id)
        assertEquals("7", withCopy.findListed("abcdefghijk")?.id)
        assertNull(match.find(video("best of 80s!!", "someone")))
    }

    @Test
    fun `the companion's copy is offered before another, unless it's hidden`() {
        val copy = song("7", "ABBA", "Dancing Queen").copy(listId = "dq", hasIdInFile = true)
        assertEquals("7", TabletMatch(library + copy).findSong("ABBA", "Dancing Queen")?.id)
        assertEquals("2", TabletMatch(library + copy.copy(hidden = true)).findSong("ABBA", "Dancing Queen")?.id)
    }
}
