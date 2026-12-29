package io.github.greeeny101.musicplayer.screen

import io.github.greeeny101.musicplayer.ui.components.Battery
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeTrendTest {
    private fun after(vararg percents: Int, start: ChargeTrend = ChargeTrend(), plugged: Boolean = true) =
        percents.fold(start) { trend, p -> trend.next(Battery(p, plugged)) }

    @Test
    fun `plugged in and going down 5 percent`() {
        assertFalse(after(52, 51, 50, 49, 48).losing)
        assertTrue(after(52, 51, 50, 49, 48, 47).losing)
    }

    @Test
    fun `counted from the highest since it was plugged in`() {
        assertTrue(after(40, 44, 42, 39).losing)
    }

    @Test
    fun `on the battery it's meant to go down`() {
        assertFalse(after(52, 40, 30, plugged = false).losing)
        val unplugged = after(60, 50, plugged = false)
        assertFalse(after(48, 47, start = unplugged).losing)
    }

    @Test
    fun `a full battery may drop a little`() {
        assertFalse(after(100, 95, 92).losing)
        assertTrue(after(100, 95, 89).losing)
    }

    @Test
    fun `it stops once it goes up again, or is unplugged`() {
        val losing = after(52, 47)
        assertTrue(after(46, 47, start = losing).losing)
        assertFalse(after(46, 48, start = losing).losing)
        assertFalse(after(46, start = losing, plugged = false).losing)
        assertTrue(after(46, 48, 43, start = losing).losing)
    }
}
