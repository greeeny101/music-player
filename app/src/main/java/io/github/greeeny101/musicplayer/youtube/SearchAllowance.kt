package io.github.greeeny101.musicplayer.youtube

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Since 1 June 2026 Google allows each project **100 searches a day** (search.list has its own allowance),
 * and its day ends at midnight Pacific time. Everything else the app asks (the results' lengths, testing
 * the key) comes from a separate 10,000 a day that the app never gets near, so only searches are counted.
 * Google doesn't say how many are left, so the app counts its own (another tablet using the same key
 * isn't counted: the screen says "about").
 */
object SearchAllowance {

    const val DAILY_SEARCHES = 100

    private val GOOGLE_TIME: ZoneId = ZoneId.of("America/Los_Angeles")

    /** Searches made on Google's [day] ("2026-12-20"). */
    data class Used(val day: String, val searches: Int)

    fun googleDay(nowMs: Long): String = Instant.ofEpochMilli(nowMs).atZone(GOOGLE_TIME).toLocalDate().toString()

    /** Searches left today, from what was [used] (on whatever day that was). */
    fun searchesLeft(used: Used?, nowMs: Long): Int {
        val searches = if (used?.day == googleDay(nowMs)) used.searches else 0
        return (DAILY_SEARCHES - searches).coerceAtLeast(0)
    }

    /** [used] after one more search now (a new day starts again from 0). */
    fun searched(used: Used?, nowMs: Long): Used {
        val today = googleDay(nowMs)
        val before = if (used?.day == today) used.searches else 0
        return Used(today, (before + 1).coerceAtMost(DAILY_SEARCHES))
    }

    /** Google said the allowance has run out: none left until its next day. */
    fun usedUp(nowMs: Long): Used = Used(googleDay(nowMs), DAILY_SEARCHES)

    // ------------------------------------------------------------------ finding playlist songs (step 6c)

    /** Searches a day for playlist songs not found yet, so 80 stay for staff and phones (decided 2026-12-21). */
    const val FINDS_A_DAY = 20

    /** For 3 days after importing a playlist with songs to find: 60 a day (40 stay for staff). */
    const val FINDS_AFTER_IMPORT = 60
    const val IMPORT_DAYS = 3

    /**
     * Searches left today for finding playlist songs: the day's cap ([FINDS_AFTER_IMPORT] until [boostUntilMs],
     * else [FINDS_A_DAY]) less the finds made today, and never more than the day's searches left.
     */
    fun findsLeft(finds: Used?, searches: Used?, boostUntilMs: Long, nowMs: Long): Int {
        val cap = if (nowMs < boostUntilMs) FINDS_AFTER_IMPORT else FINDS_A_DAY
        val today = if (finds?.day == googleDay(nowMs)) finds.searches else 0
        return minOf((cap - today).coerceAtLeast(0), searchesLeft(searches, nowMs))
    }

    /** [finds] after one more find now. */
    fun found(finds: Used?, nowMs: Long): Used {
        val today = googleDay(nowMs)
        return Used(today, (if (finds?.day == today) finds.searches else 0) + 1)
    }

    /** When Google's next day starts, in milliseconds (shown in the tablet's own time). */
    fun nextReset(nowMs: Long): Long =
        LocalDate.parse(googleDay(nowMs)).plusDays(1).atStartOfDay(GOOGLE_TIME).toInstant().toEpochMilli()
}

/** Reading YouTube's answers: lengths, HTML-coded titles and error reasons. */
object YouTubeText {

    /** "PT3M47S" -> 227, "PT1H2M" -> 3720, "P0D" (live) -> 0; null if it isn't a length. */
    fun isoSeconds(text: String?): Int? {
        val m = Regex("""^P(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?)?$""").matchEntire(text ?: return null) ?: return null
        val (d, h, min, s) = m.destructured
        return (d.toIntOrNull() ?: 0) * 86_400 + (h.toIntOrNull() ?: 0) * 3600 + (min.toIntOrNull() ?: 0) * 60 + (s.toIntOrNull() ?: 0)
    }

    /** Search results come HTML-coded: "Guns N&#39; Roses" -> "Guns N' Roses". */
    fun unescape(text: String): String =
        Regex("""&(#\d+|#x[0-9a-fA-F]+|amp|quot|apos|lt|gt);""").replace(text) { m ->
            when (val code = m.groupValues[1]) {
                "amp" -> "&"
                "quot" -> "\""
                "apos" -> "'"
                "lt" -> "<"
                "gt" -> ">"
                else -> {
                    val n = if (code.startsWith("#x")) code.drop(2).toIntOrNull(16) else code.drop(1).toIntOrNull()
                    n?.let { String(Character.toChars(it)) } ?: m.value
                }
            }
        }

    /** What went wrong with a request using the key, from Google's error answer. */
    enum class KeyProblem(val text: String) {
        USED_UP("Today's YouTube searches are used up"),
        BAD_KEY("The YouTube key isn't right. Check it in Settings"),
        NOT_ENABLED("The YouTube key works, but \"YouTube Data API v3\" isn't switched on for it yet (see How to get a key)"),
        RESTRICTED("The YouTube key is restricted to something else. Set its restriction to \"YouTube Data API v3\" only"),
        OTHER("YouTube refused the search");

        /** The same, for the signed-in Google account (step 6e). */
        val accountText: String
            get() = when (this) {
                USED_UP -> "YouTube's allowance for today is used up. Try again tomorrow"
                NOT_ENABLED, RESTRICTED -> "\"YouTube Data API v3\" isn't switched on in the Google project the sign-in belongs to"
                else -> "YouTube refused the signed-in Google account. Try again later"
            }
    }

    /** Google's refusal of a request about playlists. [account]: it was made with the signed-in account, not the key. */
    fun refusal(code: Int, body: String, account: Boolean): YouTubeApi.Reply<Nothing> {
        val b = body.lowercase()
        return when {
            // A Google account that has never used YouTube.
            "youtubesignuprequired" in b || "channelnotfound" in b -> YouTubeApi.Reply.NotFound
            account && (code == 401 || "insufficientpermissions" in b || "scope_insufficient" in b) -> YouTubeApi.Reply.SignIn
            code == 404 -> YouTubeApi.Reply.NotFound
            // A Private playlist, read with the key or by someone else's account.
            code == 403 && ("playlistitemsnotaccessible" in b || "\"forbidden\"" in b) -> YouTubeApi.Reply.NotFound
            else -> YouTubeApi.Reply.Refused(keyProblem(code, body), account)
        }
    }

    fun keyProblem(code: Int, body: String): KeyProblem {
        val b = body.lowercase()
        return when {
            "quota" in b || "dailylimit" in b || "ratelimit" in b -> KeyProblem.USED_UP
            "keyinvalid" in b || "api_key_invalid" in b || "api key not valid" in b || "keyexpired" in b -> KeyProblem.BAD_KEY
            "accessnotconfigured" in b || "service_disabled" in b || "has not been used in project" in b -> KeyProblem.NOT_ENABLED
            "blocked" in b || "referer" in b || "android_app" in b -> KeyProblem.RESTRICTED
            code == 400 -> KeyProblem.BAD_KEY
            else -> KeyProblem.OTHER
        }
    }
}
