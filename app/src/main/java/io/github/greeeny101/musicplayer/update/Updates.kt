package io.github.greeeny101.musicplayer.update

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import io.github.greeeny101.musicplayer.update.UpdateStatus.Working
import io.github.greeeny101.musicplayer.update.UpdateStore.Companion.longOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.ZoneId

/**
 * Keeps MusicPlayer up to date over the internet (decided 2026-12-27): looks for a new version a minute after the app
 * opens and every 6 hours, downloads it straight away, and installs it by itself in the quiet hours ([UpdateRules]),
 * or when staff tap Update now.
 */
class Updates(
    private val context: Context,
    private val updater: Updater,
    private val scope: CoroutineScope,
    private val playing: () -> Boolean,
    /** Something is going on that mustn't be cut off, in words for staff; null when nothing is. */
    private val busyWith: () -> String?,
    /** Saves where the music is and copies the saved data aside. */
    private val prepare: suspend () -> Unit,
) {
    private val store = updater.store
    private val power = context.getSystemService(PowerManager::class.java)
    private val lock = Mutex()

    /** The loop and the alarm may both try at the same moment: only one of them installs. */
    private val quiet = Mutex()
    private var touchedAt = SystemClock.elapsedRealtime()

    /** The app was on screen a moment ago, so it's opened again after an update. */
    var onScreen = false

    private val _status = MutableStateFlow(UpdateStatus(installed = updater.installedName))
    val status: StateFlow<UpdateStatus> = _status.asStateFlow()

    /** Somebody is using the app. */
    fun touched() {
        touchedAt = SystemClock.elapsedRealtime()
    }

    fun start() {
        scope.launch {
            withContext(Dispatchers.IO) { updater.noteInstalled() }
            refresh()
            installAtStart()
            launch { UpdateEvents.changed.collect { working(null) } }
            var untilCheck = 0
            var wasCutOff = false
            while (true) {
                delay(60_000)
                if (playing()) withContext(Dispatchers.IO) { store.edit { put(UpdateStore.PLAYED_AT, System.currentTimeMillis()) } }
                untilCheck--
                val cutOff = !UpdateRules.hasInternet(power.isInteractive, onScreen, playing())
                // Something that went wrong in the dark is looked at again as soon as somebody is back.
                if (wasCutOff && !cutOff && status.value.problem != null) untilCheck = -1
                wasCutOff = cutOff
                if (untilCheck < 0 && !cutOff) {
                    check()
                    // What went wrong is often gone soon, e.g. the Wi-Fi was off.
                    untilCheck = if (status.value.problem == null) CHECK_EVERY_MINUTES else RETRY_MINUTES
                }
                installIfQuiet()
                refresh()
            }
        }
    }

    /** Check now: what to tell staff. */
    suspend fun checkNow(): String {
        check()
        val now = status.value
        return now.problem ?: if (now.ready != null) "${now.ready.versionName} is ready" else "MusicPlayer is up to date"
    }

    private suspend fun check() = lock.withLock {
        working(Working.CHECKING)
        try {
            withContext(Dispatchers.IO) {
                val info = updater.newest()
                val ready = UpdateStore.infoFrom(store.read().optJSONObject(UpdateStore.READY))
                if (info != ready) updater.forgetReady()
                if (info != null) {
                    if (!updater.fileOf(info).exists()) _status.value = _status.value.copy(working = Working.DOWNLOADING)
                    updater.download(info)
                    if (info != ready) {
                        Log.i(Updater.TAG, "${info.versionName} (${info.versionCode}) is ready")
                        store.edit {
                            put(UpdateStore.READY, UpdateStore.toJson(info))
                            put(UpdateStore.READY_AT, System.currentTimeMillis())
                        }
                    }
                }
                store.edit {
                    put(UpdateStore.CHECKED_AT, System.currentTimeMillis())
                    remove(UpdateStore.PROBLEM)
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            failed(e)
        }
        working(null)
    }

    /** The minute-by-minute loop stands still while the tablet sleeps, so an alarm does its work. */
    suspend fun whileDark() {
        val checkedAt = withContext(Dispatchers.IO) { store.read() }.longOrNull(UpdateStore.CHECKED_AT)
        if (UpdateRules.longAgo(checkedAt, System.currentTimeMillis(), CHECK_EVERY_MINUTES * 60_000L)) check()
        installIfQuiet()
    }

    /** Before the music starts, so staff only wait a few seconds more for the app to open. */
    private suspend fun installAtStart() {
        val info = status.value.ready ?: return
        // The app can only open itself again if it was open; it's on screen a moment after its start.
        withTimeoutOrNull(OPENING_MS) { while (!onScreen) delay(100) } ?: return
        val now = System.currentTimeMillis()
        val tried = withContext(Dispatchers.IO) { store.read() }.longOrNull(UpdateStore.TRIED_AT)
        if (!UpdateRules.mayInstallAtStart(now, playing(), SystemClock.elapsedRealtime(), tried)) return
        if (busyWith() != null || !context.packageManager.canRequestPackageInstalls()) return
        Log.i(Updater.TAG, "Just turned on: ${info.versionName} goes on now")
        withContext(Dispatchers.IO) { store.edit { put(UpdateStore.TRIED_AT, now) } }
        install(info, byHand = false)
    }

    private suspend fun installIfQuiet() = quiet.withLock { installIfQuietNow() }

    private suspend fun installIfQuietNow() {
        val now = System.currentTimeMillis()
        val state = withContext(Dispatchers.IO) { store.read() }
        val info = UpdateStore.infoFrom(state.optJSONObject(UpdateStore.READY)) ?: return
        val quiet = UpdateRules.mayInstall(
            now,
            ZoneId.systemDefault(),
            playing(),
            state.longOrNull(UpdateStore.PLAYED_AT),
            SystemClock.elapsedRealtime() - touchedAt,
            state.longOrNull(UpdateStore.TRIED_AT),
        )
        // Without Android's permission it would only put up a question nobody is there to answer.
        if (!quiet || busyWith() != null || !context.packageManager.canRequestPackageInstalls()) return
        withContext(Dispatchers.IO) { store.edit { put(UpdateStore.TRIED_AT, now) } }
        install(info, byHand = false)
    }

    /** Update now: what to tell staff if it can't start; null when Android has it (the app then closes by itself). */
    suspend fun updateNow(): String? {
        val info = status.value.ready ?: return "There's no new version waiting"
        busyWith()?.let { return "$it. Update when that's done" }
        install(info, byHand = true)
        return status.value.problem
    }

    private suspend fun install(info: UpdateInfo, byHand: Boolean) = lock.withLock {
        working(Working.INSTALLING)
        try {
            prepare()
            withContext(Dispatchers.IO) {
                store.edit { remove(UpdateStore.PROBLEM) }
                updater.install(info, byHand, reopen = onScreen)
            }
            refresh()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            failed(e)
            working(null)
        }
    }

    /** What was changed in Android's settings, or by the receiver. */
    suspend fun refresh() {
        val state = withContext(Dispatchers.IO) { store.read() }
        val ready = UpdateStore.infoFrom(state.optJSONObject(UpdateStore.READY))
        val last = state.optJSONObject(UpdateStore.LAST_UPDATE)
        val needsTap = state.optBoolean(UpdateStore.NEEDS_TAP)
        _status.value = _status.value.copy(
            ready = ready,
            showSign = ready != null && UpdateRules.signDue(state.longOrNull(UpdateStore.READY_AT), needsTap, System.currentTimeMillis()),
            checkedAt = state.longOrNull(UpdateStore.CHECKED_AT),
            problem = state.optString(UpdateStore.PROBLEM).ifEmpty { null },
            updatedAt = last?.takeIf { it.optString("to_name") == updater.installedName }?.optLong("at"),
            mayInstall = context.packageManager.canRequestPackageInstalls(),
            mayReopen = Settings.canDrawOverlays(context),
        )
    }

    private suspend fun working(what: Working?) {
        _status.value = _status.value.copy(working = what)
        if (what == null) refresh()
    }

    private suspend fun failed(e: Exception) {
        Log.w(Updater.TAG, "Update: ${e.javaClass.simpleName}")
        withContext(Dispatchers.IO) {
            store.edit {
                remove(UpdateStore.INSTALLING)
                put(UpdateStore.PROBLEM, Updater.problemText(e))
            }
        }
    }

    private companion object {
        const val CHECK_EVERY_MINUTES = 6 * 60
        const val RETRY_MINUTES = 30
        const val OPENING_MS = 15_000L
    }
}
