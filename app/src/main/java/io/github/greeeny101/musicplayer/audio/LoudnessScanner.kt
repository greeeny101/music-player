package io.github.greeeny101.musicplayer.audio

import android.content.Context
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.core.net.toUri
import io.github.greeeny101.musicplayer.data.LoudnessResult
import io.github.greeeny101.musicplayer.library.LibraryRepository
import io.github.greeeny101.musicplayer.playback.QueueController
import io.github.greeeny101.musicplayer.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

/**
 * Measures each song's loudness once, for auto-level, whenever the app is open (decided 2026-12-19):
 * the song playing and the next one first (a few seconds each), so almost nothing plays un-levelled,
 * then the rest of Up Next, then the whole library, one song at a time on a low-priority thread.
 * Songs not measured yet play as they are. A song is measured again only if its file changes.
 */
class LoudnessScanner(
    context: Context,
    private val library: LibraryRepository,
    private val scope: CoroutineScope,
    private val songs: StateFlow<List<Track>?>,
    private val queue: StateFlow<QueueController.State>,
) {
    data class Progress(
        val measured: Int = 0,
        val total: Int = 0,
        /** Songs that couldn't be measured (they play as they are). */
        val failed: Int = 0,
        /** A rough guess, once a few songs have been timed. */
        val msLeft: Long? = null,
    ) {
        val done: Boolean get() = measured >= total
    }

    private val _progress = MutableStateFlow(Progress())
    val progress: StateFlow<Progress> = _progress.asStateFlow()

    private val _measuring = MutableStateFlow<String?>(null)

    /** The id of the song being measured right now, if any. */
    val measuring: StateFlow<String?> = _measuring.asStateFlow()

    private val analyzer = LoudnessAnalyzer(context)
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_LOWEST)
            task.run()
        }, "loudness").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    // Only used on the worker thread.
    /** Measured but not saved yet: results are saved several at a time, so the library refreshes less often. */
    private val unsaved = mutableListOf<LoudnessResult>()
    private val tried = HashSet<String>()
    private val failedNow = HashSet<String>()
    private var lastSave = 0L
    private var timedMs = 0L
    private var timedSongs = 0

    private var started = false

    /** Call once the app may read the music. */
    fun start() {
        if (started) return
        started = true
        scope.launch(worker) { for (signal in wake) runRound() }
        scope.launch { songs.collect { if (it != null) wake.trySend(Unit) } }
        scope.launch {
            queue.map { listOfNotNull(it.current?.track?.id, it.upNext.firstOrNull()?.track?.id) }
                .distinctUntilChanged()
                .collect { wake.trySend(Unit) }
        }
    }

    private suspend fun runRound() {
        updateProgress()
        while (true) {
            val (track, urgent) = nextSong() ?: break
            _measuring.value = track.id
            val startedAt = SystemClock.elapsedRealtime()
            val result = try {
                analyzer.measure(track.uri!!.toUri(), gently = !urgent, stop = { !urgent && urgentWaiting() })
            } catch (e: Exception) {
                // Whatever went wrong with this file, carry on with the others.
                Log.w(TAG, "Couldn't measure ${track.title}", e)
                LoudnessAnalyzer.Result(null, null)
            } finally {
                _measuring.value = null
            }
            // Stopped part-way for the song playing or the next one; this one comes round again.
            if (result == null) continue
            val tookMs = SystemClock.elapsedRealtime() - startedAt
            Log.d(TAG, "${track.title}: ${result.lufs} LUFS, peak ${result.peakDb} dB, ${tookMs} ms")
            tried += track.id
            if (result.lufs == null) failedNow += track.id
            if (!urgent) {
                timedMs += tookMs
                timedSongs++
            }
            track.id.toLongOrNull()?.let { unsaved += LoudnessResult(it, result.lufs, result.peakDb, System.currentTimeMillis()) }
            if (urgent || unsaved.size >= SAVE_EVERY || SystemClock.elapsedRealtime() - lastSave > SAVE_AFTER_MS) save()
            updateProgress()
        }
        save()
        updateProgress()
    }

    private fun needs(track: Track?): Boolean =
        track != null && !track.isYouTube && track.uri != null && !track.loudnessMeasured && track.id !in tried

    /** The song playing, then the next one, then the rest of Up Next, then the library (hidden songs last). */
    private fun nextSong(): Pair<Track, Boolean>? {
        val q = queue.value
        listOfNotNull(q.current, q.upNext.firstOrNull()).firstOrNull { needs(it.track) }?.let { return it.track to true }
        q.upNext.drop(1).firstOrNull { needs(it.track) }?.let { return it.track to false }
        val all = songs.value.orEmpty()
        val track = all.firstOrNull { needs(it) && !it.hidden } ?: all.firstOrNull(::needs) ?: return null
        return track to false
    }

    private fun urgentWaiting(): Boolean {
        val q = queue.value
        return needs(q.current?.track) || needs(q.upNext.firstOrNull()?.track)
    }

    private suspend fun save() {
        if (unsaved.isEmpty()) return
        val batch = unsaved.toList()
        unsaved.clear()
        library.saveLoudness(batch)
        lastSave = SystemClock.elapsedRealtime()
    }

    private fun updateProgress() {
        val local = songs.value.orEmpty().filter { !it.isYouTube && it.uri != null }
        val measured = local.count { it.loudnessMeasured || it.id in tried }
        val failed = local.count { (it.loudnessMeasured && it.loudnessLufs == null) || it.id in failedNow }
        val left = local.size - measured
        val msLeft = if (timedSongs >= 3 && left > 0) timedMs / timedSongs * left else null
        _progress.value = Progress(measured, local.size, failed, msLeft)
    }

    private companion object {
        const val TAG = "LoudnessScanner"
        const val SAVE_EVERY = 10
        const val SAVE_AFTER_MS = 30_000L
    }
}
