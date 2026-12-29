package io.github.greeeny101.musicplayer.screen

import android.app.Activity
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.WindowManager

/**
 * Dims the screen while nobody touches it, to save the battery (the user's idea, 2026-12-29). The first touch brings the
 * light back, and works as usual: everything can still be read on the dimmed screen.
 */
class ScreenDimmer(private val activity: Activity) {
    private var touchedAt = SystemClock.elapsedRealtime()
    private var dimmedTo: Int? = null

    fun touched() {
        touchedAt = SystemClock.elapsedRealtime()
        show(null)
    }

    /**
     * Call now and then, and when something here changes. [percent]: how much of the normal light is left, see [Dimming].
     * [preview]: the owner is choosing it, so it shows straight away.
     */
    fun check(percent: Int, videoPlaying: Boolean, preview: Boolean) {
        // Without the focus, a pop-up is open (its touches don't come through here) or another app is on top.
        val untouchedMs = SystemClock.elapsedRealtime() - touchedAt
        val dim = Dimming.isDue(percent, videoPlaying, activity.hasWindowFocus(), untouchedMs) || (preview && percent < Dimming.OFF)
        show(percent.takeIf { dim })
    }

    private fun show(percent: Int?) {
        if (percent == dimmedTo) return
        if (percent == null || dimmedTo == null) Log.i(TAG, if (percent == null) "Full brightness" else "Dimmed to $percent%")
        dimmedTo = percent
        val normal = Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 255) / 255f
        activity.window.attributes = activity.window.attributes.apply {
            screenBrightness = if (percent == null) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE else Dimming.brightness(normal, percent)
        }
    }

    private companion object {
        const val TAG = "ScreenDimmer"
    }
}

object Dimming {
    /** Don't dim. */
    const val OFF = 100
    const val LEAST = 10
    const val DEFAULT = 30
    const val AFTER_MS = 5 * 60_000L

    /** Never quite black, whatever the tablet's brightness is set to. */
    private const val DARKEST = 0.02f

    fun isDue(percent: Int, videoPlaying: Boolean, inFront: Boolean, untouchedMs: Long): Boolean =
        percent < OFF && !videoPlaying && inFront && untouchedMs >= AFTER_MS

    /** [normal]: the tablet's own brightness, 0 to 1. Dimming never makes the screen brighter than that. */
    fun brightness(normal: Float, percent: Int): Float = (normal * percent / 100f).coerceAtLeast(minOf(DARKEST, normal)).coerceIn(0.001f, 1f)
}
