package io.github.greeeny101.musicplayer.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The 10-band graphic EQ: one "peaking" filter per band (31 Hz to 16 kHz, an octave apart), each
 * turning its band up or down by up to 12 dB. Bands at 0 dB are skipped, so a flat EQ changes nothing.
 * Works on interleaved float samples, in place.
 */
class Equalizer(private val sampleRate: Int, private val channels: Int) {

    private val target = FloatArray(BANDS)
    private val applied = FloatArray(BANDS)
    private val coefficients = Array(BANDS) { DoubleArray(5) }
    /** Filter memory: two values per band per channel. */
    private val state = Array(BANDS) { DoubleArray(channels * 2) }
    private val active = BooleanArray(BANDS)

    /**
     * The bands' new settings in dB. With [immediately] false (while music plays), each band moves at
     * most [STEP_DB] per call to [process], so dragging a fader doesn't click.
     */
    fun setBands(db: List<Float>, immediately: Boolean) = setBands(db, NONE, immediately)

    /**
     * The All-songs EQ ([global]) with a song's own EQ ([song]) on top: they add up band by band, and the
     * sum is held within ±[MAX_DB] (decided 2026-12-23).
     */
    fun setBands(global: List<Float>, song: List<Float>, immediately: Boolean) {
        for (b in 0 until BANDS) target[b] = sum(global, song, b)
        if (immediately) {
            for (b in 0 until BANDS) apply(b, target[b])
        }
    }

    fun reset() {
        state.forEach { it.fill(0.0) }
    }

    fun process(samples: FloatArray, frames: Int) {
        for (b in 0 until BANDS) {
            val diff = target[b] - applied[b]
            if (diff != 0f) apply(b, applied[b] + diff.coerceIn(-STEP_DB, STEP_DB))
        }
        for (b in 0 until BANDS) {
            if (!active[b]) continue
            val c = coefficients[b]
            val s = state[b]
            for (ch in 0 until channels) {
                var z1 = s[ch * 2]
                var z2 = s[ch * 2 + 1]
                var i = ch
                for (frame in 0 until frames) {
                    val x = samples[i].toDouble()
                    val y = c[0] * x + z1
                    z1 = c[1] * x - c[3] * y + z2
                    z2 = c[2] * x - c[4] * y
                    samples[i] = y.toFloat()
                    i += channels
                }
                // Very small leftovers would slow the maths down; they're inaudible, so clear them.
                s[ch * 2] = if (abs(z1) < 1e-15) 0.0 else z1
                s[ch * 2 + 1] = if (abs(z2) < 1e-15) 0.0 else z2
            }
        }
    }

    /** How much the EQ as set turns up or down a sound at [frequency] Hz, in dB (for tests). */
    fun responseDb(frequency: Double): Double {
        val w = 2 * PI * frequency / sampleRate
        var total = 0.0
        for (b in 0 until BANDS) {
            if (!active[b]) continue
            val c = coefficients[b]
            // |H(e^jw)| for b0 + b1 z^-1 + b2 z^-2 over 1 + a1 z^-1 + a2 z^-2
            val numRe = c[0] + c[1] * cos(w) + c[2] * cos(2 * w)
            val numIm = -c[1] * sin(w) - c[2] * sin(2 * w)
            val denRe = 1 + c[3] * cos(w) + c[4] * cos(2 * w)
            val denIm = -c[3] * sin(w) - c[4] * sin(2 * w)
            total += 20 * log10(sqrt(numRe * numRe + numIm * numIm) / sqrt(denRe * denRe + denIm * denIm))
        }
        return total
    }

    /** Robert Bristow-Johnson's peaking EQ ("Audio EQ Cookbook"). */
    private fun apply(band: Int, db: Float) {
        applied[band] = db
        val frequency = FREQUENCIES[band]
        // A band at or above the top of what the file can hold (e.g. 16 kHz in a 22 kHz file) is left alone.
        active[band] = db != 0f && frequency < sampleRate * 0.45
        if (!active[band]) {
            state[band].fill(0.0)
            return
        }
        val a = 10.0.pow(db / 40.0)
        val w0 = 2 * PI * frequency / sampleRate
        val alpha = sin(w0) / (2 * Q)
        val a0 = 1 + alpha / a
        coefficients[band].apply {
            this[0] = (1 + alpha * a) / a0
            this[1] = -2 * cos(w0) / a0
            this[2] = (1 - alpha * a) / a0
            this[3] = -2 * cos(w0) / a0
            this[4] = (1 - alpha / a) / a0
        }
    }

    companion object {
        val FREQUENCIES = doubleArrayOf(31.0, 62.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0)
        val BANDS = FREQUENCIES.size
        const val MAX_DB = 12f
        /** About one octave wide, like a hardware graphic EQ. */
        const val Q = 1.41
        const val STEP_DB = 0.5f
        private val NONE: List<Float> = List(BANDS) { 0f }

        /** One band of the All-songs EQ plus a song's own, held within ±[MAX_DB]. */
        fun sum(global: List<Float>, song: List<Float>, band: Int): Float =
            (global.getOrElse(band) { 0f } + song.getOrElse(band) { 0f }).coerceIn(-MAX_DB, MAX_DB)
    }
}
