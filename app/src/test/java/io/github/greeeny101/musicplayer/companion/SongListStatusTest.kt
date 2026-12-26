package io.github.greeeny101.musicplayer.companion

import io.github.greeeny101.musicplayer.companion.SongListStatus.Problem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class SongListStatusTest {

    private val now = Instant.parse("2027-11-10T12:00:00Z").toEpochMilli()

    private fun warning(expires: String, problem: Problem? = null) =
        SongListStatus(connected = true, expiresAt = Instant.parse(expires).toEpochMilli(), problem = problem).expiryWarning(now, ZoneOffset.UTC)

    @Test
    fun `warns from 30 days before the key stops working`() {
        assertNull(warning("2027-12-11T09:00:00Z")) // 31 days
        assertEquals("The GitHub key stops working in 30 days (10 Dec). Put a new key on with the Mac before then", warning("2027-12-10T09:00:00Z"))
        assertEquals("The GitHub key stops working tomorrow. Put a new key on with the Mac before then", warning("2027-11-11T09:00:00Z"))
        assertEquals("The GitHub key stops working today. Put a new key on with the Mac before then", warning("2027-11-10T18:00:00Z"))
    }

    @Test
    fun `no warning once it has stopped, or with no key or no date`() {
        assertNull(warning("2027-11-10T09:00:00Z"))
        assertNull(warning("2027-11-20T09:00:00Z", Problem.KEY_REFUSED)) // it says more than the warning
        assertNull(SongListStatus(connected = true).expiryWarning(now, ZoneOffset.UTC))
        assertNull(SongListStatus(connected = false, expiresAt = now + 1).expiryWarning(now, ZoneOffset.UTC))
    }

    @Test
    fun `a refused key says whether it has expired`() {
        val expired = SongListStatus(connected = true, expiresAt = now - 1)
        assertTrue(expired.problemText(Problem.KEY_REFUSED, now).startsWith("The GitHub key has expired"))
        assertTrue(SongListStatus(connected = true).problemText(Problem.KEY_REFUSED, now).startsWith("GitHub doesn't accept the key"))
    }

    @Test
    fun `what GitHub's refusals mean`() {
        assertEquals(Problem.KEY_REFUSED, SongListStatus.problemFor(401, tooMany = false))
        assertEquals(Problem.NOT_FOUND, SongListStatus.problemFor(404, tooMany = false))
        assertEquals(Problem.NOT_FOUND, SongListStatus.problemFor(403, tooMany = false))
        assertEquals(Problem.LATER, SongListStatus.problemFor(403, tooMany = true))
        assertEquals(Problem.LATER, SongListStatus.problemFor(429, tooMany = false))
        assertEquals(Problem.LATER, SongListStatus.problemFor(502, tooMany = false))
    }

    @Test
    fun `the key's date, as GitHub writes it`() {
        assertEquals(Instant.parse("2027-12-03T09:00:00Z"), CompanionKey.expiry("2027-12-03 09:00:00 UTC"))
        assertEquals(Instant.parse("2027-12-03T08:00:00Z"), CompanionKey.expiry("2027-12-03 09:00:00 +0100"))
        assertNull(CompanionKey.expiry(null))
        assertNull(CompanionKey.expiry("never"))
    }

    @Test
    fun `the key's address, and keys that can't be right`() {
        val key = CompanionKey("owner/songs", "main", "github_pat_ABC123")
        assertTrue(key.isUsable)
        assertEquals("https://api.github.com/repos/owner/songs/contents/song-list.json?ref=main", key.fileUrl("song-list.json"))
        assertEquals("https://api.github.com/repos/owner/songs/contents/inbox/Bar%20tablet%201/12.json?ref=main", key.fileUrl("inbox/Bar tablet 1/12.json"))
        assertFalse(CompanionKey("songs", "main", "abc").isUsable)
        assertFalse(CompanionKey("owner/songs", "main", "").isUsable)
        assertFalse(CompanionKey("owner/songs", "main", "two words").isUsable)
        assertFalse("ABC123" in key.toString())
    }

    @Test
    fun `what a refusal means for the tablet's playlists`() {
        assertEquals(Problem.KEY_REFUSED, SongListStatus.sendProblemFor(401, tooMany = false))
        assertEquals(Problem.MAY_NOT_SAVE, SongListStatus.sendProblemFor(403, tooMany = false))
        assertEquals(Problem.MAY_NOT_SAVE, SongListStatus.sendProblemFor(404, tooMany = false))
        assertEquals(Problem.LATER, SongListStatus.sendProblemFor(403, tooMany = true))
        assertEquals(Problem.LATER, SongListStatus.sendProblemFor(409, tooMany = false))
        assertEquals(Problem.LATER, SongListStatus.sendProblemFor(502, tooMany = false))
        assertEquals(Problem.PLAYLIST_REFUSED, SongListStatus.sendProblemFor(422, tooMany = false))
    }
}
