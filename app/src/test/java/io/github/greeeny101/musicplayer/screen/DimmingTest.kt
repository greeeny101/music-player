package io.github.greeeny101.musicplayer.screen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DimmingTest {
    private val minute = 60_000L

    private fun due(percent: Int = 30, video: Boolean = false, inFront: Boolean = true, untouchedMs: Long = 5 * minute) =
        Dimming.isDue(percent, video, inFront, untouchedMs)

    @Test
    fun `after 5 minutes without a touch`() {
        assertFalse(due(untouchedMs = 5 * minute - 1))
        assertTrue(due())
    }

    @Test
    fun `not during a video, behind a pop-up, or when it's turned off`() {
        assertFalse(due(video = true))
        assertFalse(due(inFront = false))
        assertFalse(due(percent = Dimming.OFF))
    }

    @Test
    fun `a share of the tablet's own brightness, never brighter and never black`() {
        assertEquals(0.3f, Dimming.brightness(1f, 30), 0.001f)
        assertEquals(0.15f, Dimming.brightness(0.5f, 30), 0.001f)
        assertEquals(0.02f, Dimming.brightness(0.1f, 10), 0.001f)
        assertEquals(0.01f, Dimming.brightness(0.01f, 10), 0.001f)
    }
}
