package io.github.greeeny101.musicplayer.downloads

import io.github.greeeny101.musicplayer.model.formatWhen
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** How songs coming over the internet stand, for Settings › Song list and the tablet's report. */
data class SongDownloadStatus(
    /** The tablet has a key to the companion's songs. */
    val connected: Boolean = false,
    /** When the last song arrived, and how many did that day. */
    val arrivedAt: Long? = null,
    val arrivedThatDay: Int = 0,
    /** Every song that ever came this way. */
    val arrivedEver: Int = 0,
    /** When the companion last gave its list of songs, and what was left then. */
    val checkedAt: Long? = null,
    val waiting: Int = 0,
    val failed: Int = 0,
    /** Copies that changed but can only be replaced by cable. */
    val changed: Int = 0,
    /** Old copies whose new one is here. */
    val toDelete: Int = 0,
    val toDeleteBytes: Long = 0,
    val problem: Problem? = null,
    val working: Boolean = false,
) {
    enum class Problem(val text: String) {
        OFFLINE("New songs couldn't be fetched just now. The tablet tries again within the hour"),
        KEY_REFUSED("The key for new songs isn't accepted any more, so none arrive. The songs on the tablet keep playing"),
        NO_LIST("The list of new songs couldn't be read. The tablet tries again tomorrow"),
        FULL("The tablet is nearly full, so new songs wait"),
    }

    /** "Songs: 12 arrived today, 18 still to come."; null without a key. */
    fun line(now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String? {
        if (!connected) return null
        val main = when {
            arrivedAt == null -> if (checkedAt == null) "none have come over the internet yet" else "none have arrived yet"
            day(arrivedAt, zone) == day(now, zone) -> "${number(arrivedThatDay)} arrived today"
            else -> "the last ${if (arrivedThatDay == 1) "one" else number(arrivedThatDay)} arrived ${formatWhen(arrivedAt, now, zone)}"
        }
        val rest = when {
            working -> ", more on their way"
            waiting > 0 -> ", ${number(waiting)} still to come"
            else -> ""
        }
        return "Songs: $main$rest."
    }

    /** "3 old copies (24 MB) can be deleted when there's a cable."; null when there are none. */
    fun toDeleteLine(): String? {
        if (toDelete == 0) return null
        val size = "%,d MB".format(Locale.UK, (toDeleteBytes / 1_000_000).coerceAtLeast(1))
        return if (toDelete == 1) "1 old copy ($size) is out of the way, to be deleted by cable." else "${number(toDelete)} old copies ($size) are out of the way, to be deleted by cable."
    }

    private fun number(n: Int) = "%,d".format(Locale.UK, n)

    private fun day(at: Long, zone: ZoneId) = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
}
