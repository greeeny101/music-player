package io.github.greeeny101.musicplayer.youtube

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.PlayerConstants
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.YouTubePlayer
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.listeners.AbstractYouTubePlayerListener
import io.github.greeeny101.musicplayer.model.YouTubeVideo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * The YouTube video: what it should be doing, kept for as long as the app runs. The video itself is shown by
 * one player on the screen (`VideoOverlay`), which can come and go (another screen, the app closing):
 * whenever it's there again, it's told what to play from here. Use from the main thread only.
 *
 * [QueueController] decides what plays; this tells it when a video starts, ends or fails.
 */
class YouTubeController(private val context: Context, private val scope: CoroutineScope) {

    /** Why a video couldn't play, in words for staff. */
    enum class Problem(val text: String) {
        NOT_EMBEDDABLE("it can't play in other apps"),
        NOT_FOUND("the video isn't there any more"),
        NO_INTERNET("no internet"),
        DIDNT_LOAD("YouTube didn't load"),
        REFUSED("YouTube refused it"),
    }

    interface Listener {
        fun onVideoStarted(key: Long)
        fun onVideoEnded(key: Long)
        fun onVideoFailed(key: Long, problem: Problem)
        /** Paused or played from the video itself (a tap on it, or the app leaving the screen). */
        fun onVideoPlayingChanged(key: Long, playing: Boolean)
    }

