package io.github.greeeny101.musicplayer.data

import android.content.Context
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** The installed app's version, e.g. "0.8.3-beta" (versionName in app/build.gradle.kts). */
fun appVersion(context: Context): String? =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()

/**
 * The app's few internet requests (the online year lookup, cover pictures and YouTube). Every request names the app
 * and the owner's GitHub page, as MusicBrainz asks; nothing else about the owner is sent (decided 2026-12-18).
 */
class Http(context: Context) {

    val userAgent: String = "MusicPlayer/${appVersion(context) ?: "0"} (https://github.com/greeeny101)"

    /** A refusal. [body] is the server's explanation (e.g. Google's error reason), at most a few KB. */
    class HttpError(val code: Int, val body: String = "") : IOException("HTTP $code")

    /** The body as text; [HttpError] for a refusal, other IOExceptions when offline. */
    fun getText(url: String, accept: String = "application/json"): String =
        open(url, accept).use { it.bufferedReader().readText() }

    /** The body as bytes, at most [maxBytes] (e.g. a YouTube picture, kept in memory only). */
    fun getBytes(url: String, maxBytes: Int = 1024 * 1024): ByteArray =
        open(url, "image/*").use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                if (out.size() > maxBytes) throw IOException("Too large")
            }
            out.toByteArray()
        }

    /** Saves the body to [target] (via a temporary file, so a half download is never used). */
    fun download(url: String, target: File, maxBytes: Long = 5L * 1024 * 1024) {
        val part = File(target.parentFile, target.name + ".part")
        open(url, "image/*").use { input ->
            part.outputStream().use { out ->
                val buffer = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) throw IOException("Too large")
                    out.write(buffer, 0, n)
                }
            }
        }
        if (!part.renameTo(target)) throw IOException("Couldn't save")
    }

    private fun open(url: String, accept: String): java.io.InputStream {
        var address = URL(url)
        // Cover pictures are redirected to another server; follow up to a few hops (https only).
        repeat(5) {
            val c = address.openConnection() as HttpURLConnection
            c.connectTimeout = 15_000
            c.readTimeout = 20_000
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", userAgent)
            c.setRequestProperty("Accept", accept)
            val code = c.responseCode
            if (code in 300..399) {
                val next = c.getHeaderField("Location")
                c.disconnect()
                address = URL(address, next ?: throw HttpError(code))
                if (address.protocol != "https") throw HttpError(code)
                return@repeat
            }
            if (code !in 200..299) {
                val body = runCatching { c.errorStream?.use { it.readBytes(MAX_ERROR_BYTES) } }.getOrNull().orEmpty()
                c.disconnect()
                throw HttpError(code, body)
            }
            return c.inputStream
        }
        throw IOException("Too many redirects")
    }

    private fun java.io.InputStream.readBytes(max: Int): String {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (out.size() < max) {
            val n = read(buffer)
            if (n < 0) break
            out.write(buffer, 0, minOf(n, max - out.size()))
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private companion object {
        const val MAX_ERROR_BYTES = 8 * 1024
    }
}
