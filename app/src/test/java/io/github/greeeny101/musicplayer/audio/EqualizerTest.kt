package io.github.greeeny101.musicplayer.audio

import io.github.greeeny101.musicplayer.audio.Signals.rmsDb
import io.github.greeeny101.musicplayer.audio.Signals.sine
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class EqualizerTest {

    private val rate = 44_100

    private fun bands(vararg pairs: Pair<Int, Float>): List<Float> =
        SoundControl.FLAT.toMutableList().apply { pairs.forEach { (band, db) -> this[band] = db } }

    /** How much the EQ changes a sine at [frequency], measured on real samples. */
    private fun measuredDb(eq: Equalizer, frequency: Double): Double {
        val signal = sine(2.0, -20.0, rate, frequency = frequency)
        val before = rmsDb(signal, from = signal.size / 2)
        eq.process(signal, signal.size / 2)
        return rmsDb(signal, from = signal.size / 2) - before
    }

    @Test
    fun `flat changes nothing`() {
        val signal = sine(0.5, -6.0, rate)
        val copy = signal.copyOf()
        Equalizer(rate, 2).apply { setBands(SoundControl.FLAT, immediately = true) }.process(signal, signal.size / 2)
        assertArrayEquals(copy, signal, 0f)
    }

    @Test
    fun `a band turns up its own frequency and leaves far ones alone`() {
        val eq = Equalizer(rate, 2).apply { setBands(bands(5 to 6f), immediately = true) } // 1 kHz
        assertEquals(6.0, eq.responseDb(1000.0), 0.01)
        assertEquals(0.0, eq.responseDb(31.0), 0.1)
        assertEquals(0.0, eq.responseDb(16_000.0), 0.1)
        assertEquals(6.0, measuredDb(eq, 1000.0), 0.1)
    }

    @Test
    fun `cuts work in the bass too`() {
        val eq = Equalizer(rate, 2).apply { setBands(bands(2 to -12f), immediately = true) } // 125 Hz
        assertEquals(-12.0, eq.responseDb(125.0), 0.01)
        assertEquals(-12.0, measuredDb(eq, 125.0), 0.2)
        assertEquals(0.0, eq.responseDb(4000.0), 0.1)
    }

    @Test
    fun `moving a fader while playing glides instead of jumping`() {
        val eq = Equalizer(rate, 2)
        eq.setBands(bands(5 to 12f), immediately = false)
        eq.process(FloatArray(512 * 2), 512)
        assertEquals(Equalizer.STEP_DB.toDouble(), eq.responseDb(1000.0), 0.01)
    }

    @Test
    fun `settings are kept within 12 dB`() {
        val eq = Equalizer(rate, 2).apply { setBands(bands(5 to 30f), immediately = true) }
        assertEquals(12.0, eq.responseDb(1000.0), 0.01)
    }

    @Test
    fun `the All songs EQ and a song's own add up band by band`() {
        val global = bands(5 to 4f, 2 to -3f) // 1 kHz up, 125 Hz down
        val song = bands(5 to 2f, 2 to 3f)
        val eq = Equalizer(rate, 2).apply { setBands(global, song, immediately = true) }
        assertEquals(6.0, eq.responseDb(1000.0), 0.01)
        assertEquals(6.0, measuredDb(eq, 1000.0), 0.1)
        assertEquals(0.0, eq.responseDb(125.0), 0.1) // −3 and +3 cancel out
    }

    @Test
    fun `the two EQs together are held within 12 dB`() {
        assertEquals(12f, Equalizer.sum(bands(5 to 9f), bands(5 to 8f), 5))
        assertEquals(-12f, Equalizer.sum(bands(5 to -12f), bands(5 to -6f), 5))
        val eq = Equalizer(rate, 2).apply { setBands(bands(5 to 9f), bands(5 to 8f), immediately = true) }
        assertEquals(12.0, eq.responseDb(1000.0), 0.01)
    }

    @Test
    fun `a flat All songs EQ leaves a song's own as it was`() {
        val song = bands(5 to 6f)
        val alone = Equalizer(rate, 2).apply { setBands(song, immediately = true) }
        val withFlat = Equalizer(rate, 2).apply { setBands(SoundControl.FLAT, song, immediately = true) }
        assertEquals(alone.responseDb(1000.0), withFlat.responseDb(1000.0), 1e-9)
    }

    @Test
    fun `a band above what the file can hold is left alone`() {
        val eq = Equalizer(22_050, 2).apply { setBands(bands(9 to 12f), immediately = true) } // 16 kHz
        val signal = sine(0.5, -6.0, 22_050, frequency = 440.0)
        val copy = signal.copyOf()
        eq.process(signal, signal.size / 2)
        assertArrayEquals(copy, signal, 0f)
    }
}