    data class State(
        /** The queue item the video belongs to, and the video; null when no YouTube song is current. */
        val key: Long? = null,
        val video: YouTubeVideo? = null,
        /** Whether it should be playing. */
        val playing: Boolean = false,
        /** Seconds, once the player knows (part of a video counts only that part). */
        val durationSec: Int = 0,
        /** A player should be on screen: a YouTube song is current or next. */
        val needed: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    var listener: Listener? = null

    /** Seconds into the video (not into the song), updated several times a second while playing. */
    @Volatile
    private var videoSecond = 0f
    private var player: YouTubePlayer? = null
    private var volume = 100
    private var startedKey: Long? = null
    private var endedKey: Long? = null
    private var watchdog: Job? = null

    /** The app is on screen (YouTube may only play while its video can be seen). */
    var onScreen = false
        private set

    /** Seconds into the song: for part of a video, from the part's start. */
    fun positionMs(): Long {
        val start = _state.value.video?.startSec ?: 0
        return ((videoSecond - start).coerceAtLeast(0f) * 1000).toLong()
    }

    // ------------------------------------------------------------------ from QueueController

    /** Lines up [video] for queue item [key], [fromMs] into the song, playing or paused. */
    fun load(key: Long, video: YouTubeVideo, fromMs: Long, play: Boolean, knownDurationSec: Int) {
        Log.i(TAG, "Load ${video.id} (song $key) from ${fromMs / 1000} s, ${if (play) "playing" else "paused"}")
        startedKey = null
        endedKey = null
        videoSecond = video.startSec + fromMs / 1000f
        val partLength = video.endSec?.let { it - video.startSec }
        _state.value = _state.value.copy(
            key = key,
            video = video,
            playing = play,
            durationSec = partLength ?: knownDurationSec,
            needed = true,
        )
        if (play && !online()) {
            fail(key, Problem.NO_INTERNET)
            return
        }
        player?.let(::apply)
        watchLoading()
    }

    fun play() {
        val s = _state.value
        val key = s.key ?: return
        if (!online() && startedKey != key) {
            fail(key, Problem.NO_INTERNET)
            return
        }
        _state.value = s.copy(playing = true)
        player?.play()
        watchLoading()
    }

    fun pause() {
        _state.value = _state.value.copy(playing = false)
        player?.pause()
    }

    /** [ms] into the song. */
    fun seekTo(ms: Long) {
        val start = _state.value.video?.startSec ?: 0
        videoSecond = start + ms / 1000f
        player?.seekTo(videoSecond)
    }

    /** No YouTube song is current any more. [stillNeeded]: one is next, so keep the player ready. */
    fun stop(stillNeeded: Boolean) {
        watchdog?.cancel()
        if (_state.value.key != null) player?.pause()
        _state.value = State(needed = stillNeeded)
        videoSecond = 0f
    }

    fun setNeeded(needed: Boolean) {
        val s = _state.value
        if (s.key == null && s.needed != needed) _state.value = s.copy(needed = needed)
    }

    /** 0–100: YouTube's player can't go louder than its normal volume. */
    fun setVolume(percent: Int) {
        volume = percent.coerceIn(0, 100)
        player?.setVolume(volume)
    }

    // ------------------------------------------------------------------ from the screen

    fun setOnScreen(visible: Boolean) {
        onScreen = visible
    }

    /** Fired by the on-screen player. */
    val playerListener = object : AbstractYouTubePlayerListener() {
        override fun onReady(youTubePlayer: YouTubePlayer) {
            Log.i(TAG, "Player ready")
            player = youTubePlayer
            apply(youTubePlayer)
        }

        override fun onStateChange(youTubePlayer: YouTubePlayer, state: PlayerConstants.PlayerState) {
            val s = _state.value
            val key = s.key ?: return
            when (state) {
                PlayerConstants.PlayerState.PLAYING -> {
                    watchdog?.cancel()
                    if (startedKey != key) {
                        Log.i(TAG, "Started ${s.video?.id}")
                        startedKey = key
                        listener?.onVideoStarted(key)
                    }
                    if (!s.playing) {
                        _state.value = s.copy(playing = true)
                        listener?.onVideoPlayingChanged(key, true)
                    }
                }
                // Only once it has started: a video being swapped for another can report a pause first.
                PlayerConstants.PlayerState.PAUSED -> if (s.playing && startedKey == key) {
                    Log.i(TAG, "Paused by the video or the app leaving the screen")
                    _state.value = s.copy(playing = false)
                    listener?.onVideoPlayingChanged(key, false)
                }
                PlayerConstants.PlayerState.ENDED -> ended(key)
                else -> Unit
            }
        }

        override fun onError(youTubePlayer: YouTubePlayer, error: PlayerConstants.PlayerError) {
            val key = _state.value.key ?: return
            Log.w(TAG, "Video ${_state.value.video?.id} failed: $error")
            fail(
                key,
                when (error) {
                    PlayerConstants.PlayerError.VIDEO_NOT_PLAYABLE_IN_EMBEDDED_PLAYER -> Problem.NOT_EMBEDDABLE
                    PlayerConstants.PlayerError.VIDEO_NOT_FOUND -> Problem.NOT_FOUND
                    else -> if (online()) Problem.REFUSED else Problem.NO_INTERNET
                },
            )
        }

        override fun onCurrentSecond(youTubePlayer: YouTubePlayer, second: Float) {
            val s = _state.value
            val key = s.key ?: return
            if (startedKey != key) return // the previous video's last report
            videoSecond = second
            val end = s.video?.endSec
            if (end != null && second >= end) {
                youTubePlayer.pause()
                ended(key)
            }
        }

        override fun onVideoDuration(youTubePlayer: YouTubePlayer, duration: Float) {
            val s = _state.value
            if (s.key == null || s.video?.endSec != null || duration <= 0f) return
            val seconds = (duration - s.video!!.startSec).toInt().coerceAtLeast(0)
            if (seconds != s.durationSec) _state.value = s.copy(durationSec = seconds)
        }
    }

    /** The on-screen player has gone (another layout, or the app closed). */
    fun detach() {
        Log.i(TAG, "Player gone from the screen")
        player = null
        val s = _state.value
        if (s.key != null && s.playing) {
            _state.value = s.copy(playing = false)
            listener?.onVideoPlayingChanged(s.key, false)
        }
    }

    // ------------------------------------------------------------------ internals

    private fun apply(p: YouTubePlayer) {
        p.setVolume(volume)
        val s = _state.value
        val video = s.video ?: return
        if (s.playing) p.loadVideo(video.id, videoSecond) else p.cueVideo(video.id, videoSecond)
    }

    private fun ended(key: Long) {
        if (endedKey == key) return
        Log.i(TAG, "Ended ${_state.value.video?.id} at ${videoSecond.toInt()} s")
        endedKey = key
        watchdog?.cancel()
        listener?.onVideoEnded(key)
    }

    /** Told after the current call finishes, so the queue isn't changed while it's busy. */
    private fun fail(key: Long, problem: Problem) {
        Log.w(TAG, "Couldn't play ${_state.value.video?.id}: $problem")
        watchdog?.cancel()
        _state.value = _state.value.copy(playing = false)
        scope.launch { if (_state.value.key == key) listener?.onVideoFailed(key, problem) }
    }

    /**
     * If YouTube's player itself never loads (bad connection), the song would wait forever. Once it has
     * loaded, YouTube reports its own errors; adverts can take a while, so they aren't timed.
     */
    private fun watchLoading() {
        watchdog?.cancel()
        val key = _state.value.key ?: return
        if (player != null) return
        watchdog = scope.launch {
            delay(LOAD_TIMEOUT_MS)
            val s = _state.value
            if (s.key == key && s.playing && player == null && startedKey != key) {
                fail(key, if (online()) Problem.DIDNT_LOAD else Problem.NO_INTERNET)
            }
        }
    }

    /** The tablet has a working internet connection (Android has checked it reaches the internet). */
    fun online(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    /**
     * Whether YouTube can be reached right now, after a search got no answer. [online] alone isn't enough: it can go on
     * saying yes for a while after the internet behind the Wi-Fi has gone. Two short tries, so one lost message doesn't count.
     */
    suspend fun reachesInternet(): Boolean = withContext(Dispatchers.IO) {
        repeat(2) { if (online() && answers()) return@withContext true }
        false
    }

    private fun answers(): Boolean = try {
        val c = URL(CHECK_ADDRESS).openConnection() as HttpURLConnection
        c.connectTimeout = CHECK_TIMEOUT_MS
        c.readTimeout = CHECK_TIMEOUT_MS
        c.instanceFollowRedirects = false // a Wi-Fi's own sign-in page isn't YouTube
        try {
            c.responseCode == 204
        } finally {
            c.disconnect()
        }
    } catch (_: IOException) {
        false
    }

    companion object {
        /** YouTube's own address for checking a connection: it answers 204 with nothing in it. */
        private const val CHECK_ADDRESS = "https://www.youtube.com/generate_204"
        private const val CHECK_TIMEOUT_MS = 4_000
        private const val TAG = "YouTubeController"
        private const val LOAD_TIMEOUT_MS = 20_000L
    }
}
