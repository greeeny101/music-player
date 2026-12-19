package io.github.greeeny101.musicplayer.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.security.MessageDigest
import java.util.Collections

/**
 * Cover pictures from the owner's song list, for songs with no picture in the file (decided 2026-12-18).
 * Each is downloaded once and kept in the app's own storage, so it works offline afterwards.
 */
class CoverStore(context: Context, private val http: Http) {

    private val folder = File(context.filesDir, "covers")
    private val lock = Mutex()

    /** Links that failed this session, so a missing picture isn't asked for on every scroll. */
    private val failed: MutableSet<String> = Collections.synchronizedSet(HashSet())

    /** The saved picture for [url], downloading it first if needed; null if it can't be had. Call off the main thread. */
    suspend fun file(url: String): File? {
        val target = File(folder, name(url))
        if (target.exists()) return target
        if (url in failed) return null
        return lock.withLock {
            if (target.exists()) return@withLock target
            try {
                folder.mkdirs()
                http.download(url, target)
                target
            } catch (e: Exception) {
                Log.w("CoverStore", "Couldn't download a cover: $e")
                failed += url
                null
            }
        }
    }

    private fun name(url: String): String =
        MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) } + ".img"
}
