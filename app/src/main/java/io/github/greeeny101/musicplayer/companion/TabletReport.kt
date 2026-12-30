package io.github.greeeny101.musicplayer.companion

import android.content.Context
import android.os.Build
import android.util.Log
import io.github.greeeny101.musicplayer.data.Http
import io.github.greeeny101.musicplayer.data.appVersion
import io.github.greeeny101.musicplayer.update.StartGuard
import io.github.greeeny101.musicplayer.update.UpdateStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.Instant

/**
 * Tells the owner's private repository how this tablet is doing (decided 2026-12-27): its version, how the last update
 * went, the last crash and how songs over the internet stand, in `reports/<tablet name>.json`, replaced each time. No playlists, no songs, no messages
 * from the errors. [SongListUpdates] says when, and with which key.
 */
class TabletReport(private val context: Context, private val http: Http, private val tabletName: suspend () -> String, private val songs: () -> JSONObject? = { null }) {
    private val store = UpdateStore(context)

    /** There's something the last report didn't say: another version, an update or a crash. */
    suspend fun hasNews(): Boolean = withContext(Dispatchers.IO) { store.read().optString(UpdateStore.REPORT_SAID) != content().toString() }

    /** Whether it arrived. */
    suspend fun send(key: CompanionKey): Boolean {
        val path = "reports/${InboxPlaylist.folderName(tabletName())}.json"
        return withContext(Dispatchers.IO) { send(key, path) }
    }

    private fun send(key: CompanionKey, path: String): Boolean {
        val said = content()
        val body = JSONObject(said.toString()).put("sent_at", Instant.now().toString()).toString(2).toByteArray()
        val arrived = try {
            val sha = shaOf(key, path)
            val request = InboxPlaylist.putBody("Report from ${path.substringAfter('/').removeSuffix(".json")}", body, key.branch, sha)
            val answer = http.send("PUT", key.saveUrl(path), request, key.headers("application/vnd.github+json"))
            Log.i(TAG, "GitHub answered ${answer.code} to the report")
            answer.code in 200..299
        } catch (e: IOException) {
            Log.i(TAG, "The report couldn't be sent (${e.javaClass.simpleName})")
            false
        }
        if (arrived) {
            store.edit {
                put(UpdateStore.REPORT_SAID, said.toString())
                put(UpdateStore.REPORT_PATH, path)
            }
        }
        return arrived
    }

    /** Git's id for the report that's there now, which GitHub wants before it's replaced. */
    private fun shaOf(key: CompanionKey, path: String): String? {
        val file = File.createTempFile("report", ".json", context.cacheDir)
        try {
            val answer = http.fetch(key.fileUrl(path), file, key.headers("application/vnd.github.object+json"), 1024 * 1024L)
            return if (answer.code == 200) JSONObject(file.readText()).getString("sha") else null
        } catch (e: JSONException) {
            throw IOException(e)
        } finally {
            file.delete()
        }
    }

    private fun content(): JSONObject {
        val state = store.read()
        val guard = StartGuard(context)
        fun time(at: Long) = Instant.ofEpochMilli(at).toString()
        return JSONObject()
            .put("format", 1)
            .put("version", appVersion(context))
            .put("android", Build.VERSION.RELEASE)
            .put("may_install", context.packageManager.canRequestPackageInstalls())
            .put("starts_failed", guard.failures)
            .putOpt("waiting", state.optJSONObject(UpdateStore.READY)?.optString("versionName"))
            .putOpt("problem", state.optString(UpdateStore.PROBLEM).ifEmpty { null })
            .putOpt(
                "last_update",
                state.optJSONObject(UpdateStore.LAST_UPDATE)?.let {
                    JSONObject().put("from", it.optString("from_name")).put("to", it.optString("to_name"))
                        .put("at", time(it.optLong("at"))).put("by_hand", it.optBoolean("by_hand"))
                },
            )
            .putOpt("songs", songs())
            .putOpt("last_crash", guard.lastCrash()?.let { JSONObject(it.toString()).put("at", time(it.optLong("at"))) })
    }

    companion object {
        private const val TAG = "TabletReport"

        /** From the rescue screen: the app itself can't start, so it goes where the last report went. */
        fun sendFromRescue(context: Context) {
            val path = UpdateStore(context).read().optString(UpdateStore.REPORT_PATH).ifEmpty { return }
            val key = runBlocking { SongListUpdates.savedKey(context) } ?: return
            TabletReport(context, Http(context), { "" }).send(key, path)
        }
    }
}
