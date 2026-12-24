package io.github.greeeny101.musicplayer.audio

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow

/**
 * One song's trip through the sound chain, in order: auto-level and "this song" volume, then the EQ,
 * then the limiter. Plain Kotlin on float samples, so it can be tested without a player.
 *
 * Volume changes glide rather than jump: "this song" in [TRIM_SECONDS] (it should feel immediate), and
 * auto-level over a few seconds, which only matters when a song's measurement arrives while it's playing.
 */
class SoundChain(private val sampleRate: Int, private val channels: Int) {

    private val eq = Equalizer(sampleRate, channels)
    private val limiter = Limiter(sampleRate, channels)
    private val levelGlide = glide(LEVEL_SECONDS)
    private val trimGlide = glide(TRIM_SECONDS)
    private var levelGain = 1.0
    private var trimGain = 1.0

    /** How many frames the limiter holds back; [drain] lets them out. */
    val delayFrames: Int get() = limiter.delayFrames

    /**
     * A new song (or a jump within one): settings apply at once and the filters start afresh. [globalEq] is
     * the All-songs EQ; the song's own EQ adds to it.
     */
    fun start(sound: SoundControl.SongSound?, targetLufs: Float, ceilingDb: Float, globalEq: List<Float> = SoundControl.FLAT) {
        levelGain = dbToGain(SoundControl.levelDb(sound?.lufs, targetLufs))
        trimGain = dbToGain(sound?.trimDb ?: 0f)
        eq.setBands(globalEq, sound?.eq ?: SoundControl.FLAT, immediately = true)
        eq.reset()
        limiter.ceilingDb = ceilingDb
        limiter.reset()
    }

    /** Processes [frames] interleaved frames in place; returns how many frames are ready (see [Limiter.process]). */
    fun process(
        samples: FloatArray,
        frames: Int,
        sound: SoundControl.SongSound?,
        targetLufs: Float,
        ceilingDb: Float,
        globalEq: List<Float> = SoundControl.FLAT,
    ): Int {
        val levelTarget = dbToGain(SoundControl.levelDb(sound?.lufs, targetLufs))
        val trimTarget = dbToGain(sound?.trimDb ?: 0f)
        eq.setBands(globalEq, sound?.eq ?: SoundControl.FLAT, immediately = false)
        limiter.ceilingDb = ceilingDb

        var i = 0
        for (f in 0 until frames) {
            levelGain = approach(levelGain, levelTarget, levelGlide)
            trimGain = approach(trimGain, trimTarget, trimGlide)
            val gain = (levelGain * trimGain).toFloat()
            for (ch in 0 until channels) samples[i + ch] *= gain
            i += channels
        }
        eq.process(samples, frames)
        return limiter.process(samples, frames, samples)
    }

    /** The end of the song. [output] needs room for [delayFrames] frames. */
    fun drain(output: FloatArray): Int = limiter.drain(output)

    fun takeReductionDb(): Float = limiter.takeReductionDb()

    private fun glide(seconds: Double): Double = 1 - exp(-1.0 / (seconds * sampleRate))

    private fun approach(value: Double, target: Double, rate: Double): Double {
        val diff = target - value
        return if (abs(diff) < 1e-6) target else value + diff * rate
    }

    companion object {
        const val TRIM_SECONDS = 0.03
        const val LEVEL_SECONDS = 1.0

        fun dbToGain(db: Float): Double = 10.0.pow(db / 20.0)
    }
}
