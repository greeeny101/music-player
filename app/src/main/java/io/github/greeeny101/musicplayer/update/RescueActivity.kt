package io.github.greeeny101.musicplayer.update

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import io.github.greeeny101.musicplayer.MainActivity
import io.github.greeeny101.musicplayer.companion.TabletReport
import io.github.greeeny101.musicplayer.data.Http
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Shown instead of the app when this version can't start: it looks for a repaired one every minute and installs it, at
 * any hour. It runs in a process of its own and uses only Android's plain views, so whatever broke the app can't break
 * this too.
 */
class RescueActivity : Activity() {
    private lateinit var text: TextView

    /** Wakes the search up early. */
    private val lookNow = LinkedBlockingQueue<Unit>(1)

    @Volatile
    private var searching = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val space = (24 * resources.displayMetrics.density).toInt()
        fun line(words: String, size: Float, color: Int) = TextView(this).apply {
            setText(words)
            textSize = size
            setTextColor(color)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, space / 2)
        }
        text = line("Looking for a repaired version…", 18f, Color.WHITE)
        val crash = StartGuard(this).lastCrash()
        val buttons = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            addView(button("Try again") { tryAgain() })
            addView(button("Look again") { lookNow.offer(Unit) })
        }
        setContentView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(space, space, space, space)
                addView(line("MusicPlayer couldn't start", 28f, Color.WHITE))
                addView(text)
                addView(line("Your music and playlists are safe. Keep the tablet on the Wi-Fi.", 16f, Color.LTGRAY))
                addView(buttons)
                val version = packageManager.getPackageInfo(packageName, 0).versionName
                val what = CrashText.short(crash?.optString("trace").orEmpty())
                addView(line("$version $what".take(200), 12f, Color.GRAY))
            },
        )
        thread(name = "rescue") { search() }
        thread(name = "rescue-report") { report() }
    }

    override fun onDestroy() {
        searching = false
        lookNow.offer(Unit)
        super.onDestroy()
    }

    private fun button(words: String, onClick: () -> Unit) = Button(this).apply {
        text = words
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
    }

    private fun say(words: String) = runOnUiThread { text.text = words }

    private fun search() {
        val updater = try {
            Updater(this, Http(this), UpdateStore(this))
        } catch (e: Exception) {
            say(Updater.problemText(e))
            return
        }
        while (searching) {
            say("Looking for a repaired version…")
            try {
                val info = updater.newest()
                if (info == null) {
                    say("There's no repaired version yet. The tablet looks again every minute.")
                } else {
                    say("Downloading ${info.versionName}…")
                    updater.download(info)
                    say("Installing ${info.versionName}… If Android asks, tap Update.")
                    updater.install(info, byHand = true, reopen = true)
                    // Android closes this screen when it's done. Still here a good while later: it didn't work.
                    lookNow.poll(3, TimeUnit.MINUTES)
                    continue
                }
            } catch (e: Exception) {
                Log.w(Updater.TAG, "Rescue: ${e.javaClass.simpleName}")
                say(Updater.problemText(e))
            }
            lookNow.poll(1, TimeUnit.MINUTES)
        }
    }

    /** So the crash can be looked at from home. Extra: whatever goes wrong here is left alone. */
    private fun report() {
        try {
            TabletReport.sendFromRescue(this)
        } catch (e: Throwable) {
            Log.w(Updater.TAG, "Rescue: no report (${e.javaClass.simpleName})")
        }
    }

    private fun tryAgain() {
        StartGuard(this).allowOneMore()
        StartGuard.stopApp(this)
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}
