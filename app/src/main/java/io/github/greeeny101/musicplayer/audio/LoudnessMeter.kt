package io.github.greeeny101.musicplayer.audio

import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.tan

/**
 * Measures how loud a whole song sounds, the standard broadcast way (ITU-R BS.1770-4, "integrated
 * loudness" in LUFS), plus its highest sample peak. Feed it the decoded song with [add], then read
 * [integratedLufs] and [peakDb].
 *
 * The sound is first "K-weighted" (a filter that hears roughly like people do: less of the deep bass, a
 * little more of the treble), then averaged over 400 ms blocks. Silence and quiet passages are left out
 * (the two "gates"), so a long quiet intro doesn't make a song seem quieter than it sounds.
 */
class LoudnessMeter(sampleRate: Int, private val channels: Int) {

    private val weights = DoubleArray(channels) { channelWeight(it, channels) }
    private val filters = Array(channels) { KFilter(kWeightingShelf(sampleRate), kWeightingHighPass(sampleRate)) }

    /** 100 ms of sound: four of these make a 400 ms block, and blocks overlap by 75%. */
    private val stepFrames = sampleRate / 10
    private var stepEnergy = 0.0
    private var stepFilled = 0
    private var steps = DoubleArray(1024)
    private var stepCount = 0

    /** Interleaved samples between −1 and 1. */
    fun add(samples: FloatArray, frames: Int) {
        // Work through the sound one 100 ms step (or what's left of it) at a time, and within that one
        // channel at a time: the tight loop in [KFilter.run] is several times faster on the tablet's
        // processor than going frame by frame across the channels.
        var start = 0
        while (start < frames) {
            val end = minOf(frames, start + stepFrames - stepFilled)
            for (ch in 0 until channels) {
                stepEnergy += weights[ch] * filters[ch].run(samples, ch, channels, start, end)
            }
            stepFilled += end - start
            if (stepFilled == stepFrames) {
                if (stepCount == steps.size) steps = steps.copyOf(steps.size * 2)
                steps[stepCount++] = stepEnergy
                stepEnergy = 0.0
                stepFilled = 0
            }
            start = end
        }
    }

    /** The song's loudness in LUFS; null when it's silent (or shorter than 0.4 s). */
    val integratedLufs: Double?
        get() {
            val blocks = DoubleArray((stepCount - 3).coerceAtLeast(0)) { i ->
                (steps[i] + steps[i + 1] + steps[i + 2] + steps[i + 3]) / (4.0 * stepFrames)
            }
            val audible = blocks.filter { lufs(it) > ABSOLUTE_GATE_LUFS }
            if (audible.isEmpty()) return null
            val relativeGate = lufs(audible.average()) - RELATIVE_GATE_LU
            val counted = audible.filter { lufs(it) > relativeGate }
            return lufs(counted.average())
        }

    /** The highest sample, in dB below full scale; null when it's silent. */
    val peakDb: Double?
        get() {
            val peak = filters.maxOf { it.peak }
            return if (peak > 0) 20 * log10(peak) else null
        }

    /**
     * One channel's K-weighting: the shelf, then the high-pass, each a second-order filter (direct form II
     * transposed, in double precision). It also keeps the channel's highest sample.
     */
    private class KFilter(shelf: DoubleArray, highPass: DoubleArray) {
        private val sb0 = shelf[0]
        private val sb1 = shelf[1]
        private val sb2 = shelf[2]
        private val sa1 = shelf[3]
        private val sa2 = shelf[4]
        private val hb0 = highPass[0]
        private val hb1 = highPass[1]
        private val hb2 = highPass[2]
        private val ha1 = highPass[3]
        private val ha2 = highPass[4]
        private var s1 = 0.0
        private var s2 = 0.0
        private var h1 = 0.0
        private var h2 = 0.0
        var peak = 0.0
            private set

        /** Filters frames [start] until [end] of channel [ch]; returns the sum of the squared results. */
        fun run(samples: FloatArray, ch: Int, channels: Int, start: Int, end: Int): Double {
            // Everything in local variables, so the loop runs in the processor's registers.
            var s1 = s1
            var s2 = s2
            var h1 = h1
            var h2 = h2
            var peak = peak
            var sum = 0.0
            var i = start * channels + ch
            val stop = end * channels
            while (i < stop) {
                val x = samples[i].toDouble()
                val a = if (x < 0) -x else x
                if (a > peak) peak = a
                val y = sb0 * x + s1
                s1 = sb1 * x - sa1 * y + s2
                s2 = sb2 * x - sa2 * y
                val z = hb0 * y + h1
                h1 = hb1 * y - ha1 * z + h2
                h2 = hb2 * y - ha2 * z
                sum += z * z
                i += channels
            }
            this.s1 = s1
            this.s2 = s2
            this.h1 = h1
            this.h2 = h2
            this.peak = peak
            return sum
        }
    }

    companion object {
        const val ABSOLUTE_GATE_LUFS = -70.0
        const val RELATIVE_GATE_LU = 10.0

        private fun lufs(meanSquare: Double): Double = -0.691 + 10 * log10(meanSquare)

        /** Left, right and centre count fully; the surrounds a bit more; the subwoofer channel not at all. */
        private fun channelWeight(channel: Int, channels: Int): Double = when {
            channels < 6 -> 1.0
            channel == 3 -> 0.0
            channel >= 4 -> 1.41
            else -> 1.0
        }

        /**
         * The K-weighting filters for any sample rate, as `[b0, b1, b2, a1, a2]`. BS.1770 gives them for
         * 48 kHz only; these formulas (from libebur128) reproduce those values and work at other rates.
         */
        fun kWeightingShelf(sampleRate: Int): DoubleArray {
            val f0 = 1681.974450955533
            val gain = 3.999843853973347
            val q = 0.7071752369554196
            val k = tan(PI * f0 / sampleRate)
            val vh = 10.0.pow(gain / 20)
            val vb = vh.pow(0.4996667741545416)
            val a0 = 1 + k / q + k * k
            return doubleArrayOf(
                (vh + vb * k / q + k * k) / a0,
                2 * (k * k - vh) / a0,
                (vh - vb * k / q + k * k) / a0,
                2 * (k * k - 1) / a0,
                (1 - k / q + k * k) / a0,
            )
        }

        fun kWeightingHighPass(sampleRate: Int): DoubleArray {
            val f0 = 38.13547087602444
            val q = 0.5003270373238773
            val k = tan(PI * f0 / sampleRate)
            val a0 = 1 + k / q + k * k
            return doubleArrayOf(1.0, -2.0, 1.0, 2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0)
        }
    }
}
