package io.github.greeeny101.musicplayer

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.greeeny101.musicplayer.ui.AppViewModel
import io.github.greeeny101.musicplayer.ui.MusicPlayerApp
import io.github.greeeny101.musicplayer.update.RescueActivity

class MainActivity : ComponentActivity() {
    /** The same view model the screens use (both belong to this activity). */
    private val vm: AppViewModel by viewModels()
    private val app get() = application as MusicPlayerApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (app.needsRescue) {
            startActivity(Intent(this, RescueActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
            return
        }
        enableEdgeToEdge()
        // The bar tablet should never go to sleep while the app is open.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()
        setContent { MusicPlayerApp() }
        holdFirstFrameUntilReady()
    }

    /**
     * Android shows the app's icon until the first frame is drawn. Holding that frame back until the theme
     * and the music are loaded means staff see the real screen straight away, instead of a dark
     * "Nothing playing" that changes a moment later. Never longer than [MAX_HOLD_MS]: after that the
     * screen shows "Loading your music…".
     */
    private fun holdFirstFrameUntilReady() {
        val content = findViewById<View>(android.R.id.content)
        val started = SystemClock.uptimeMillis()
        var readyLastTime = false
        content.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val ready = vm.readyToShow || SystemClock.uptimeMillis() - started > MAX_HOLD_MS
                // One more frame once it's ready, so the screen has caught up with what was loaded.
                if (ready && readyLastTime) {
                    content.viewTreeObserver.removeOnPreDrawListener(this)
                    return true
                }
                readyLastTime = ready
                return false // Android tries again next frame
            }
        })
    }

    /** An update waits until nobody is using the app. */
    override fun onUserInteraction() {
        super.onUserInteraction()
        if (!app.needsRescue) app.container.updates.touched()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Bars can come back after a swipe, a dialog or another app; hide them again on return.
        if (hasFocus) hideSystemBars()
    }

    /**
     * Full screen: hides the status bar and the taskbar/navigation buttons so the mixer gets the
     * whole height. A swipe in from the top or bottom edge shows them briefly (back, home, etc.).
     */
    private fun hideSystemBars() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private companion object {
        const val MAX_HOLD_MS = 3_000L
    }
}
