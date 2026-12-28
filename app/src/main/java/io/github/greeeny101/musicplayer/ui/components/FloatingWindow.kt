package io.github.greeeny101.musicplayer.ui.components

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Log
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.greeeny101.musicplayer.R
import io.github.greeeny101.musicplayer.model.Track

/**
 * Android's small window over other apps (picture-in-picture), so a YouTube video can still be seen, and so may
 * still play, when staff leave MusicPlayer (decided 2026-12-28).
 *
 * It opens by itself when they leave while a video is playing. Android doesn't let an app open it later, so it stays
 * open when a song from the tablet follows, showing the song, and the next video plays in it too. Closing it is
 * the same as leaving the app: a video pauses, a song from the tablet carries on.
 */
class FloatingWindow(private val activity: ComponentActivity, onPlayPause: () -> Unit, onSkip: () -> Unit) {

    /** What the window depends on: [video] is where the video is on the screen, for a smooth change of size. */
    data class Wants(val videoPlaying: Boolean, val playing: Boolean, val video: Rect?)

    private val supported = activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    private var wants = Wants(videoPlaying = false, playing = false, video = null)

    /** MusicPlayer itself is opening something, such as the file picker or Google's sign-in: no window for that. */
    private var openingSomething = false

    private val buttons = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                PLAY_PAUSE -> onPlayPause()
                SKIP -> onSkip()
            }
        }
    }

    init {
        val actions = IntentFilter(PLAY_PAUSE).apply { addAction(SKIP) }
        ContextCompat.registerReceiver(activity, buttons, actions, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun close() = activity.unregisterReceiver(buttons)

    fun update(wants: Wants) {
        if (wants == this.wants) return
        this.wants = wants
        apply()
    }

    fun openingSomething() {
        openingSomething = true
        apply()
    }

    fun backOnScreen() {
        if (!openingSomething) return
        openingSomething = false
        apply()
    }

    /** Home, or another app. From Android 12 the window opens by itself then. */
    fun leaving() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && wants.videoPlaying && !openingSomething) open()
    }

    /** False when Android won't have it, for example because the owner turned these windows off for MusicPlayer. */
    fun open(): Boolean = try {
        supported && activity.enterPictureInPictureMode(params())
    } catch (e: IllegalStateException) {
        Log.w(TAG, "The window didn't open: ${e.message}")
        false
    }

    private fun apply() {
        if (!supported) return
        try {
            activity.setPictureInPictureParams(params())
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Android refused the window's settings: ${e.message}")
        }
    }

    private fun params(): PictureInPictureParams = PictureInPictureParams.Builder()
        .setAspectRatio(Rational(16, 9))
        .setSourceRectHint(wants.video)
        .setActions(
            listOf(
                if (wants.playing) action(PLAY_PAUSE, R.drawable.window_pause, "Pause") else action(PLAY_PAUSE, R.drawable.window_play, "Play"),
                action(SKIP, R.drawable.window_skip, "Next song"),
            ),
        )
        .apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setAutoEnterEnabled(wants.videoPlaying && !openingSomething)
                // A web page can't be stretched smoothly: Android fades between sizes instead.
                setSeamlessResizeEnabled(false)
            }
        }
        .build()

    private fun action(name: String, icon: Int, label: String) = RemoteAction(
        Icon.createWithResource(activity, icon),
        label,
        label,
        PendingIntent.getBroadcast(activity, 0, Intent(name).setPackage(activity.packageName), PendingIntent.FLAG_IMMUTABLE),
    )

    private companion object {
        const val TAG = "FloatingWindow"
        const val PLAY_PAUSE = "io.github.greeeny101.musicplayer.WINDOW_PLAY_PAUSE"
        const val SKIP = "io.github.greeeny101.musicplayer.WINDOW_SKIP"
    }
}

/** What the window shows when it isn't a video's turn: the song playing. */
@Composable
fun FloatingSong(track: Track?, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxSize()
            .background(colors.surfaceContainer)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (track != null) {
            ArtworkTile(
                seed = track.album ?: track.title,
                artUri = track.uri,
                coverUrl = track.coverUrl,
                artSizePx = 256,
                modifier = Modifier
                    .fillMaxHeight(0.7f)
                    .aspectRatio(1f),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                track?.title ?: "Nothing playing",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (track != null) {
                Text(
                    track.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
