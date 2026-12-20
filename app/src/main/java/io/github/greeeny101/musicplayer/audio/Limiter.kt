package io.github.greeeny101.musicplayer.audio

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * A look-ahead peak limiter: no sample ever leaves it louder than the ceiling. It sees each peak
 * [LOOKAHEAD_SECONDS] before playing it, so it can turn the sound down smoothly just in time instead of
 * clipping, then lets it back up over [RELEASE_SECONDS].
 *
 * How it guarantees the ceiling: for each sample it works out the gain that peak needs, takes the lowest
 * of those over the look-ahead window (so the turn-down starts early enough), slows the recovery, and
 * then averages over the same window (so the turn-down is a smooth ramp). Every value in that average
 * is at or below the gain the peak needs, so the average is too.
 *
 * The sound comes out [delayFrames] late. Call [drain] at the end of a song to get the last of it.
 */
class Limiter(sampleRate: Int, private val channels: Int) {

    private val window = (sampleRate * LOOKAHEAD_SECONDS).roundToInt().coerceAtLeast(2)
    private val release = 1 - exp(-1.0 / (RELEASE_SECONDS * sampleRate))

    /** How late the sound comes out, in frames. */
    val delayFrames: Int = window - 1

    private var ceiling = 10.0.pow(DEFAULT_CEILING_DB / 20.0).toFloat()

    // The delayed sound.
    private val delay = FloatArray(window * channels)

    // The lowest needed gain over the window, kept as a queue of candidates (a "sliding minimum").
    private val minValues = FloatArray(window)
    private val minFrames = LongArray(window)
    private var minHead = 0
    private var minSize = 0

    // The average over the window.
    private val smooth = DoubleArray(window)
    private var smoothSum = 0.0

    private var recovering = 1.0
    private var frame = 0L
    private var lowestGain = 1.0

    var ceilingDb: Float = DEFAULT_CEILING_DB
        set(value) {
            field = value
            ceiling = 10.0.pow(value / 20.0).toFloat()
        }

    fun reset() {
        delay.fill(0f)
        minHead = 0
        minSize = 0
        smooth.fill(1.0)
        smoothSum = window.toDouble()
        recovering = 1.0
        frame = 0
    }

    init {
        reset()
    }

    /**
     * Limits [frames] frames of [input] into [output] (which may be the same array) and returns how many
     * frames came out: fewer than went in only at the start of a song, while the look-ahead fills up.
     */
    fun process(input: FloatArray, frames: Int, output: FloatArray): Int {
        var written = 0
        for (f in 0 until frames) {
            if (step(input, f * channels, output, written * channels)) written++
        }
        return written
    }

    /** The end of a song: lets out the last [delayFrames] frames still held back. Returns how many. */
    fun drain(output: FloatArray): Int {
        val silence = FloatArray(channels)
        var written = 0
        repeat(delayFrames) {
            if (step(silence, 0, output, written * channels)) written++
        }
        reset()
        return written
    }

    /**
     * The most the limiter turned the sound down since the last call, in dB (0 when it didn't), for
     * the "Limiter on" light.
     */
    fun takeReductionDb(): Float {
        val lowest = lowestGain
        lowestGain = 1.0
        return if (lowest >= 1.0) 0f else (-20 * log10(lowest)).toFloat()
    }

    private fun step(input: FloatArray, offset: Int, output: FloatArray, outOffset: Int): Boolean {
        var peak = 0f
        for (ch in 0 until channels) peak = max(peak, abs(input[offset + ch]))
        val needed = if (peak > ceiling) ceiling / peak else 1f

        // Sliding minimum over the last [window] frames, this one included: drop the one that has left the
        // window first (so there's always room), then any that this frame makes irrelevant.
        if (minSize > 0 && minFrames[minHead] <= frame - window) {
            minHead = (minHead + 1) % window
            minSize--
        }
        while (minSize > 0 && minValues[(minHead + minSize - 1) % window] >= needed) minSize--
        val tail = (minHead + minSize) % window
        minValues[tail] = needed
        minFrames[tail] = frame
        minSize++
        val hold = minValues[minHead].toDouble()

        // Down at once, back up slowly; never above the held value.
        recovering = if (hold < recovering) hold else recovering + (hold - recovering) * release

        // Average over the window.
        val slot = (frame % window).toInt()
        smoothSum += recovering - smooth[slot]
        smooth[slot] = recovering
        val gain = (smoothSum / window).coerceAtMost(1.0)

        // Store this frame and play the one from [delayFrames] ago.
        val delaySlot = slot * channels
        for (ch in 0 until channels) delay[delaySlot + ch] = input[offset + ch]
        val ready = frame >= delayFrames
        if (ready) {
            val oldest = ((frame + 1) % window).toInt() * channels
            for (ch in 0 until channels) {
                // The clamp only catches rounding errors: the gain already keeps the peak under the ceiling.
                output[outOffset + ch] = (delay[oldest + ch] * gain).toFloat().coerceIn(-ceiling, ceiling)
            }
            if (gain < lowestGain) lowestGain = gain
        }
        frame++
        return ready
    }

    companion object {
        const val DEFAULT_CEILING_DB = -1f
        const val LOOKAHEAD_SECONDS = 0.005
        const val RELEASE_SECONDS = 0.15
    }
}
