package io.github.greeeny101.musicplayer.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.pm.PackageInfoCompat
import io.github.greeeny101.musicplayer.BuildConfig
import io.github.greeeny101.musicplayer.data.Http
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Fetches, checks and installs new versions of MusicPlayer from its public GitHub page. Everything here waits for its
 * answer, so call it off the main thread. Shared by [Updates] and the rescue screen: it must not need the database, the
 * player or DataStore.
 */
class Updater(private val context: Context, private val http: Http, val store: UpdateStore) {

    /** Why an update can't go on, in words for staff. */
    class Refused(message: String) : Exception(message)

    private val installed: PackageInfo = packageInfo()
    val installedCode: Int = PackageInfoCompat.getLongVersionCode(installed).toInt()
    val installedName: String = installed.versionName.orEmpty()

    /** Asks GitHub which version is newest: null when this tablet has it. Throws IOException when there's no answer. */
    fun newest(): UpdateInfo? {
        store.folder.mkdirs()
        val file = File(store.folder, "newest.json")
        try {
            val answer = http.fetch("${BuildConfig.UPDATE_PAGE}/releases/latest/download/update.json", file, emptyMap(), MAX_INFO_BYTES)
            if (answer.code == 404) return null // nothing published yet
            if (answer.code != 200) throw Http.HttpError(answer.code)
            val info = try {
                UpdateStore.infoFrom(JSONObject(file.readText()))
            } catch (_: JSONException) {
                null
            } ?: throw Refused("The newest version's description on GitHub couldn't be read")
            return info.takeIf { it.versionCode > installedCode }
        } finally {
            file.delete()
        }
    }

    fun fileOf(info: UpdateInfo) = File(store.folder, "${info.versionCode}.apk")

    /** Downloads [info]'s app file, unless it's there already, and checks it. */
    fun download(info: UpdateInfo): File {
        val file = fileOf(info)
        if (!file.exists() || file.length() != info.size) {
            clearFiles()
            val answer = http.fetch("${BuildConfig.UPDATE_PAGE}/releases/download/${info.tag}/${info.apk}", file, emptyMap(), UpdateInfo.MAX_APK_BYTES)
            if (answer.code != 200) throw Http.HttpError(answer.code)
        }
        try {
            verify(file, info)
        } catch (e: Refused) {
            file.delete()
            throw e
        }
        return file
    }

    fun clearFiles() {
        store.folder.listFiles { f -> f.name.endsWith(".apk") || f.name.endsWith(".part") }?.forEach { it.delete() }
    }

    /** Android checks the signature again itself; checking first means a wrong file is never offered to anybody. */
    private fun verify(file: File, info: UpdateInfo) {
        if (file.length() != info.size || sha256(file) != info.sha256) throw Refused("The new version arrived damaged. The tablet fetches it again")
        val inside = context.packageManager.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES)
            ?: throw Refused("The new version's file isn't an app Android can read")
        if (inside.packageName != context.packageName) throw Refused("The new version's file is another app")
        val code = PackageInfoCompat.getLongVersionCode(inside)
        if (code != info.versionCode.toLong() || code <= installedCode) throw Refused("The new version's file has the wrong version number")
        val signers = signersOf(inside)
        if (signers.isNotEmpty() && signers != signersOf(installed)) throw Refused("The new version isn't signed with MusicPlayer's key")
    }

    /**
     * Hands [info] to Android, which closes this app while it installs. What came of it goes to [UpdateReceiver].
     * [byHand]: somebody is there to answer if Android asks. [reopen]: open the app again afterwards.
     */
    fun install(info: UpdateInfo, byHand: Boolean, reopen: Boolean) {
        val file = fileOf(info)
        verify(file, info)
        store.edit {
            put(
                UpdateStore.INSTALLING,
                JSONObject().put("from", installedCode).put("to", info.versionCode).put("from_name", installedName)
                    .put("at", System.currentTimeMillis()).put("by_hand", byHand),
            )
            put(UpdateStore.REOPEN, reopen)
        }
        val installer = context.packageManager.packageInstaller
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(info.size)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, info.size).use { out ->
                file.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val result = Intent(context, UpdateReceiver::class.java).setAction(UpdateReceiver.RESULT)
            // Android adds the outcome to it, so it has to be changeable; it can only go to our own receiver.
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
            session.commit(PendingIntent.getBroadcast(context, id, result, flags).intentSender)
        }
        Log.i(TAG, "Installing ${info.versionName} (${info.versionCode}) over $installedName ($installedCode)")
    }

    /** After a start: if this is the version that was being installed, notes that it worked. */
    fun noteInstalled() {
        val state = store.read()
        val installing = state.optJSONObject(UpdateStore.INSTALLING)
        if (installing != null && installing.optInt("to") == installedCode) {
            Log.i(TAG, "Updated from ${installing.optString("from_name")} to $installedName")
            store.edit {
                put(
                    UpdateStore.LAST_UPDATE,
                    JSONObject().put("from_name", installing.optString("from_name")).put("to_name", installedName)
                        .put("at", System.currentTimeMillis()).put("by_hand", installing.optBoolean("by_hand")),
                )
                remove(UpdateStore.INSTALLING)
                remove(UpdateStore.PROBLEM)
            }
        }
        val ready = UpdateStore.infoFrom(state.optJSONObject(UpdateStore.READY))
        if (ready != null && ready.versionCode <= installedCode) forgetReady()
    }

    fun forgetReady() {
        store.edit { listOf(UpdateStore.READY, UpdateStore.READY_AT, UpdateStore.TRIED_AT, UpdateStore.NEEDS_TAP).forEach(::remove) }
        clearFiles()
    }

    private fun packageInfo(): PackageInfo =
        context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)

    private fun signersOf(info: PackageInfo): Set<String> =
        info.signingInfo?.apkContentsSigners.orEmpty().mapTo(HashSet()) { it.toCharsString() }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val TAG = "Updater"
        private const val MAX_INFO_BYTES = 256 * 1024L

        /** What [e] means for staff. */
        fun problemText(e: Exception): String = when (e) {
            is Refused -> e.message.orEmpty()
            is Http.HttpError -> "GitHub couldn't give the new version just now (${e.code})"
            is IOException -> "GitHub couldn't be reached for a new version. The tablet tries again by itself"
            else -> "The update didn't work (${e.javaClass.simpleName})"
        }
    }
}
