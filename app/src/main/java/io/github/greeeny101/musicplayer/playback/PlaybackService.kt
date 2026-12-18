package io.github.greeeny101.musicplayer.playback

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import io.github.greeeny101.musicplayer.MainActivity
import io.github.greeeny101.musicplayer.MusicPlayerApplication
import io.github.greeeny101.musicplayer.R

/**
 * Plays the music in the background, so it carries on when staff switch apps or the screen turns off.
 * Android shows its controls (play/pause, next, previous) in the notification shade while music plays.
 * What to play comes from [QueueController].
 */
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null

    private val queue: QueueController get() = (application as MusicPlayerApplication).container.queue

    // The notification's small icon is set through a Media3 call marked as "may change in later versions".
    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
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
