package io.github.greeeny101.musicplayer.charts

import java.time.LocalDate

/**
 * One number one: the date of the first chart it topped (the "week ending" date), how many weeks it stayed
 * there, and who and what it was.
 */
data class NumberOne(val weekEnding: LocalDate, val weeks: Int, val artist: String, val title: String)

/** Whose number ones: the UK's, or for the years before it had a chart, the US's ([UsNumberOnes]). */
enum class Chart { UK, US }

/**
 * The lists of number ones (step 5d, decided 2026-12-20): finding the one for a date, and keeping the
 * list as text. Wikipedia's lists date charts on different weekdays in different decades, so a date near
 * the end of a chart week can be a day or two out; that's why the weeks either side are shown too.
 */
object NumberOnes {

    /** The first UK singles chart. */
    val FIRST_CHART: LocalDate = LocalDate.of(1952, 11, 14)

    /** The end of the first week in Billboard's chart of the best-selling records in the US. */
    val FIRST_US_CHART: LocalDate = LocalDate.of(1940, 7, 20)

    /** The chart to look [date] up in; null before there was one (decided 2026-12-23). */
    fun chartFor(date: LocalDate): Chart? = when {
        !date.isBefore(FIRST_CHART) -> Chart.UK
        !date.isBefore(FIRST_US_CHART) -> Chart.US
        else -> null
    }

    /** The number one in the chart week a date falls in, with the ones just before and after. */
    data class Around(val date: LocalDate, val before: NumberOne?, val that: NumberOne, val after: NumberOne?)

    /** Null if [date] is before the list starts. */
    fun around(list: List<NumberOne>, date: LocalDate): Around? {
        // A chart week ends within 6 days of any date in it; the number one then is the latest to reach the top by its end.
        val weekEnd = date.plusDays(6)
        val i = list.indexOfLast { !it.weekEnding.isAfter(weekEnd) }
        if (i < 0) return null
        return Around(date, list.getOrNull(i - 1), list[i], list.getOrNull(i + 1))
    }

    /**
     * Joins lists read from Wikipedia's decade pages, in order. Each page starts with the number one carried
     * over from the decade before, which is kept once (with the earlier page's date).
     */
    fun join(pages: List<List<NumberOne>>): List<NumberOne> {
        val out = mutableListOf<NumberOne>()
        for (page in pages) {
            for (n in page) {
                val last = out.lastOrNull()
                if (last != null && !n.weekEnding.isAfter(last.weekEnding)) continue
                if (last != null && sameSong(last, n) && n.weekEnding.isBefore(last.weekEnding.plusDays(7L * last.weeks + 7))) continue
                out += n
            }
        }
        return out
    }

    /** [old] with everything from [fresh]'s first date on replaced by [fresh] (e.g. this decade's page, read again). */
    fun update(old: List<NumberOne>, fresh: List<NumberOne>): List<NumberOne> {
        val from = fresh.firstOrNull()?.weekEnding ?: return old
        return join(listOf(old.filter { it.weekEnding.isBefore(from) }, fresh))
    }

    fun toText(list: List<NumberOne>): String =
        list.joinToString("\n", postfix = "\n") { "${it.weekEnding}\t${it.weeks}\t${it.artist.clean()}\t${it.title.clean()}" }

    /** Reads [toText]'s lines; lines it can't read are skipped. */
    fun fromText(text: String): List<NumberOne> = text.lineSequence().mapNotNull { line ->
        val parts = line.split('\t')
        if (parts.size != 4) return@mapNotNull null
        val date = runCatching { LocalDate.parse(parts[0]) }.getOrNull() ?: return@mapNotNull null
        NumberOne(date, parts[1].toIntOrNull() ?: 0, parts[2], parts[3])
    }.toList()

    private fun sameSong(a: NumberOne, b: NumberOne) =
        a.artist.equals(b.artist, ignoreCase = true) && a.title.equals(b.title, ignoreCase = true)

    private fun String.clean() = replace('\t', ' ').replace('\n', ' ')
}
