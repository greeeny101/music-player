package io.github.greeeny101.musicplayer.audio

import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Made-up sounds for the audio tests. Samples are interleaved; levels are peak dB below full scale. */
object Signals {
    fun sine(seconds: Double, db: Double, sampleRate: Int, channels: Int = 2, frequency: Double = 1000.0): FloatArray {
        val frames = (seconds * sampleRate).toInt()
        val amplitude = 10.0.pow(db / 20)
        return FloatArray(frames * channels) { i ->
            val frame = i / channels
            (amplitude * sin(2 * PI * frequency * frame / sampleRate)).toFloat()
        }
    }

    fun concat(vararg parts: FloatArray): FloatArray {
        val out = FloatArray(parts.sumOf { it.size })
        var at = 0
        for (p in parts) {
            p.copyInto(out, at)
            at += p.size
        }
        return out
    }

    /** RMS level in dB of samples [from] to the end (skip the start, where filters settle). */
    fun rmsDb(samples: FloatArray, from: Int = 0, to: Int = samples.size): Double {
        var sum = 0.0
        for (i in from until to) sum += samples[i].toDouble() * samples[i]
        return 20 * log10(sqrt(sum / (to - from)))
    }
}
