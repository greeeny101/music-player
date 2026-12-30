package io.github.greeeny101.musicplayer.downloads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class SongDownloadStatusTest {
    private val zone = ZoneOffset.UTC
    private val now = LocalDateTime.of(2027, 1, 10, 15, 0).toInstant(zone).toEpochMilli()
    private val hour = 60 * 60_000L

    private fun line(s: SongDownloadStatus) = s.line(now, zone)

    @Test
    fun `nothing without a key`() = assertNull(line(SongDownloadStatus(arrivedAt = now, arrivedThatDay = 3)))

    @Test
    fun `what arrived and what's still to come`() {
        val s = SongDownloadStatus(connected = true)
        assertEquals("Songs: none have come over the internet yet.", line(s))
        assertEquals("Songs: 12 arrived today.", line(s.copy(arrivedAt = now - hour, arrivedThatDay = 12)))
        assertEquals("Songs: 5 arrived today, 25 still to come.", line(s.copy(arrivedAt = now - hour, arrivedThatDay = 5, waiting = 25)))
        assertEquals("Songs: 5 arrived today, more on their way.", line(s.copy(arrivedAt = now, arrivedThatDay = 5, waiting = 25, working = true)))
        assertEquals("Songs: the last one arrived yesterday 14:00.", line(s.copy(arrivedAt = now - 25 * hour, arrivedThatDay = 1)))
    }

    @Test
    fun `old copies`() {
        assertNull(SongDownloadStatus().toDeleteLine())
        assertEquals("1 old copy (6 MB) is out of the way, to be deleted by cable.", SongDownloadStatus(toDelete = 1, toDeleteBytes = 6_400_000).toDeleteLine())
    }
}
