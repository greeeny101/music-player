package io.github.greeeny101.musicplayer

import android.content.Intent
import android.content.IntentSender
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.snapshotFlow
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.greeeny101.musicplayer.screen.ScreenDimmer
import io.github.greeeny101.musicplayer.ui.AppViewModel
import io.github.greeeny101.musicplayer.ui.MusicPlayerApp
import io.github.greeeny101.musicplayer.ui.Screen
import io.github.greeeny101.musicplayer.ui.components.FloatingWindow
import io.github.greeeny101.musicplayer.update.RescueActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** The same view model the screens use (both belong to this activity). */
    private val vm: AppViewModel by viewModels()
    private val app get() = application as MusicPlayerApplication

    private val dimmer by lazy { ScreenDimmer(this) }

    /** The small window over other apps; null only when the app can't start ([RescueActivity]). */
    private var floatingWindow: FloatingWindow? = null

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
        setUpFloatingWindow()
        setUpDimming()
    }

    private fun setUpDimming() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                dimmer.touched() // opened again, or the screen turned back on
                val now = snapshotFlow { Triple(vm.settings.dimPercent, vm.youTubeShowing && vm.isPlaying, vm.dimPreview) }
                now.collectLatest { (percent, video, preview) ->
                    while (true) {
                        dimmer.check(percent, video, preview)
                        delay(DIM_CHECK_MS)
                    }
                }
            }
        }
    }

    private fun setUpFloatingWindow() {
        val floating = FloatingWindow(this, onPlayPause = vm::togglePlay, onSkip = vm::skipNext)
        floatingWindow = floating
        vm.inFloatingWindow = isInPictureInPictureMode
        addOnPictureInPictureModeChangedListener { vm.inFloatingWindow = it.isInPictureInPictureMode }
        // Back on Now Playing leaves the app, which Android doesn't open the window for.
        val back = onBackPressedDispatcher.addCallback(this, enabled = false) { if (!floating.open()) moveTaskToBack(true) }
        lifecycleScope.launch {
            snapshotFlow { vm.screen == Screen.NOW_PLAYING && vm.youTubeShowing && vm.isPlaying }.collect { back.isEnabled = it }
        }
        lifecycleScope.launch {
            snapshotFlow {
                FloatingWindow.Wants(
                    videoPlaying = vm.youTubeShowing && vm.isPlaying,
                    playing = vm.isPlaying,
                    video = vm.videoBounds?.let { Rect(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt()) },
                )
            }.collect(floating::update)
        }
    }

    override fun onDestroy() {
        floatingWindow?.close()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        floatingWindow?.backOnScreen()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        floatingWindow?.leaving()
    }

    /** Everything MusicPlayer opens itself comes through here or the one below: the video isn't floated over those. */
    @Deprecated("Android's own")
    @Suppress("DEPRECATION")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) =
        openingSomething { super.startActivityForResult(intent, requestCode, options) }

    @Deprecated("Android's own")
    @Suppress("DEPRECATION")
    override fun startIntentSenderForResult(
        intent: IntentSender, requestCode: Int, fillInIntent: Intent?, flagsMask: Int, flagsValues: Int, extraFlags: Int, options: Bundle?,
    ) = openingSomething {
        super.startIntentSenderForResult(intent, requestCode, fillInIntent, flagsMask, flagsValues, extraFlags, options)
    }

    private inline fun openingSomething(open: () -> Unit) {
        floatingWindow?.openingSomething()
        try {
            open()
        } catch (e: Exception) {
            floatingWindow?.backOnScreen()
            throw e
        }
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
        if (app.needsRescue) return
        app.container.updates.touched()
        dimmer.touched()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Bars can come back after a swipe, a dialog or another app; hide them again on return.
        if (hasFocus) hideSystemBars()
        // A pop-up opened or closed: its touches don't come through onUserInteraction, so the 5 minutes start again.
        if (!app.needsRescue) dimmer.touched()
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
        const val DIM_CHECK_MS = 10_000L
    }
}
