package io.github.greeeny101.musicplayer.update

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import androidx.core.content.pm.PackageInfoCompat
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Notices when this version can't start: after [MAX_FAILURES] crashes in a row, each within [SETTLED_MS] of starting,
 * the app opens [RescueActivity] instead of itself. Plain files only, and nothing here may throw.
 */
class StartGuard(private val context: Context) {
    private val folder = File(context.filesDir, "start")

    /** "<version code> <crashes in a row>" */
    private val failuresFile = File(folder, "failures")

    /** There while a start hasn't settled yet: holds when it began. */
    private val startingFile = File(folder, "starting")
    private val crashFile = File(folder, "crash.json")

    private val version by lazy { context.packageManager.getPackageInfo(context.packageName, 0) }
    private val code by lazy { PackageInfoCompat.getLongVersionCode(version) }

    /** Crashes in a row at the start of this version; another version's don't count. */
    var failures: Int
        get() = read(failuresFile)?.split(' ')?.takeIf { it.size == 2 && it[0] == code.toString() }?.get(1)?.toIntOrNull() ?: 0
        set(value) = write(failuresFile, "$code $value")

    /** Call first of all when the app starts. True: this version can't start, so nothing else may be started. */
    fun begin(): Boolean {
        folder.mkdirs()
        countQuietDeath()
        if (failures >= MAX_FAILURES) return true
        val before = Thread.getDefaultUncaughtExceptionHandler()
        var settled = false
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            noteCrash(CrashText.of(error), atStart = !settled)
            before?.uncaughtException(thread, error)
        }
        write(startingFile, System.currentTimeMillis().toString())
        Handler(Looper.getMainLooper()).postDelayed({
            settled = true
            failures = 0
            startingFile.delete()
        }, SETTLED_MS)
        return false
    }

    /** One more go at starting normally. */
    fun allowOneMore() {
        failures = MAX_FAILURES - 1
    }

    /** The last crash: `at`, `version`, `at_start`, `trace`. */
    fun lastCrash(): JSONObject? = try {
        read(crashFile)?.let(::JSONObject)
    } catch (_: JSONException) {
        null
    }

    private fun noteCrash(trace: String, atStart: Boolean) {
        runCatching {
            if (atStart) failures += 1
            startingFile.delete()
            val crash = JSONObject().put("at", System.currentTimeMillis()).put("version", version.versionName).put("at_start", atStart).put("trace", trace)
            write(crashFile, crash.toString())
        }
    }

    /** A start that ended without an error the app could catch: a crash in native code, or not answering. */
    private fun countQuietDeath() {
        val began = read(startingFile)?.toLongOrNull() ?: return
        startingFile.delete()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        runCatching {
            val died = context.getSystemService(ActivityManager::class.java)
                .getHistoricalProcessExitReasons(context.packageName, 0, 5)
                .firstOrNull { it.processName == context.packageName } ?: return
            if (died.timestamp < began) return
            val what = when (died.reason) {
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "Crashed in native code"
                ApplicationExitInfo.REASON_ANR -> "Stopped answering"
                ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "Couldn't be started by Android"
                else -> return
            }
            noteCrash("$what (${died.reason})", atStart = true)
        }
    }

    private fun read(file: File): String? = try {
        file.readText().ifEmpty { null }
    } catch (_: IOException) {
        null
    }

    private fun write(file: File, text: String) {
        try {
            folder.mkdirs()
            file.writeText(text)
        } catch (e: IOException) {
            Log.w("StartGuard", "Couldn't save ${file.name}")
        }
    }

    companion object {
        const val MAX_FAILURES = 2

        /** Longer than the first daily checks take to begin (60 s after the start), which could be what crashes. */
        const val SETTLED_MS = 90_000L

        /** Stops the app's main process, from the rescue screen's own. */
        fun stopApp(context: Context) {
            context.getSystemService(ActivityManager::class.java).runningAppProcesses.orEmpty()
                .filter { it.processName == context.packageName && it.pid != Process.myPid() }
                .forEach { Process.killProcess(it.pid) }
        }
    }
}
