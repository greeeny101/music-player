package io.github.greeeny101.musicplayer.library

import io.github.greeeny101.musicplayer.data.TabletSongEntity
import io.github.greeeny101.musicplayer.data.SongEntity
import io.github.greeeny101.musicplayer.data.SongListEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanPlanTest {

    private val day = 24L * 60 * 60 * 1000
    private val now = 1_000 * day

    /** A song as Android lists it (nothing set in the app). */
    private fun listed(id: Long, file: String = "song$id.mp3", folder: String = "Music/Card/", size: Long = 5_000_000) =
        SongEntity(
            id = id, title = "Song $id", artist = "Artist", album = null, albumArtist = null,
            folder = folder, fileName = file, durationMs = 200_000, sizeBytes = size, dateModified = 100,
            yearTag = null, genreTag = null, decade = null, decadeSource = DecadeSource.NONE.name, year = null, genre = null,
        )

    /** The same song with things set in the app and measured. */
    private fun withEverything(song: SongEntity) = song.copy(
        decadeOverride = "SEVENTIES", genreOverride = "Disco", hidden = true, playCount = 7, lastPlayedAt = 42,
        savedTrimDb = 3, savedEq = "6,5,4,2,0,0,0,0,0,0", loudnessLufs = -9.5f, peakDb = 0f, loudnessCheckedAt = 99,
    )

    private fun plan(found: List<SongEntity>, saved: List<SongEntity>, at: Long = now) =
        ScanPlan.plan(found, saved.associateBy { it.id }, { null }, at)

    @Test
    fun `a song in the song list gets the list's genre, which the track uses over the file's`() {
        val song = listed(1).copy(genre = "Pop")
        val list = SongListEntry("key", 1986, null, genre = "New Wave & Synth-pop")
        val result = ScanPlan.plan(listOf(song), emptyMap(), { list }, now)
        assertEquals("New Wave & Synth-pop", result.changed.single().listGenre)
        assertEquals("Pop", result.changed.single().genre)
    }

    @Test
    fun `an old copy stays on the To delete list, also under a new id`() {
        val old = listed(1).copy(replacedAt = 42)
        assertTrue(plan(found = listOf(listed(1)), saved = listOf(old)).changed.isEmpty())
        assertEquals(42L, plan(found = listOf(listed(2, file = "song1.mp3")), saved = listOf(old)).changed.single().replacedAt)
    }

    @Test
    fun `a song that's still there and unchanged isn't rewritten`() {
        val song = withEverything(listed(1))
        val result = plan(found = listOf(listed(1)), saved = listOf(song))
        assertTrue(result.changed.isEmpty())
        assertTrue(result.gone.isEmpty())
    }

    @Test
    fun `card out - its songs are kept and marked missing, not deleted`() {
        val onCard = withEverything(listed(1))
        val result = plan(found = emptyList(), saved = listOf(onCard))
        assertTrue(result.gone.isEmpty())
        assertEquals(listOf(onCard.copy(missingSince = now)), result.changed)
    }

    @Test
    fun `still missing at the next scan - nothing to write`() {
        val missing = withEverything(listed(1)).copy(missingSince = now - day)
        val result = plan(found = emptyList(), saved = listOf(missing))
        assertTrue(result.changed.isEmpty())
        assertTrue(result.gone.isEmpty())
    }

    @Test
    fun `card back - the song returns with everything set for it`() {
        val missing = withEverything(listed(1)).copy(missingSince = now - 10 * day)
        val result = plan(found = listOf(listed(1)), saved = listOf(missing))
        assertEquals(listOf(withEverything(listed(1))), result.changed)
        assertTrue(result.gone.isEmpty())
    }

    @Test
    fun `card listed again under new ids - each song takes over its old row`() {
        val missing = withEverything(listed(1)).copy(missingSince = now - day)
        val sameFile = listed(50, file = "song1.mp3")
        val result = plan(found = listOf(sameFile), saved = listOf(missing))
        assertEquals(listOf(withEverything(sameFile)), result.changed)
        assertEquals(listOf(1L), result.gone)
        assertEquals(mapOf(1L to 50L), result.moved)
    }

    @Test
    fun `a song listed again keeps the date it first came onto the tablet`() {
        val missing = listed(1).copy(dateAdded = 500, missingSince = now - day)
        val again = listed(50, file = "song1.mp3").copy(dateAdded = 900)
        assertEquals(500L, plan(found = listOf(again), saved = listOf(missing)).changed.single().dateAdded)
    }

    @Test
    fun `after the upgrade the scan fills in the date added`() {
        val upgraded = listed(1)   // dateAdded 0: saved before version 6
        val result = plan(found = listOf(listed(1).copy(dateAdded = 700)), saved = listOf(upgraded))
        assertEquals(700L, result.changed.single().dateAdded)
    }

    @Test
    fun `missing for more than 90 days - removed`() {
        val longGone = listed(1).copy(missingSince = now - 91 * day)
        val recentlyGone = listed(2).copy(missingSince = now - 89 * day)
        val result = plan(found = emptyList(), saved = listOf(longGone, recentlyGone))
        assertEquals(listOf(1L), result.gone)
        assertTrue(result.changed.isEmpty())
    }

    @Test
    fun `a changed file is measured again but keeps its settings`() {
        val song = withEverything(listed(1))
        val result = plan(found = listOf(listed(1, size = 9_000_000)), saved = listOf(song))
        val updated = result.changed.single()
        assertNull(updated.loudnessLufs)
        assertNull(updated.loudnessCheckedAt)
        assertEquals(3, updated.savedTrimDb)
        assertEquals("SEVENTIES", updated.decadeOverride)
    }

    @Test
    fun `a new song is added as it is`() {
        val result = plan(found = listOf(listed(1)), saved = emptyList())
        assertEquals(listOf(listed(1)), result.changed)
    }

    @Test
    fun `the id in the file and the song list's id are kept with the song`() {
        val song = listed(1).copy(fileListId = "djV11Xbc914")
        val list = SongListEntry("key", 1984, null, listIds = "first djV11Xbc914")
        val saved = ScanPlan.plan(listOf(song), emptyMap(), { list }, now).changed.single()
        assertEquals("djV11Xbc914", saved.fileListId)
        assertEquals("first", saved.listId)
        // Nothing changed: nothing written.
        assertTrue(ScanPlan.plan(listOf(song), mapOf(1L to saved), { list }, now).changed.isEmpty())
        // The file was copied over again and carries another id now.
        val again = ScanPlan.plan(listOf(song.copy(fileListId = "", sizeBytes = 1)), mapOf(1L to saved), { null }, now).changed.single()
        assertEquals("", again.fileListId)
        assertNull(again.listId)
    }

    // ---------------------------------------------------------------- files added by hand

    private val sailor = TabletSongEntity("aa", null, "Sailor", "Girls Girls Girls", 1976, "Pop", null)

    @Test
    fun `a file added by hand gets the companion's details, and keeps its own names underneath`() {
        val saved = listed(1).copy(fileListId = "", fileId = "aa", isrc = "X")
        val result = ScanPlan.plan(listOf(listed(1).copy(fileListId = "")), mapOf(1L to saved), { null }, now, mapOf("aa" to sailor)::get)
        val song = result.changed.single()
        assertEquals(listOf("aa", "X", "Song 1", "Girls Girls Girls", 1976), listOf(song.fileId, song.isrc, song.title, song.listTitle, song.listYear))
        // And nothing to write the next time.
        assertTrue(ScanPlan.plan(listOf(listed(1).copy(fileListId = "")), mapOf(1L to song), { null }, now, mapOf("aa" to sailor)::get).changed.isEmpty())
    }

    @Test
    fun `a file that changed has its id worked out again`() {
        val saved = listed(1).copy(fileListId = "", fileId = "aa").withListInfo(sailor, null)
        val song = ScanPlan.plan(listOf(listed(1, size = 6_000_000).copy(fileListId = "")), mapOf(1L to saved), { null }, now, mapOf("aa" to sailor)::get).changed.single()
        assertNull(song.fileId)
        assertNull(song.listTitle)
    }

    @Test
    fun `the companion's own copies aren't files added by hand`() {
        assertEquals(false, listed(1).copy(fileListId = "djV11Xbc914").isHandAdded)
        assertEquals(false, listed(1).isHandAdded) // an MP3 not looked at yet
        assertEquals(true, listed(1).copy(fileListId = "").isHandAdded)
        assertEquals(true, listed(1, file = "a.flac").isHandAdded)
        assertNull(listed(1).copy(fileListId = "djV11Xbc914").withListInfo(sailor, null).listTitle)
    }

    @Test
    fun `songs missing too long are forgotten, not those listed under a new id`() {
        val old = listed(1).copy(missingSince = now - 91 * day)
        val recent = listed(2).copy(missingSince = now - 5 * day)
        val moved = listed(3)
        val saved = listOf(old, recent, moved)
        val result = plan(listOf(listed(30, file = "song3.mp3")), saved)
        assertEquals(listOf(1L), ScanPlan.forgotten(result, saved.associateBy { it.id }).map { it.id })
    }

    @Test
    fun `a file gone from the tablet keeps its song when a new list no longer mentions the file`() {
        val gone = listed(1).copy(fileListId = "", fileId = "aa", listId = "fresh-id", listTitle = "Fresh", missingSince = now)
        assertEquals(gone, gone.withNewListInfo(null, null) { it == "fresh-id" })
        // Not when the song has left the list, nor for a file that's here.
        assertNull(gone.withNewListInfo(null, null) { false }.listId)
        assertNull(gone.copy(missingSince = null).withNewListInfo(null, null) { true }.listId)
        // The list still says what the file is: that counts.
        val own = TabletSongEntity("aa", "other-id", "Artist", "Other", 1984, null, null)
        assertEquals("other-id", gone.withNewListInfo(own, null) { true }.listId)
    }
}
