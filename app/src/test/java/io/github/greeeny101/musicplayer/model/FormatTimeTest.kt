package io.github.greeeny101.musicplayer.model

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class FormatTimeTest {

    private fun at(text: String) = LocalDateTime.parse(text).toInstant(ZoneOffset.UTC).toEpochMilli()
    private val now = at("2026-12-25T14:30:00")

    private fun whenText(text: String) = formatWhen(at(text), now, ZoneOffset.UTC)
    private fun ago(text: String) = formatAgo(at(text), now, ZoneOffset.UTC)

    @Test
    fun `when something happened`() {
        assertEquals("today 14:02", whenText("2026-12-25T14:02:00"))
        assertEquals("yesterday 23:59", whenText("2026-12-24T23:59:00"))
        assertEquals("22 Dec", whenText("2026-12-22T09:00:00"))
        assertEquals("22 Dec 2025", whenText("2025-12-22T09:00:00"))
    }

    @Test
    fun `how long ago`() {
        assertEquals("just now", ago("2026-12-25T14:29:30"))
        assertEquals("10 min ago", ago("2026-12-25T14:20:00"))
        assertEquals("1 hour ago", ago("2026-12-25T13:00:00"))
        assertEquals("5 hours ago", ago("2026-12-25T09:30:00"))
        assertEquals("yesterday 18:00", ago("2026-12-24T18:00:00"))
        assertEquals("today 15:00", ago("2026-12-25T15:00:00")) // the clock was put back
    }
}
