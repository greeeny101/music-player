package io.github.greeeny101.musicplayer.model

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
