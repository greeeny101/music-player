package io.github.greeeny101.musicplayer.audio

import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/**
 * Puts [SoundChain] into the player's audio path (ExoPlayer's audio sink), between decoding and the
 * speakers. Not used for YouTube, which plays in its own player.
 *
 * The player decodes a few seconds ahead, so audio for the next song passes through here while the
 * current one is still being heard. At each song boundary the player restarts ("flushes") its audio
 * processors and says which playlist item the audio that follows belongs to; the item's media id is its
 * Up Next key, which picks that song's settings from [SoundControl]. So a song's own volume and EQ start
 * exactly where its audio starts. The All-songs EQ applies to every song, under the song's own.
 */
@UnstableApi
class SoundProcessor(private val control: SoundControl) : BaseAudioProcessor() {

    private var chain: SoundChain? = null
    private var chainFormat: AudioFormat? = null
    private var key: String? = null
    private var floatInput = false
    private var samples = FloatArray(0)
    private var tailPending = false
    private val period = Timeline.Period()
    private val window = Timeline.Window()

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        val encoding = inputAudioFormat.encoding
        if (encoding != C.ENCODING_PCM_16BIT && encoding != C.ENCODING_PCM_FLOAT) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        floatInput = encoding == C.ENCODING_PCM_FLOAT
        return AudioFormat(inputAudioFormat.sampleRate, inputAudioFormat.channelCount, C.ENCODING_PCM_16BIT)
    }

    override fun onFlush(streamMetadata: StreamMetadata) {
        key = songKey(streamMetadata) ?: control.currentKey
        startChain()
        val sound = control.soundFor(key)
        Log.d(
            TAG,
            "Audio now belongs to song $key: auto-level ${SoundControl.levelDb(sound?.lufs, control.targetLufs)} dB, " +
                "this song ${sound?.trimDb ?: 0f} dB, EQ ${sound?.eq?.takeIf { it != SoundControl.FLAT } ?: "flat"}, " +
                "all songs EQ ${control.globalEq.takeIf { it != SoundControl.FLAT } ?: "flat"}",
        )
    }

    private fun startChain(): SoundChain {
        val format = inputAudioFormat
        val current = chain?.takeIf { chainFormat == format } ?: SoundChain(format.sampleRate, format.channelCount)
        chain = current
        chainFormat = format
        current.start(control.soundFor(key), control.targetLufs, control.ceilingDb, control.globalEq)
        tailPending = false
        return current
    }

    override fun onReset() {
        chain = null
        chainFormat = null
        key = null
        tailPending = false
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val chain = chain ?: startChain() // normally made by onFlush
        val channels = inputAudioFormat.channelCount
        val bytesPerSample = if (floatInput) 4 else 2
        val count = inputBuffer.remaining() / bytesPerSample / channels * channels
        if (count == 0) return
        if (samples.size < count) samples = FloatArray(count)
        if (floatInput) {
            inputBuffer.asFloatBuffer().get(samples, 0, count)
        } else {
            val shorts = inputBuffer.asShortBuffer()
            for (i in 0 until count) samples[i] = shorts.get(i) / 32768f
        }
        inputBuffer.position(inputBuffer.position() + count * bytesPerSample)
        val frames = chain.process(samples, count / channels, control.soundFor(key), control.targetLufs, control.ceilingDb, control.globalEq)
        write(frames * channels)
        reportLimiter(chain)
    }

    override fun onQueueEndOfStream() {
        // The limiter still holds the song's last few milliseconds; they go out in getOutput.
        tailPending = true
    }

    override fun getOutput(): ByteBuffer {
        if (tailPending && !hasPendingOutput()) {
            tailPending = false
            chain?.let { chain ->
                val channels = inputAudioFormat.channelCount
                val needed = chain.delayFrames * channels
                if (samples.size < needed) samples = FloatArray(needed)
                write(chain.drain(samples) * channels)
            }
        }
        return super.getOutput()
    }

    override fun isEnded(): Boolean = super.isEnded() && !tailPending

    private fun write(count: Int) {
        if (count == 0) return
        val out = replaceOutputBuffer(count * 2)
        for (i in 0 until count) {
            out.putShort((samples[i] * 32767f).roundToInt().coerceIn(-32768, 32767).toShort())
        }
        out.flip()
    }

    private fun reportLimiter(chain: SoundChain) {
        val reduction = chain.takeReductionDb()
        if (reduction > control.reductionDb) control.reductionDb = reduction
    }

    /** The Up Next key of the song the coming audio belongs to: the player item's media id. */
    private fun songKey(metadata: StreamMetadata): String? {
        val uid = metadata.periodUid ?: return null
        val timeline = metadata.timeline
        val index = timeline.getIndexOfPeriod(uid)
        if (index == C.INDEX_UNSET) return null
        val windowIndex = timeline.getPeriod(index, period).windowIndex
        return timeline.getWindow(windowIndex, window).mediaItem.mediaId.ifEmpty { null }
    }

    private companion object {
        const val TAG = "SoundProcessor"
    }
}
