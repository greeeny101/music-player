package io.github.greeeny101.musicplayer.downloads

import io.github.greeeny101.musicplayer.data.Http
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * The companion's songs, seen from outside: its list of copies and the copies themselves, nothing else. [key] is this
 * tablet's own and is never shown or logged, so [toString] leaves it out.
 */
class SongServer(val url: String, val key: String) {

    private val headers = mapOf("Authorization" to "Bearer $key")

    fun manifest(http: Http, target: File): Http.Answer =
        http.fetch("$url/api/sync/manifest/", target, headers + ("Accept" to "application/json"), MAX_LIST_BYTES)

    /** Into [part], carrying on where it stopped. */
    fun download(http: Http, copy: SongDownloadPlan.Copy, part: File): Http.Answer =
        http.resume("$url/api/sync/files/${copy.id}", part, headers, copy.size)

    override fun toString(): String = "SongServer"

    companion object {
        private const val MAX_LIST_BYTES = 20L * 1024 * 1024
        private val KEY = Regex("[A-Za-z0-9_-]{16,200}")

        /**
         * Reads `{"format": 1, "url": "https://…", "key": "cmp_…"}`; null when it isn't that. Strict about the key:
         * Android's error for an odd character in a request would quote it. Plain http only in debug builds.
         */
        fun read(text: String, debug: Boolean): SongServer? = try {
            val json = JSONObject(text)
            of(json.getString("url").trim(), json.getString("key").trim(), debug).takeIf { json.optInt("format") == 1 }
        } catch (_: JSONException) {
            null
        }

        fun of(url: String, key: String, debug: Boolean): SongServer? {
            val safe = url.startsWith("https://") || (debug && url.startsWith("http://"))
            val plain = '?' !in url && '#' !in url && '@' !in url && url.none { it.isWhitespace() }
            return if (safe && plain && KEY.matches(key)) SongServer(url.trimEnd('/'), key) else null
        }

        /** Throws [IOException] when it isn't the companion's list. */
        fun readManifest(text: String): SongDownloadPlan.Manifest = try {
            val json = JSONObject(text)
            val files = json.getJSONArray("files")
            val replaced = json.optJSONArray("replaced")
            SongDownloadPlan.Manifest(
                files = List(files.length()) { i ->
                    val f = files.getJSONObject(i)
                    val own = f.optJSONArray("tablet_files")
                    SongDownloadPlan.Copy(
                        id = f.getLong("id"),
                        path = f.getString("path"),
                        size = f.getLong("size"),
                        sha256 = f.optString("sha256").lowercase(),
                        updated = f.optLong("updated"),
                        tabletFiles = if (own == null) emptyList() else List(own.length()) { own.getString(it) },
                    )
                },
                replaced = if (replaced == null) emptyList() else List(replaced.length()) { i ->
                    val r = replaced.getJSONObject(i)
                    SongDownloadPlan.Replaced(r.getString("path"), r.getString("by"))
                },
            )
        } catch (e: JSONException) {
            throw IOException("Not a list of songs", e)
        }
    }
}
