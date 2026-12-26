package io.github.greeeny101.musicplayer.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TabletStatusTest {

    @Test
    fun `the battery icon goes from empty to full`() {
        assertEquals(listOf(0, 0, 1, 4, 6, 7, 7), listOf(0, 7, 15, 50, 90, 95, 100).map { Battery(it, plugged = false).bars })
    }

    @Test
    fun `a low battery only matters off the charger`() {
        assertTrue(Battery(20, plugged = false).low)
        assertFalse(Battery(21, plugged = false).low)
        assertFalse(Battery(5, plugged = true).low)
        assertEquals("Battery 5%, plugged in", Battery(5, plugged = true).spoken)
        assertEquals("Battery 5%, low", Battery(5, plugged = false).spoken)
    }

    @Test
    fun `Wi-Fi bars follow the signal`() {
        assertEquals(listOf(0, 1, 2, 3, 4), listOf(-95, -80, -70, -60, -40).map { Wifi.of(it, internet = true).bars })
        assertEquals("a strength Android doesn't say", 4, Wifi.of(Int.MIN_VALUE, internet = true).bars)
    }

    @Test
    fun `no Wi-Fi and no internet both stand out`() {
        assertTrue(Wifi.OFF.problem)
        assertTrue(Wifi.of(-50, internet = false).problem)
        assertFalse(Wifi.of(-80, internet = true).problem)
        assertEquals("Not on Wi-Fi", Wifi.OFF.spoken)
        assertEquals("Wi-Fi, but no internet", Wifi.of(-50, internet = false).spoken)
    }
}
