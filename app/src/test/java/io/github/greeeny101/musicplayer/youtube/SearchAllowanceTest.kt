package io.github.greeeny101.musicplayer.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZonedDateTime

class SearchAllowanceTest {

    private fun utc(text: String) = ZonedDateTime.parse(text).toInstant().toEpochMilli()

    @Test
    fun `Google's day is Pacific time`() {
        // 07:59 UTC on the 21st is still the 20th in California (UTC−8 in December).
        assertEquals("2026-12-20", SearchAllowance.googleDay(utc("2026-12-21T07:59:00Z")))
        assertEquals("2026-12-21", SearchAllowance.googleDay(utc("2026-12-21T08:00:00Z")))
    }

    @Test
    fun `playlist songs get 20 searches a day, 60 for 3 days after an import, never more than are left`() {
        val now = utc("2026-12-20T20:00:00Z")
        assertEquals(20, SearchAllowance.findsLeft(null, null, 0, now))
        var finds: SearchAllowance.Used? = null
        repeat(5) { finds = SearchAllowance.found(finds, now) }
        assertEquals(15, SearchAllowance.findsLeft(finds, null, 0, now))
        assertEquals(55, SearchAllowance.findsLeft(finds, null, now + 1, now))
        assertEquals(20, SearchAllowance.findsLeft(finds, null, 0, utc("2026-12-21T09:00:00Z")))
        // Staff have used 90 of the 100: only 10 are left for anything.
        assertEquals(10, SearchAllowance.findsLeft(null, SearchAllowance.Used("2026-12-20", 90), now + 1, now))
        repeat(20) { finds = SearchAllowance.found(finds, now) }
        assertEquals(0, SearchAllowance.findsLeft(finds, null, 0, now))
    }

    @Test
    fun `counts searches and starts again each day`() {
        val now = utc("2026-12-20T20:00:00Z")
        assertEquals(100, SearchAllowance.searchesLeft(null, now))
        var used = SearchAllowance.searched(null, now)
        used = SearchAllowance.searched(used, now)
        assertEquals(98, SearchAllowance.searchesLeft(used, now))
        assertEquals(100, SearchAllowance.searchesLeft(used, utc("2026-12-21T09:00:00Z")))
        assertEquals(1, SearchAllowance.searched(used, utc("2026-12-21T09:00:00Z")).searches)
    }

    @Test
    fun `used up means none until Google's next day`() {
        val now = utc("2026-12-20T20:00:00Z")
        val used = SearchAllowance.usedUp(now)
        assertEquals(0, SearchAllowance.searchesLeft(used, now))
        assertEquals(utc("2026-12-21T08:00:00Z"), SearchAllowance.nextReset(now))
    }

    @Test
    fun `reads YouTube lengths`() {
        assertEquals(227, YouTubeText.isoSeconds("PT3M47S"))
        assertEquals(3720, YouTubeText.isoSeconds("PT1H2M"))
        assertEquals(45, YouTubeText.isoSeconds("PT45S"))
        assertEquals(0, YouTubeText.isoSeconds("P0D"))
        assertNull(YouTubeText.isoSeconds("3:47"))
        assertNull(YouTubeText.isoSeconds(null))
    }

    @Test
    fun `undoes HTML codes in titles`() {
        assertEquals("Guns N' Roses - Sweet Child O' Mine", YouTubeText.unescape("Guns N&#39; Roses - Sweet Child O&#39; Mine"))
        assertEquals("Simon & Garfunkel \"The Boxer\"", YouTubeText.unescape("Simon &amp; Garfunkel &quot;The Boxer&quot;"))
        assertEquals("Beyoncé", YouTubeText.unescape("Beyonc&#xe9;"))
        assertEquals("A &nbsp; B", YouTubeText.unescape("A &nbsp; B"))
    }

    @Test
    fun `explains Google's refusals`() {
        assertEquals(YouTubeText.KeyProblem.USED_UP, YouTubeText.keyProblem(403, """{"error":{"errors":[{"reason":"quotaExceeded"}]}}"""))
        assertEquals(YouTubeText.KeyProblem.BAD_KEY, YouTubeText.keyProblem(400, """{"error":{"message":"API key not valid. Please pass a valid API key.","status":"INVALID_ARGUMENT","details":[{"reason":"API_KEY_INVALID"}]}}"""))
        assertEquals(YouTubeText.KeyProblem.NOT_ENABLED, YouTubeText.keyProblem(403, """{"error":{"message":"YouTube Data API v3 has not been used in project 123 before or it is disabled.","details":[{"reason":"SERVICE_DISABLED"}]}}"""))
        assertEquals(YouTubeText.KeyProblem.RESTRICTED, YouTubeText.keyProblem(403, """{"error":{"details":[{"reason":"API_KEY_SERVICE_BLOCKED"}]}}"""))
        assertEquals(YouTubeText.KeyProblem.OTHER, YouTubeText.keyProblem(500, ""))
    }
}
