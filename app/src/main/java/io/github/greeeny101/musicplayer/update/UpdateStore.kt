package io.github.greeeny101.musicplayer.update

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * What the updater remembers, in one small file. A plain file rather than DataStore, so the rescue screen can use it
 * when the rest of the app won't start.
 */
class UpdateStore(context: Context) {
    val folder = File(context.filesDir, "update")
    private val file = AtomicFile(File(folder, "state.json"))

    fun read(): JSONObject = synchronized(LOCK) {
        try {
            JSONObject(file.readFully().decodeToString())
        } catch (_: IOException) {
            JSONObject()
        } catch (_: JSONException) {
            JSONObject()
        }
    }

    fun edit(change: JSONObject.() -> Unit) {
        synchronized(LOCK) {
            val state = read().apply(change)
            folder.mkdirs()
            val out = file.startWrite()
            try {
                out.write(state.toString().toByteArray())
                file.finishWrite(out)
            } catch (e: IOException) {
                file.failWrite(out)
                throw e
            }
        }
    }

    companion object {
        private val LOCK = Any()

        /** When music was last playing. */
        const val PLAYED_AT = "played_at"
        const val CHECKED_AT = "checked_at"

        /** The version downloaded and waiting, and since when. */
        const val READY = "ready"
        const val READY_AT = "ready_at"

        /** When it was last tried by itself. */
        const val TRIED_AT = "tried_at"

        /** Android wants somebody to tap Install. */
        const val NEEDS_TAP = "needs_tap"
        const val PROBLEM = "problem"

        /** The update being installed: `from`, `to` (version codes), `from_name`, `at`, `by_hand`. */
        const val INSTALLING = "installing"

        /** Open the app again once the new version is on. Apart from the rest: the new version's start clears that, maybe first. */
        const val REOPEN = "reopen"

        /** The last update that worked: `from_name`, `to_name`, `at`, `by_hand`. */
        const val LAST_UPDATE = "last_update"

        /** Where the last report went, for the rescue screen; and what it said. */
        const val REPORT_PATH = "report_path"
        const val REPORT_SAID = "report_said"

        fun JSONObject.longOrNull(name: String): Long? = if (has(name)) optLong(name) else null

        /** Null when it isn't a usable description of a version. */
        fun infoFrom(json: JSONObject?): UpdateInfo? {
            json ?: return null
            val notes = json.optJSONArray("notes") ?: JSONArray()
            return UpdateInfo(
                versionCode = json.optInt("versionCode"),
                versionName = json.optString("versionName"),
                tag = json.optString("tag"),
                apk = json.optString("apk"),
                size = json.optLong("size"),
                sha256 = json.optString("sha256").lowercase(),
                notes = (0 until notes.length()).map { notes.optString(it).trim() }.filter { it.isNotEmpty() },
            ).takeIf { it.isUsable }
        }

        fun toJson(info: UpdateInfo): JSONObject = JSONObject()
            .put("versionCode", info.versionCode)
            .put("versionName", info.versionName)
            .put("tag", info.tag)
            .put("apk", info.apk)
            .put("size", info.size)
            .put("sha256", info.sha256)
            .put("notes", JSONArray(info.notes))
    }
}
