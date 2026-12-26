package io.github.greeeny101.musicplayer.companion

import org.json.JSONException
import org.json.JSONObject
import java.net.URLEncoder
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/**
 * The key to the owner's private GitHub repository, where the companion app publishes the song list (step 9c). It
 * reaches the tablet by cable, as a small file the companion's `tools/tablet_key.py` writes (decided 2026-12-22).
 * [token] is never shown or logged, so [toString] leaves it out.
 */
class CompanionKey(
    /** "owner/name". */
    val repo: String,
    val branch: String,
    val token: String,
    /** GitHub's address; another one only in debug builds, to test against a stand-in. */
    val api: String = GITHUB,
) {
    /** Strict about [token]: Android's error for an odd character in a request would quote the whole key. */
    val isUsable: Boolean get() = REPO.matches(repo) && branch.isNotBlank() && TOKEN.matches(token)

    /** The address to read the file at [path] in the repository from. */
    fun fileUrl(path: String): String = "${saveUrl(path)}?ref=${encode(branch)}"

    /** The address to save the file at [path] to, or delete it at: the branch then goes in the request (step 9d). */
    fun saveUrl(path: String): String = "$api/repos/$repo/contents/" + path.split('/').joinToString("/") { encode(it) }

    /** What every request to GitHub carries. [accept]: the shape of the answer. */
    fun headers(accept: String): Map<String, String> = mapOf(
        "Accept" to accept,
        "Authorization" to "Bearer $token",
        "X-GitHub-Api-Version" to "2022-11-28",
    )

    override fun toString(): String = "CompanionKey($repo, $branch)"

    companion object {
        const val GITHUB = "https://api.github.com"
        private val REPO = Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")
        private val TOKEN = Regex("[A-Za-z0-9_.-]+")

        private fun encode(text: String): String = URLEncoder.encode(text, "UTF-8").replace("+", "%20")

        /** Reads `{"repo": "owner/name", "branch": "main", "token": "…"}`; null when it isn't that. */
        fun read(text: String, debug: Boolean = false): CompanionKey? = try {
            val json = JSONObject(text)
            CompanionKey(
                repo = json.getString("repo").trim(),
                branch = json.optString("branch").trim().ifEmpty { "main" },
                token = json.getString("token").trim(),
                api = if (debug) json.optString("api").trim().ifEmpty { GITHUB } else GITHUB,
            ).takeIf { it.isUsable }
        } catch (_: JSONException) {
            null
        }

        /** When a key stops working, as GitHub writes it: "2027-12-03 09:00:00 UTC", or with "+0100" at the end. */
        fun expiry(header: String?): Instant? {
            val text = header?.trim().orEmpty()
            return try {
                OffsetDateTime.parse(text, WITH_OFFSET).toInstant()
            } catch (_: DateTimeParseException) {
                try {
                    ZonedDateTime.parse(text, WITH_ZONE).withZoneSameInstant(ZoneOffset.UTC).toInstant()
                } catch (_: DateTimeParseException) {
                    null
                }
            }
        }

        private val WITH_OFFSET = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss Z", Locale.US)
        private val WITH_ZONE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z", Locale.US)
    }
}
