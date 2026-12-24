package io.github.greeeny101.musicplayer.audio

import io.github.greeeny101.musicplayer.audio.Signals.rmsDb
import io.github.greeeny101.musicplayer.audio.Signals.sine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.pow

class SoundChainTest {

    private val rate = 44_100
    private val target = -14f

    private fun song(lufs: Float?, trimDb: Float = 0f, eq: List<Float> = SoundControl.FLAT) =
        SoundControl.SongSound(lufs, trimDb, eq)

    /** How much louder (+) or quieter (−) the chain makes a quiet sine, once settled. */
    private fun changeDb(sound: SoundControl.SongSound?, seconds: Double = 1.0): Double {
        val chain = SoundChain(rate, 2).apply { start(sound, target, -1f) }
        val signal = sine(seconds, -30.0, rate)
        val before = rmsDb(signal, from = signal.size / 2)
        val frames = chain.process(signal, signal.size / 2, sound, target, -1f)
        return rmsDb(signal, from = signal.size / 2, to = frames * 2) - before
    }

    @Test
    fun `a loud song is turned down to the target`() {
        assertEquals(-6.0, changeDb(song(lufs = -8f)), 0.05)
    }

    @Test
    fun `a quiet song is turned up, but by no more than 6 dB`() {
        assertEquals(4.0, changeDb(song(lufs = -18f)), 0.05)
        assertEquals(6.0, changeDb(song(lufs = -30f)), 0.05)
    }

    @Test
    fun `a song not yet measured plays as it is`() {
        assertEquals(0.0, changeDb(song(lufs = null)), 0.01)
        assertEquals(0.0, changeDb(null), 0.01)
    }

    @Test
    fun `this-song volume adds to auto-level and can boost`() {
        assertEquals(-3.0, changeDb(song(lufs = -8f, trimDb = 3f)), 0.05)
        assertEquals(6.0, changeDb(song(lufs = null, trimDb = 6f)), 0.05)
    }

    @Test
    fun `the EQ is part of the chain`() {
        val cut = SoundControl.FLAT.toMutableList().apply { this[5] = -6f } // 1 kHz
        assertEquals(-6.0, changeDb(song(lufs = null, eq = cut)), 0.1)
    }

    @Test
    fun `the All songs EQ is part of the chain, under the song's own`() {
        val global = SoundControl.FLAT.toMutableList().apply { this[5] = -6f } // 1 kHz
        val own = SoundControl.FLAT.toMutableList().apply { this[5] = 2f }
        val sound = song(lufs = null, eq = own)
        val chain = SoundChain(rate, 2).apply { start(sound, target, -1f, global) }
        val signal = sine(1.0, -30.0, rate)
        val before = rmsDb(signal, from = signal.size / 2)
        val frames = chain.process(signal, signal.size / 2, sound, target, -1f, global)
        assertEquals(-4.0, rmsDb(signal, from = signal.size / 2, to = frames * 2) - before, 0.1)
    }

    @Test
    fun `boosting a loud song still stays under the ceiling`() {
        val sound = song(lufs = -30f, trimDb = 6f, eq = List(10) { 12f })
        val chain = SoundChain(rate, 2).apply { start(sound, target, -1f) }
        val signal = sine(2.0, -1.0, rate, frequency = 100.0)
        val frames = chain.process(signal, signal.size / 2, sound, target, -1f)
        val ceiling = 10.0.pow(-1 / 20.0)
        for (i in 0 until frames * 2) assertTrue(abs(signal[i]) <= ceiling + 1e-6)
    }

    @Test
    fun `this-song volume responds within a fraction of a second`() {
        val chain = SoundChain(rate, 2).apply { start(song(null), target, -1f) }
        val louder = song(null, trimDb = 6f)
        val signal = sine(0.3, -30.0, rate)
        val before = rmsDb(signal)
        val frames = chain.process(signal, signal.size / 2, louder, target, -1f)
        // The last 0.1 s is at the new volume.
        val last = frames * 2
        assertEquals(before + 6, rmsDb(signal, from = last - rate / 10 * 2, to = last), 0.1)
    }

    @Test
    fun `auto-level arriving mid-song glides over a few seconds`() {
        val chain = SoundChain(rate, 2).apply { start(song(null), target, -1f) }
        val measured = song(lufs = -8f)
        val signal = sine(0.1, -30.0, rate)
        val before = rmsDb(signal)
        val frames = chain.process(signal, signal.size / 2, measured, target, -1f)
        // After 0.1 s it has moved less than 1 dB of the 6.
        val change = rmsDb(signal, from = frames, to = frames * 2) - before
        assertTrue("moved $change dB", change < 0 && change > -1.0)
    }
}
