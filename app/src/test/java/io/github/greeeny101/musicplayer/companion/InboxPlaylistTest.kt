package io.github.greeeny101.musicplayer.companion

import io.github.greeeny101.musicplayer.companion.InboxPlaylist.Kind
import io.github.greeeny101.musicplayer.companion.InboxPlaylist.Song
import io.github.greeeny101.musicplayer.data.SongListEntry
import io.github.greeeny101.musicplayer.library.SongList
import io.github.greeeny101.musicplayer.library.SongMatch
import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.UNKNOWN_ARTIST
import io.github.greeeny101.musicplayer.model.YouTubeVideo
import io.github.greeeny101.musicplayer.model.youTubeTrack
import io.github.greeeny101.musicplayer.playlists.PlaylistEntries
import io.github.greeeny101.musicplayer.playlists.PlaylistEntries.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class InboxPlaylistTest {

    private fun tablet(id: String, artist: String, title: String, listId: String? = null, year: Int? = null) =
        Track(id = id, title = title, artist = artist, year = year, durationSec = 225, listId = listId, inSongList = listId != null)

    private fun listed(artist: String, title: String, id: String) = SongListEntry(SongMatch.keys(artist, title).first(), 1985, null, listIds = id)

    private fun songs(vararg entries: Entry, tablet: List<Track> = emptyList(), list: List<SongListEntry> = emptyList()) =
        InboxPlaylist.songs(entries.toList(), tablet.associateBy { it.id }, SongList.index(list))

    private fun playlist(name: String = "Friday night", songs: List<Song> = listOf(Song("a-ha", "Take on Me"))) =
        InboxPlaylist(name, Kind.FILE, null, keptOut = false, joinFrom = null, joinTo = null, songs = songs)

    // ---------------------------------------------------------------- songs

    @Test
    fun `a tablet song goes with its own names and the song list's id`() {
        val song = songs(Entry("7"), tablet = listOf(tablet("7", "a-ha", "Take on Me", listId = "djV11Xbc914", year = 1985))).single()
        assertEquals(Song("a-ha", "Take on Me", 1985, durationSec = 225, id = "djV11Xbc914"), song)
    }

    @Test
    fun `a YouTube song goes with its video, and the list's id when the list has it`() {
        val entry = Entry("yt:abcdefghijk", title = "Take on Me", artist = "a-ha", videoId = "abcdefghijk")
        assertEquals(Song("a-ha", "Take on Me", videoId = "abcdefghijk"), songs(entry).single())
        // Another upload than the list's, so found by its names.
        assertEquals("djV11Xbc914", songs(entry, list = listOf(listed("A-ha", "Take On Me", "djV11Xbc914"))).single().id)
    }

    @Test
    fun `start and end only for part of a video`() {
        val part = Entry("yt:MIXMIXMIX01@240", title = "Radio Ga Ga", artist = "Queen", videoId = "MIXMIXMIX01", startSec = 240, endSec = 540)
        assertEquals(240 to 540, songs(part).single().let { it.startSec to it.endSec })
        assertEquals(0 to 200, songs(part.copy(startSec = null, endSec = 200)).single().let { it.startSec to it.endSec })
        assertEquals(null to null, songs(part.copy(startSec = 0, endSec = null)).single().let { it.startSec to it.endSec })
    }

    @Test
    fun `a song still to find goes by its names`() {
        val entry = Entry("find:erasure|a little respect", title = "A Little Respect", artist = "Erasure", year = 1988)
        assertEquals(Song("Erasure", "A Little Respect", 1988), songs(entry).single())
    }

    @Test
    fun `long mixes, songs nothing is known about and repeats stay out`() {
        val sent = songs(
            Entry("yt:LONGMIX0001", title = "80s megamix", artist = "Someone", videoId = "LONGMIX0001", kind = PlaylistEntries.WHOLE_VIDEO),
            Entry("8"),
            Entry("gone"),
            Entry("9"),
            Entry("10"),
            tablet = listOf(tablet("8", UNKNOWN_ARTIST, "Track 1"), tablet("9", "Cher", "Believe"), tablet("10", "Cher", "Believe")),
        )
        assertEquals(listOf("Believe"), sent.map { it.title })
    }

    @Test
    fun `a file with no artist still goes when the list knows it`() {
        assertEquals("djV11Xbc914", songs(Entry("8"), tablet = listOf(tablet("8", UNKNOWN_ARTIST, "Track 1", "djV11Xbc914"))).single().id)
    }

    // ---------------------------------------------------------------- the playlist

    @Test
    fun `what kind of playlist it is`() {
        val plain = listOf(Entry("7"), Entry("8"))
        assertEquals(Kind.HAND_MADE, InboxPlaylist.kindOf(null, null, plain))
        assertEquals(Kind.FILE, InboxPlaylist.kindOf(null, null, plain + Entry("9", title = "Believe", artist = "Cher")))
        assertEquals(Kind.FOLDER, InboxPlaylist.kindOf("Christmas", null, plain))
        assertEquals(Kind.YOUTUBE, InboxPlaylist.kindOf(null, "PL123", plain))
    }

    @Test
    fun `sent again when its songs or details change`() {
        val before = playlist()
        assertEquals(before.signature, playlist().signature)
        assertNotEquals(before.signature, playlist(name = "Saturday").signature)
        assertNotEquals(before.signature, before.copy(keptOut = true).signature)
        assertNotEquals(before.signature, before.copy(songs = before.songs + Song("Cher", "Believe")).signature)
        assertNotEquals(before.signature, before.copy(songs = listOf(Song("a-ha", "Take on Me", videoId = "djV11Xbc914"))).signature)
        // Words that run together aren't the same songs.
        assertNotEquals(playlist(songs = listOf(Song("ab", "c"))).signature, playlist(songs = listOf(Song("a", "bc"))).signature)
    }

    @Test
    fun `not sent again for what a new song list fills in`() {
        assertEquals(playlist().signature, playlist(songs = listOf(Song("a-ha", "Take on Me", 1985, durationSec = 225, id = "djV11Xbc914"))).signature)
    }

    @Test
    fun `the file as the companion reads it`() {
        val songs = listOf(
            Song("a-ha", "Take on Me", 1985, "djV11Xbc914", 225, id = "djV11Xbc914"),
            Song("Queen", "Radio \"Ga\\Ga\"\n", videoId = "MIXMIXMIX01", startSec = 240, endSec = 540),
        )
        val file = InboxPlaylist("Noël 🎄", Kind.YOUTUBE, "PL123", keptOut = true, joinFrom = 1201, joinTo = 1226, songs = songs)
        assertEquals(
            """
            {
              "format": 1,
              "name": "Noël \ud83c\udf84",
              "kind": "youtube",
              "youtube_playlist_id": "PL123",
              "kept_out": true,
              "join_from": 1201,
              "join_to": 1226,
              "sent_at": "2026-12-26T09:00:00Z",
              "songs": [
                {"artist": "a-ha", "title": "Take on Me", "year": 1985, "video_id": "djV11Xbc914", "duration": 225, "id": "djV11Xbc914"},
                {"artist": "Queen", "title": "Radio \"Ga\\Ga\"\u000a", "video_id": "MIXMIXMIX01", "start": 240, "end": 540}
              ]
            }

            """.trimIndent(),
            file.toJson(Instant.parse("2026-12-26T09:00:00.123Z")),
        )
        assertTrue(playlist().toJson(Instant.EPOCH).contains("\"youtube_playlist_id\": null,"))
    }

    // ---------------------------------------------------------------- where it goes

    @Test
    fun `one file for each playlist, in the tablet's folder`() {
        assertEquals("inbox/Bar tablet 1/12-1766700000.json", InboxPlaylist.path("Bar tablet 1", 12, 1_766_700_000_123))
        assertEquals("Up-stairs", InboxPlaylist.folderName(" Up/stairs. "))
        assertEquals("Tablet", InboxPlaylist.folderName(" .. "))
        assertEquals(60, InboxPlaylist.folderName("x".repeat(100)).length)
    }

    @Test
    fun `git's own id for a file`() {
        // printf 'hello\n' | git hash-object --stdin
        assertEquals("ce013625030ba8dba906f756967f9e9ca394464a", InboxPlaylist.gitSha("hello\n".toByteArray()))
    }

    @Test
    fun `what GitHub is asked`() {
        assertEquals(
            """{"message": "Playlist \"A\"", "content": "aGk=", "branch": "main"}""",
            String(InboxPlaylist.putBody("Playlist \"A\"", "hi".toByteArray(), "main", null)),
        )
        assertTrue(String(InboxPlaylist.putBody("m", "hi".toByteArray(), "main", "abc")).endsWith(""", "sha": "abc"}"""))
        assertEquals("""{"message": "m", "branch": "main", "sha": "abc"}""", String(InboxPlaylist.deleteBody("m", "main", "abc")))
    }

    @Test
    fun `the address carries spaces and the branch`() {
        val key = CompanionKey("owner/list", "main", "t")
        assertEquals("https://api.github.com/repos/owner/list/contents/inbox/Bar%20tablet%201/12-5.json", key.saveUrl("inbox/Bar tablet 1/12-5.json"))
        assertEquals("https://api.github.com/repos/owner/list/contents/song-list.json?ref=main", key.fileUrl("song-list.json"))
    }

    // ---------------------------------------------------------------- "30 of 40 songs now in it"

    @Test
    fun `counts the songs now in the song list, of those sent`() {
        val library = listOf(
            tablet("1", "a-ha", "Take on Me", "djV11Xbc914"),
            tablet("2", "Local Band", "Our Song"),
            tablet("3", UNKNOWN_ARTIST, "Track 1"),
        ).associateBy { it.id }
        val listed = youTubeTrack(YouTubeVideo("abcdefghijk"), "Believe", "Cher").copy(inSongList = true)
        val mix = youTubeTrack(YouTubeVideo("LONGMIX0001"), "80s megamix", "Someone")
        val playlist = Playlist(
            id = "5", name = "Friday night", trackIds = listOf("1", "2", "3", listed.id, mix.id),
            videos = mapOf(listed.id to listed, mix.id to mix), byHandOnly = setOf(mix.id),
        )
        assertEquals(2 to 3, InboxPlaylist.inSongList(playlist, library))
    }

    // ---------------------------------------------------------------- files added by hand

    @Test
    fun `a file added by hand goes as it says itself, even with no artist`() {
        val file = InboxPlaylist.HandAdded("aa", "07 - Sailor - Girls.mp3", folder = "Old tablet/70s", isrc = "GBBBN7500012", title = "track 07")
        // The tablet shows the companion's names by now.
        val shown = tablet("7", "Sailor", "Girls Girls Girls")
        val song = InboxPlaylist.songs(listOf(Entry("7")), mapOf("7" to shown), emptyMap(), mapOf("7" to file)).single()
        assertEquals(Song(null, "track 07", durationSec = 225, file = file), song)
        val json = playlist(songs = listOf(song)).toJson(Instant.EPOCH)
        assertTrue(json, "\"file\": {\"id\": \"aa\", \"name\": \"07 - Sailor - Girls.mp3\", \"folder\": \"Old tablet/70s\", \"isrc\": \"GBBBN7500012\"}" in json)
    }

    @Test
    fun `two files with the same names both go, and an id makes a playlist go again`() {
        val files = mapOf("7" to InboxPlaylist.HandAdded("aa", "1.mp3", title = "Track 1"), "8" to InboxPlaylist.HandAdded("bb", "1.mp3", title = "Track 1"))
        val tracks = listOf(tablet("7", UNKNOWN_ARTIST, "Track 1"), tablet("8", UNKNOWN_ARTIST, "Track 1")).associateBy { it.id }
        val sent = InboxPlaylist.songs(listOf(Entry("7"), Entry("8")), tracks, emptyMap(), files)
        assertEquals(listOf("aa", "bb"), sent.map { it.file?.id })
        assertNotEquals(playlist(songs = sent).signature, playlist(songs = sent.map { it.copy(file = null) }).signature)
    }

    @Test
    fun `a playlist with no such files is the same as before, so it isn't sent again`() {
        val names = listOf("Friday night", "file", null, false, null, null, "a-ha", "Take on Me", null, null, null)
        val before = java.security.MessageDigest.getInstance("SHA-256")
            .digest(names.joinToString("\u0001") { it?.toString().orEmpty() }.toByteArray()).joinToString("") { "%02x".format(it) }
        assertEquals(before, playlist().signature)
    }

    @Test
    fun `every song added by hand goes in one file of its own`() {
        val library = InboxPlaylist("Songs added by hand", Kind.LIBRARY, null, keptOut = false, joinFrom = null, joinTo = null, songs = emptyList())
        assertEquals("inbox/Bar tablet/library.json", InboxPlaylist.Saved(InboxPlaylist.LIBRARY_ID, 0, library).path("Bar tablet"))
        assertTrue("\"kind\": \"library\"" in library.toJson(Instant.EPOCH))
    }
}
