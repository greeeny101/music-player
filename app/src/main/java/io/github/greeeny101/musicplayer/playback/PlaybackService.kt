package io.github.greeeny101.musicplayer.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import io.github.greeeny101.musicplayer.MainActivity
import io.github.greeeny101.musicplayer.MusicPlayerApplication
import io.github.greeeny101.musicplayer.R
import io.github.greeeny101.musicplayer.audio.SoundProcessor

/**
 * Plays the music in the background, so it carries on when staff switch apps or the screen turns off.
 * Android shows its controls (play/pause, next, previous) in the notification shade while music plays.
 * What to play comes from [QueueController].
 */
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null

    private val container get() = (application as MusicPlayerApplication).container
    private val queue: QueueController get() = container.queue

    // The notification's small icon and the audio sink are set through Media3 calls marked as
    // "may change in later versions".
    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val sound = container.sound
        // The sound chain (auto-level, this-song volume, EQ, limiter) sits in the player's audio path.
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(SoundProcessor(sound))).build()
        }
        val player = ExoPlayer.Builder(this, renderers)
            // Pause when another app starts playing sound, and when Bluetooth speakers or headphones disconnect
            // (so music doesn't suddenly come out of the tablet's own speaker).
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player).setSessionActivity(openApp).build()
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(R.drawable.ic_notification) },
        )
        queue.attach(player)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        session?.run {
            queue.detach(player)
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
