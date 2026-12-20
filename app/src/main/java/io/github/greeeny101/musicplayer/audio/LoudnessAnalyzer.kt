package io.github.greeeny101.musicplayer.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import java.io.IOException
import java.nio.ByteOrder

/**
 * Decodes a song file with Android's own decoders (no sound comes out) and measures it with
 * [LoudnessMeter]. Slow work: run it off the main thread.
 */
class LoudnessAnalyzer(private val context: Context) {

    data class Result(val lufs: Float?, val peakDb: Float?)

    /**
     * Measures the song at [uri]. With [gently], it rests a little between bursts of decoding, so a big
     * first pass never hogs the tablet. Returns null if [stop] says to give up part-way (it's asked often).
     * Throws [IOException] if the file can't be read or decoded.
     */
    fun measure(uri: Uri, gently: Boolean, stop: () -> Boolean): Result? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IOException("No audio in $uri")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            // Android's MP3 decoder takes several frames at once; other formats get one piece at a time.
            val pack = mime == MediaFormat.MIMETYPE_AUDIO_MPEG
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()
            val output = Output(codec, uri, format)
            var inputDone = false
            var outputDone = false
            var burstStart = SystemClock.elapsedRealtime()
            val startedAt = SystemClock.elapsedRealtime()

            while (!outputDone) {
                if (stop()) return null
                // Hand the decoder every piece of the file it has room for, so it can work on several at
                // once: each hand-over goes to Android's decoder service and back, which takes a while.
                var fed = false
                while (!inputDone) {
                    val index = codec.dequeueInputBuffer(0)
                    if (index < 0) break
                    val buffer = codec.getInputBuffer(index)!!
                    val time = extractor.sampleTime
                    var size = 0
                    while (true) {
                        val next = extractor.sampleSize
                        if (next < 0 || (size > 0 && (!pack || size + next > buffer.capacity()))) break
                        size += extractor.readSampleData(buffer, size)
                        extractor.advance()
                    }
                    if (size == 0) {
                        codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(index, 0, size, time, 0)
                    }
                    fed = true
                }
                // Then take everything decoded so far, waiting only if there was nothing to hand over.
                var index = codec.dequeueOutputBuffer(output.info, if (fed) 0 else TIMEOUT_US)
                while (index != MediaCodec.INFO_TRY_AGAIN_LATER && !outputDone) {
                    outputDone = output.take(index)
                    if (!outputDone) index = codec.dequeueOutputBuffer(output.info, 0)
                }
                if (gently && SystemClock.elapsedRealtime() - burstStart > BURST_MS) {
                    Thread.sleep(REST_MS)
                    burstStart = SystemClock.elapsedRealtime()
                }
            }
            Log.d(
                TAG,
                "Decoded ${output.frames / output.rate} s of ${durationSeconds(format) ?: "?"} s " +
                    "in ${SystemClock.elapsedRealtime() - startedAt} ms, of which measuring ${output.meterNs / 1_000_000} ms",
            )
            val m = output.meter ?: return Result(null, null)
            return Result(m.integratedLufs?.toFloat(), m.peakDb?.toFloat())
        } catch (e: IllegalStateException) {
            // MediaCodec reports broken files this way (CodecException is one of these).
            throw IOException("Couldn't decode $uri", e)
        } catch (e: IllegalArgumentException) {
            throw IOException("Couldn't open $uri", e)
        } finally {
            runCatching { codec?.stop() }
            codec?.release()
            extractor.release()
        }
    }

    private fun durationSeconds(format: MediaFormat): Long? =
        if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1_000_000 else null

    /** What the decoder gives back: decoded sound for the meter, and changes of sample format. */
    private class Output(private val codec: MediaCodec, private val uri: Uri, format: MediaFormat) {
        val info = MediaCodec.BufferInfo()
        var meter: LoudnessMeter? = null
        var meterNs = 0L
        var frames = 0L
        val rate: Int get() = sampleRate
        private var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        private var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        private var encoding = AudioFormat.ENCODING_PCM_16BIT
        private var samples = FloatArray(0)
        private var shorts = ShortArray(0)

        /** Deals with one result of dequeueOutputBuffer; true at the end of the song. */
        fun take(index: Int): Boolean {
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val f = codec.outputFormat
                sampleRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                encoding = if (f.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                    f.getInteger(MediaFormat.KEY_PCM_ENCODING)
                } else {
                    AudioFormat.ENCODING_PCM_16BIT
                }
                return false
            }
            if (index < 0) return false
            val buffer = codec.getOutputBuffer(index)!!.order(ByteOrder.nativeOrder())
            if (info.size > 0) {
                val started = System.nanoTime()
                buffer.position(info.offset)
                buffer.limit(info.offset + info.size)
                val count = when (encoding) {
                    AudioFormat.ENCODING_PCM_16BIT -> info.size / 2
                    AudioFormat.ENCODING_PCM_FLOAT -> info.size / 4
                    else -> throw IOException("Unusual sample format $encoding in $uri")
                }
                if (samples.size < count) samples = FloatArray(count)
                if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
                    buffer.asFloatBuffer().get(samples, 0, count)
                } else {
                    // One bulk copy, then convert: much quicker than reading the buffer a sample at a time.
                    if (shorts.size < count) shorts = ShortArray(count)
                    buffer.asShortBuffer().get(shorts, 0, count)
                    for (i in 0 until count) samples[i] = shorts[i] / 32768f
                }
                val m = meter ?: LoudnessMeter(sampleRate, channels).also { meter = it }
                m.add(samples, count / channels)
                frames += count / channels
                meterNs += System.nanoTime() - started
            }
            codec.releaseOutputBuffer(index, false)
            return info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
        }
    }

    private companion object {
        const val TAG = "LoudnessAnalyzer"
        const val TIMEOUT_US = 10_000L
        /** When measuring gently: decode for this long, then rest. */
        const val BURST_MS = 200L
        const val REST_MS = 100L
    }
}
