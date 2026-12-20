package io.github.greeeny101.musicplayer.audio

import io.github.greeeny101.musicplayer.audio.Signals.concat
import io.github.greeeny101.musicplayer.audio.Signals.sine
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Reference signals and expected results from EBU Tech 3341 ("Loudness metering: EBU mode"). */
class LoudnessMeterTest {

    private fun measure(samples: FloatArray, sampleRate: Int = 48_000, channels: Int = 2): LoudnessMeter =
        LoudnessMeter(sampleRate, channels).apply { add(samples, samples.size / channels) }

    @Test
    fun `K-weighting matches the BS 1770 values at 48 kHz`() {
        assertArrayEquals(
            doubleArrayOf(1.53512485958697, -2.69169618940638, 1.19839281085285, -1.69065929318241, 0.73248077421585),
            LoudnessMeter.kWeightingShelf(48_000),
            1e-6,
        )
        assertArrayEquals(
            doubleArrayOf(1.0, -2.0, 1.0, -1.99004745483398, 0.99007225036621),
            LoudnessMeter.kWeightingHighPass(48_000),
            1e-6,
        )
    }

    @Test
    fun `EBU case 1 - stereo 1 kHz at -23 dBFS reads -23 LUFS`() {
        assertEquals(-23.0, measure(sine(20.0, -23.0, 48_000)).integratedLufs!!, 0.1)
    }

    @Test
    fun `EBU case 2 - stereo 1 kHz at -33 dBFS reads -33 LUFS`() {
        assertEquals(-33.0, measure(sine(20.0, -33.0, 48_000)).integratedLufs!!, 0.1)
    }

    @Test
    fun `EBU case 3 - quiet parts are left out by the relative gate`() {
        val signal = concat(sine(10.0, -36.0, 48_000), sine(60.0, -23.0, 48_000), sine(10.0, -36.0, 48_000))
        assertEquals(-23.0, measure(signal).integratedLufs!!, 0.1)
    }

    @Test
    fun `EBU case 4 - near silence is left out by the absolute gate`() {
        val signal = concat(
            sine(10.0, -72.0, 48_000),
            sine(10.0, -36.0, 48_000),
            sine(60.0, -23.0, 48_000),
            sine(10.0, -36.0, 48_000),
            sine(10.0, -72.0, 48_000),
        )
        assertEquals(-23.0, measure(signal).integratedLufs!!, 0.1)
    }

    @Test
    fun `EBU case 5 - louder and quieter parts average out`() {
        val signal = concat(sine(20.0, -26.0, 48_000), sine(20.1, -20.0, 48_000), sine(20.0, -26.0, 48_000))
        assertEquals(-23.0, measure(signal).integratedLufs!!, 0.1)
    }

    @Test
    fun `works at 44_1 kHz, the usual rate for music files`() {
        assertEquals(-23.0, measure(sine(20.0, -23.0, 44_100), sampleRate = 44_100).integratedLufs!!, 0.1)
    }

    @Test
    fun `mono counts as one channel`() {
        // Half the energy of the same sine in stereo: 3 dB quieter.
        val m = measure(sine(20.0, -23.0, 48_000, channels = 1), channels = 1)
        assertEquals(-26.0, m.integratedLufs!!, 0.1)
    }

    @Test
    fun `peak is the highest sample`() {
        assertEquals(-6.0, measure(sine(5.0, -6.0, 48_000)).peakDb!!, 0.01)
    }

    @Test
    fun `silence has no loudness`() {
        val m = measure(FloatArray(48_000 * 2 * 5))
        assertNull(m.integratedLufs)
        assertNull(m.peakDb)
    }

    @Test
    fun `fed in small pieces gives the same answer`() {
        val signal = sine(20.0, -23.0, 44_100)
        val meter = LoudnessMeter(44_100, 2)
        val piece = 1_000 * 2
        var at = 0
        while (at < signal.size) {
            val n = minOf(piece, signal.size - at)
            meter.add(signal.copyOfRange(at, at + n), n / 2)
            at += n
        }
        assertEquals(measure(signal, 44_100).integratedLufs!!, meter.integratedLufs!!, 1e-9)
    }
}
