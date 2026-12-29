package io.github.greeeny101.musicplayer.screen

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.greeeny101.musicplayer.MusicPlayerApplication
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Now and then while the screen is dark ([DarkScreen]): the moment for a new version that's waiting. */
class DarkAlarm : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? MusicPlayerApplication ?: return
        if (app.needsRescue) return
        val container = app.container
        container.darkScreen.restore(intent.getBooleanExtra(LEFT_OPEN, false))
        if (container.darkScreen.leftOpen) container.updates.onScreen = true
        container.darkScreen.setAlarm()
        Log.i("DarkScreen", "Awake for a moment")
        val pending = goAsync()
        // Outlives this: Android only gives an alarm a minute, and a download may take longer.
        val work = container.scope.launch { container.updates.whileDark() }
        container.scope.launch {
            withTimeoutOrNull(MAX_MS) { work.join() }
            pending.finish()
        }
    }

    companion object {
        const val LEFT_OPEN = "left_open"
        private const val MAX_MS = 45_000L
    }
}
