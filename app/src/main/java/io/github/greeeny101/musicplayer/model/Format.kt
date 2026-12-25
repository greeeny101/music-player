package io.github.greeeny101.musicplayer.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** 215 -> "3:35" */
fun formatDuration(totalSec: Int): String {
    val s = totalSec.coerceAtLeast(0)
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}

/** Signed decibels in 0.5 dB steps with a real minus sign: "+3", "−1.5", "0". */
fun formatDb(db: Float): String {
    val rounded = (db * 2).roundToInt() / 2f
    val magnitude = abs(rounded).let { if (it % 1f == 0f) it.toInt().toString() else it.toString() }
    return when {
        rounded > 0f -> "+$magnitude"
        rounded < 0f -> "−$magnitude"
        else -> "0"
    }
}

fun formatTrim(db: Int): String = "${formatDb(db.toFloat())} dB"

/** 1982 -> "'82"; no year -> the decade label, e.g. "??". */
fun shortYear(track: Track): String =
    track.year?.let { "'" + (it % 100).toString().padStart(2, '0') } ?: track.decade.label

private val clock = DateTimeFormatter.ofPattern("HH:mm", Locale.UK)
private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.UK)
private val dayMonthYear = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK)

/** A date: "3 Dec", or "3 Dec 2027" when it isn't this year. */
fun formatDay(date: LocalDate, today: LocalDate = LocalDate.now()): String =
    (if (date.year == today.year) dayMonth else dayMonthYear).format(date)

/** When something happened: "today 14:02", "yesterday 09:15", "22 Dec". */
fun formatWhen(at: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
    val time = Instant.ofEpochMilli(at).atZone(zone)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return when (time.toLocalDate()) {
        today -> "today ${clock.format(time)}"
        today.minusDays(1) -> "yesterday ${clock.format(time)}"
        else -> formatDay(time.toLocalDate(), today)
    }
}

/** How long ago: "just now", "10 min ago", "3 hours ago", then as [formatWhen]. */
fun formatAgo(at: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
    val minutes = (now - at) / 60_000
    return when {
        minutes < 0 -> formatWhen(at, now, zone) // the tablet's clock was put back
        minutes < 1 -> "just now"
        minutes < 60 -> "$minutes min ago"
        minutes < 120 -> "1 hour ago"
        minutes < 12 * 60 -> "${minutes / 60} hours ago"
        else -> formatWhen(at, now, zone)
    }
}
