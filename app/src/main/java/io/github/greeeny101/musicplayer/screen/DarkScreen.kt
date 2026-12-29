package io.github.greeeny101.musicplayer.screen

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import io.github.greeeny101.musicplayer.ui.components.Battery
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * At night staff press the button at the side, so the screen goes dark, and leave the tablet on its charger (the bar
 * owner, 2026-12-29). An alarm then wakes the tablet itself, never the screen, every [EVERY_MS], so new versions still go
 * on ([DarkAlarm]). Off its charger the tablet may sleep, to save the battery.
 *
 * The wake lock alone isn't enough: Android ignores it about a minute after the app has left the screen, until an alarm
 * makes the app active again.
 *
 * Used on the main thread only.
 */
class DarkScreen(private val context: Context, private val scope: CoroutineScope, private val battery: StateFlow<Battery?>) {
    private val power = context.getSystemService(PowerManager::class.java)
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private var holding = false
    private val awake = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MusicPlayer:dark").apply { setReferenceCounted(false) }

    /** The screen went dark on MusicPlayer: it's what staff left on the tablet, and expect to find again. */
    var leftOpen = false
        private set

    /** An alarm started the app again, after Android had closed it: [leftOpen] as it was. */
    fun restore(leftOpen: Boolean) {
        if (!power.isInteractive && leftOpen) this.leftOpen = true
    }

    fun start() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = check()
        }
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        scope.launch { battery.map { it?.plugged == true }.distinctUntilChanged().collect { check() } }
    }

    /** MusicPlayer came on screen, or left it: for another app, or because the screen went dark. */
    fun setOnScreen(visible: Boolean) {
        leftOpen = !visible && !power.isInteractive
        setAlarm() // it remembers leftOpen
    }

    private fun check() {
        val hold = !power.isInteractive && battery.value?.plugged == true
        if (hold == holding) return
        holding = hold
        Log.i(TAG, if (hold) "The screen is dark: keeping the tablet awake" else "Not keeping the tablet awake")
        if (hold) awake.acquire(MAX_MS) else if (awake.isHeld) awake.release()
        if (hold) setAlarm() else alarms.cancel(alarm(false))
    }

    /** One at a time: Android doesn't repeat alarms that work while the tablet sleeps. */
    fun setAlarm() {
        if (holding) alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + EVERY_MS, alarm(leftOpen))
    }

    private fun alarm(leftOpen: Boolean): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, DarkAlarm::class.java).putExtra(DarkAlarm.LEFT_OPEN, leftOpen),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private companion object {
        const val TAG = "DarkScreen"
        const val EVERY_MS = 15 * 60_000L

        /** Longer than the bar is ever closed for a night; the tablet may sleep after that. */
        const val MAX_MS = 24 * 60 * 60_000L
    }
}
