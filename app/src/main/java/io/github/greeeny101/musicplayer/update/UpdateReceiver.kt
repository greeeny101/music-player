package io.github.greeeny101.musicplayer.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.provider.Settings
import android.util.Log
import io.github.greeeny101.musicplayer.MainActivity

/** Hears from Android how an update went, and opens the app again once the new version is on. */
class UpdateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val store = UpdateStore(context)
        when (intent.action) {
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                val reopen = store.read().optBoolean(UpdateStore.REOPEN)
                store.edit { remove(UpdateStore.REOPEN) }
                Log.i(Updater.TAG, "A new version is on" + if (reopen) ", opening it" else "")
                // Android only allows this with "Appear on top"; without it, staff open the app themselves.
                if (reopen && Settings.canDrawOverlays(context)) {
                    context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            RESULT -> onResult(context, store, intent)
        }
    }

    private fun onResult(context: Context, store: UpdateStore, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        Log.i(Updater.TAG, "Android's answer: $status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()}")
        when (status) {
            // The new version's own first start notes it.
            PackageInstaller.STATUS_SUCCESS -> return
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val byHand = store.read().optJSONObject(UpdateStore.INSTALLING)?.optBoolean("by_hand") == true
                store.edit { put(UpdateStore.NEEDS_TAP, true) }
                val question = questionFrom(intent)
                if (byHand && question != null) {
                    context.startActivity(question.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    UpdateEvents.changed.tryEmit(Unit) // the buttons work again, in case nobody answers
                    return
                }
                // Nobody is there to answer: the sign in the top bar asks staff to do it.
                val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
                runCatching { context.packageManager.packageInstaller.abandonSession(id) }
                store.edit { remove(UpdateStore.INSTALLING) }
            }
            else -> store.edit {
                remove(UpdateStore.INSTALLING)
                put(UpdateStore.PROBLEM, problemFor(status))
            }
        }
        UpdateEvents.changed.tryEmit(Unit)
    }

    private fun questionFrom(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }

    private fun problemFor(status: Int): String = when (status) {
        PackageInstaller.STATUS_FAILURE_ABORTED -> "The update was cancelled"
        PackageInstaller.STATUS_FAILURE_BLOCKED -> "Android blocked the update"
        PackageInstaller.STATUS_FAILURE_STORAGE -> "There isn't enough space on the tablet for the update"
        else -> "Android couldn't install the update ($status)"
    }

    companion object {
        const val RESULT = "io.github.greeeny101.musicplayer.UPDATE_RESULT"
    }
}
