package io.github.greeeny101.musicplayer.model

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatAndDecadeTest {

    @Test
    fun `years map to decade buckets, with pre-1960 counted as 50s`() {
        assertEquals(Decade.FIFTIES, Decade.of(1957))
        assertEquals(Decade.FIFTIES, Decade.of(1942))
        assertEquals(Decade.SIXTIES, Decade.of(1960))
        assertEquals(Decade.SIXTIES, Decade.of(1969))
        assertEquals(Decade.EIGHTIES, Decade.of(1989))
        assertEquals(Decade.TWO_THOUSANDS, Decade.of(2000))
        assertEquals(Decade.TWENTY_TWENTIES, Decade.of(2024))
        assertEquals(Decade.UNKNOWN, Decade.of(null))
    }

    @Test
    fun `an override wins over the tagged year`() {
        val track = Track(id = "1", title = "T", artist = "A", year = 1999, durationSec = 1, decadeOverride = Decade.EIGHTIES)
        assertEquals(Decade.EIGHTIES, track.decade)
    }

    @Test
    fun `songs missing a year or genre need info, YouTube songs never do`() {
        assertEquals(true, Track(id = "1", title = "T", artist = "A", genre = "Pop", durationSec = 1).needsInfo)
        assertEquals(true, Track(id = "2", title = "T", artist = "A", year = 1980, durationSec = 1).needsInfo)
        assertEquals(false, Track(id = "3", title = "T", artist = "A", year = 1980, genre = "Pop", durationSec = 1).needsInfo)
        assertEquals(false, Track(id = "4", title = "T", artist = "A", durationSec = 1, source = TrackSource.YOUTUBE).needsInfo)
    }

    @Test
    fun `durations and decibels format for display`() {
        assertEquals("3:35", formatDuration(215))
        assertEquals("0:05", formatDuration(5))
        assertEquals("+3", formatDb(3f))
        assertEquals("−1.5", formatDb(-1.5f))
        assertEquals("0", formatDb(0.1f))
        assertEquals("−6 dB", formatTrim(-6))
        assertEquals("'82", shortYear(Track(id = "1", title = "T", artist = "A", year = 1982, durationSec = 1)))
        assertEquals("??", shortYear(Track(id = "2", title = "T", artist = "A", durationSec = 1)))
    }
}
