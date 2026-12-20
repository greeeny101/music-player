package io.github.greeeny101.musicplayer.audio

import io.github.greeeny101.musicplayer.audio.Signals.concat
import io.github.greeeny101.musicplayer.audio.Signals.sine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.pow
import kotlin.random.Random

class LimiterTest {

    private val rate = 44_100

    /** Runs a whole song through, including the end, and returns what came out. */
    private fun run(limiter: Limiter, input: FloatArray, channels: Int = 2, piece: Int = 1_024): FloatArray {
        val out = FloatArray(input.size + limiter.delayFrames * channels)
        var written = 0
        var at = 0
        while (at < input.size) {
            val n = minOf(piece * channels, input.size - at)
            val chunk = input.copyOfRange(at, at + n)
            val frames = limiter.process(chunk, n / channels, chunk)
            chunk.copyInto(out, written, 0, frames * channels)
            written += frames * channels
            at += n
        }
        val tail = FloatArray(limiter.delayFrames * channels)
        val frames = limiter.drain(tail)
        tail.copyInto(out, written, 0, frames * channels)
        written += frames * channels
        return out.copyOf(written)
    }

    private fun assertUnder(ceilingDb: Float, samples: FloatArray) {
        val ceiling = 10.0.pow(ceilingDb / 20.0)
        val worst = samples.maxOf { abs(it) }
        assertTrue("peak $worst is over the ceiling $ceiling", worst <= ceiling + 1e-6)
    }

    @Test
    fun `loud noise never goes over the ceiling`() {
        val random = Random(1)
        val noise = FloatArray(rate * 2 * 10) { (random.nextFloat() * 2 - 1) * 8f }
        assertUnder(-1f, run(Limiter(rate, 2), noise))
    }

    @Test
    fun `sudden spikes and bursts never go over the ceiling`() {
        val random = Random(2)
        val signal = concat(sine(1.0, -20.0, rate), sine(0.5, 12.0, rate, frequency = 60.0), sine(1.0, -20.0, rate))
        repeat(200) { signal[random.nextInt(signal.size)] = if (random.nextBoolean()) 4f else -4f }
        listOf(-3f, -1f, 0f).forEach { ceiling ->
            val limiter = Limiter(rate, 2).apply { ceilingDb = ceiling }
            assertUnder(ceiling, run(limiter, signal.copyOf()))
        }
    }

    @Test
    fun `quiet sound passes through unchanged, just slightly late`() {
        val signal = sine(2.0, -12.0, rate)
        val limiter = Limiter(rate, 2)
        val out = run(limiter, signal)
        assertEquals(signal.size, out.size)
        for (i in signal.indices) assertEquals(signal[i], out[i], 1e-7f)
    }

    @Test
    fun `nothing is lost or added, whatever the piece size`() {
        val signal = sine(1.3, 6.0, rate)
        listOf(1, 64, 1_000, 10_000).forEach { piece ->
            assertEquals(signal.size, run(Limiter(rate, 2), signal, piece = piece).size)
        }
    }

    @Test
    fun `mono works too`() {
        val signal = sine(1.0, 9.0, rate, channels = 1)
        assertUnder(-1f, run(Limiter(rate, 1), signal, channels = 1))
    }

    @Test
    fun `reports how much it turned the sound down`() {
        val limiter = Limiter(rate, 2)
        run(limiter, sine(1.0, 5.0, rate))
        // +5 dB peaks into a −1 dB ceiling: about 6 dB of turning down.
        assertEquals(6f, limiter.takeReductionDb(), 0.3f)
        run(limiter, sine(1.0, -10.0, rate))
        assertEquals(0f, limiter.takeReductionDb(), 0f)
    }
}
