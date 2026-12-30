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
 * The app's few internet requests (the online year lookup, cover pictures, YouTube, and the song list on GitHub). Every
 * request names the app and the owner's GitHub page, as MusicBrainz asks; nothing else about the owner is sent
 * (decided 2026-12-18).
 */
class Http(context: Context) {

    val userAgent: String = "MusicPlayer/${appVersion(context) ?: "0"} (https://github.com/greeeny101)"

    /** A refusal. [body] is the server's explanation (e.g. Google's error reason), at most a few KB. */
    class HttpError(val code: Int, val body: String = "") : IOException("HTTP $code")

    /** The body as text; [HttpError] for a refusal, other IOExceptions when offline. [headers]: as in [fetch]. */
    fun getText(url: String, accept: String = "application/json", headers: Map<String, String> = emptyMap()): String =
        open(url, accept, headers).use { it.bufferedReader().readText() }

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
    fun download(url: String, target: File, maxBytes: Long = 5L * 1024 * 1024) = save(open(url, "image/*"), target, maxBytes)

    /** What a server answered to [fetch]; refusals and "304 Not Modified" are answers too. */
    class Answer(val code: Int, private val headers: Map<String, String>) {
        fun header(name: String): String? = headers[name.lowercase()]

        /** Refused for asking too often, as GitHub says it: that passes by itself. */
        val tooMany: Boolean get() = header("x-ratelimit-remaining") == "0" || header("retry-after") != null
    }

    /**
     * Asks for [url] with [headers] of its own (e.g. a key, or the last `ETag`) and saves the body to [target] when
     * the answer is 200. Throws IOException when there's no answer.
     */
    fun fetch(url: String, target: File, headers: Map<String, String>, maxBytes: Long): Answer {
        val c = connect(url, headers)
        try {
            val code = c.responseCode
            if (code == 200) save(c.inputStream, target, maxBytes)
            return answer(code, c)
        } finally {
            c.disconnect()
        }
    }

    /**
     * Saves [url]'s body, [size] bytes, to [part], carrying on from what's already in it. The answer is 200 or 206 when bytes
     * came; [part] keeps what arrived when the connection breaks (IOException), for the next try.
     */
    fun resume(url: String, part: File, headers: Map<String, String>, size: Long): Answer {
        if (part.length() >= size) part.delete()
        val have = part.length()
        // Not squeezed: the places in the file have to be the file's own.
        val range = if (have > 0) mapOf("Range" to "bytes=$have-") else emptyMap()
        val c = connect(url, headers + range + ("Accept-Encoding" to "identity"))
        try {
            val answer = answer(c.responseCode, c)
            if (answer.code != 200 && answer.code != 206) return answer
            val carriesOn = answer.code == 206 && answer.header("content-range")?.startsWith("bytes $have-") == true
            if (answer.code == 206 && !carriesOn) {
                part.delete()
                throw IOException("Another part than asked for")
            }
            var total = if (carriesOn) have else 0L
            java.io.FileOutputStream(part, carriesOn).use { out ->
                c.inputStream.use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > size) throw IOException("Too large")
                        out.write(buffer, 0, n)
                    }
                }
            }
            if (total < size) throw IOException("Cut off")
            return answer
        } finally {
            c.disconnect()
        }
    }

    /** Sends [json] to [url] ([method]: PUT or DELETE), with [headers] as in [fetch]. Only what the answer was matters. */
    fun send(method: String, url: String, json: ByteArray, headers: Map<String, String>): Answer =
        send(method, url, json, "application/json; charset=utf-8", headers)

    /** Sends [form] (already coded, "name=value") to [url] as a web page's form would. */
    fun postForm(url: String, form: String): Answer =
        send("POST", url, form.toByteArray(), "application/x-www-form-urlencoded", emptyMap())

    private fun send(method: String, url: String, body: ByteArray, type: String, headers: Map<String, String>): Answer {
        val c = connect(url, headers + ("Content-Type" to type), method, body)
        try {
            return answer(c.responseCode, c)
        } finally {
            c.disconnect()
        }
    }

    private fun answer(code: Int, c: HttpURLConnection): Answer {
        // The first "header" is the status line, which has no name.
        val got = c.headerFields.entries.filter { (name, values) -> name != null && values.isNotEmpty() }
        return Answer(code, got.associate { (name, values) -> name.lowercase() to values.last() })
    }

    private fun save(body: java.io.InputStream, target: File, maxBytes: Long) {
        val part = File(target.parentFile, target.name + ".part")
        body.use { input ->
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

    private fun open(url: String, accept: String, headers: Map<String, String> = emptyMap()): java.io.InputStream {
        val c = connect(url, headers + ("Accept" to accept))
        val code = c.responseCode
        if (code !in 200..299) {
            val body = runCatching { c.errorStream?.use { it.readBytes(MAX_ERROR_BYTES) } }.getOrNull().orEmpty()
            c.disconnect()
            throw HttpError(code, body)
        }
        return c.inputStream
    }

    /** The connection that answered [url], whatever it answered, after any redirects. [body] only goes to [url]'s server. */
    private fun connect(url: String, headers: Map<String, String>, method: String = "GET", body: ByteArray? = null): HttpURLConnection {
        val first = URL(url)
        var address = first
        // Cover pictures are redirected to another server; follow up to a few hops (https only).
        repeat(5) {
            val c = address.openConnection() as HttpURLConnection
            c.connectTimeout = 15_000
            c.readTimeout = 20_000
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", userAgent)
            // A key is only for the server it was meant for.
            for ((name, value) in headers) if (name != "Authorization" || address.host == first.host) c.setRequestProperty(name, value)
            c.requestMethod = method
            if (body != null) {
                c.doOutput = true
                c.setFixedLengthStreamingMode(body.size)
                c.outputStream.use { it.write(body) }
            }
            val code = c.responseCode
            if (code !in REDIRECTS) return c
            val next = c.getHeaderField("Location")
            c.disconnect()
            address = URL(address, next ?: throw HttpError(code))
            if (address.protocol != "https" || (body != null && address.host != first.host)) throw HttpError(code)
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
        val REDIRECTS = setOf(301, 302, 303, 307, 308)
    }
}
