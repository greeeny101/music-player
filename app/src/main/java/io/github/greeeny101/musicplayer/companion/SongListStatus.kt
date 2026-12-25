package io.github.greeeny101.musicplayer.companion

import io.github.greeeny101.musicplayer.model.formatDay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** How fetching the song list from GitHub stands (step 9c), for Fix song info and Settings. */
data class SongListStatus(
    /** The tablet has a key to the owner's GitHub repository. */
    val connected: Boolean = false,
    /** When GitHub last answered. */
    val checkedAt: Long? = null,
    /** When the key stops working, as GitHub says with each answer; null when it doesn't say. */
    val expiresAt: Long? = null,
    /** What went wrong at the last check, until one works. */
    val problem: Problem? = null,
    val checking: Boolean = false,
) {
    /** [lasting]: it won't put itself right within the hour, so it's shown until a check works. */
    enum class Problem(val lasting: Boolean) {
        OFFLINE(false),
        LATER(false),
        KEY_REFUSED(true),
        NOT_FOUND(true),
        UNREADABLE(true),
        TOO_SHORT(true),
        KEY_FILE(true),
    }

    /** What [problem] means for staff, and what to do about it. */
    fun problemText(problem: Problem, now: Long = System.currentTimeMillis()): String = when (problem) {
        Problem.OFFLINE -> "No internet, so GitHub couldn't be checked for a new song list"
        Problem.LATER -> "GitHub couldn't answer just now. The tablet tries again within the hour"
        Problem.KEY_REFUSED ->
            (if (expiresAt != null && expiresAt <= now) "The GitHub key has expired" else "GitHub doesn't accept the key") +
                ", so the song list isn't updated. The one on the tablet keeps working. Put a new key on with the Mac"
        Problem.NOT_FOUND -> "GitHub didn't give the song list: it isn't there, or the key isn't for that repository. The one on the tablet keeps working"
        Problem.UNREADABLE -> "The song list on GitHub couldn't be read, so the one on the tablet stays"
        Problem.TOO_SHORT ->
            "The song list on GitHub has less than half the songs of the one on the tablet, so it wasn't used. If that's right, import it by hand"
        Problem.KEY_FILE -> "The key file from the Mac couldn't be read. Put the key on again"
    }

    /** "The GitHub key stops working in 12 days (3 Dec)…", from 30 days before; null before then or once it has. */
    fun expiryWarning(now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String? {
        if (!connected || expiresAt == null || expiresAt <= now || problem == Problem.KEY_REFUSED) return null
        val today = day(now, zone)
        val end = day(expiresAt, zone)
        val whenText = when (val days = ChronoUnit.DAYS.between(today, end)) {
            in WARN_DAYS + 1..Long.MAX_VALUE -> return null
            0L -> "today"
            1L -> "tomorrow"
            else -> "in $days days (${formatDay(end, today)})"
        }
        return "The GitHub key stops working $whenText. Put a new key on with the Mac before then"
    }

    /** "3 Dec 2027". */
    fun expiryDay(now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String? =
        expiresAt?.let { formatDay(day(it, zone), day(now, zone)) }

    private fun day(at: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()

    companion object {
        /** Decided 2026-12-22: the tablet warns this long before the key expires. */
        const val WARN_DAYS = 30L

        /** What GitHub's refusal means. 403 and 429 can also be "too many requests", which passes. */
        fun problemFor(code: Int, tooMany: Boolean): Problem = when {
            code == 401 -> Problem.KEY_REFUSED
            code == 429 || (code == 403 && tooMany) || code >= 500 -> Problem.LATER
            else -> Problem.NOT_FOUND
        }
    }
}
