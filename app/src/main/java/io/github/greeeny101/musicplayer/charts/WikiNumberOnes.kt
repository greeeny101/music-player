package io.github.greeeny101.musicplayer.charts

import java.time.LocalDate

/**
 * Reads one of Wikipedia's "List of UK singles chart number ones of the 1980s" pages (the HTML the
 * Wikipedia API gives). The main table has a row per number one: No. (or "re" for a song returning to
 * the top), artist, single, label, week-ending date and weeks at number one. Some cells span several rows
 * (joint number ones), and the date cell carries a sortable copy of the date, which is what's read.
 * If Wikipedia changes the layout this finds nothing, and the app keeps the list it has.
 */
object WikiNumberOnes {

    fun read(html: String): List<NumberOne> {
        val table = tables.findAll(html).map { it.groupValues[1] }.firstOrNull { body ->
            rows.find(body)?.groupValues?.get(1)?.contains("Weeks at") == true
        } ?: return emptyList()

        val out = mutableListOf<NumberOne>()
        // Cells carried down by rowspan: column -> (cell, rows still to fill).
        val pending = HashMap<Int, Pair<String, Int>>()
        for (row in rows.findAll(table)) {
            val given = cellPattern.findAll(row.groupValues[1]).map { it.groupValues[2] to it.groupValues[3] }.toList()
            val cells = mutableListOf<String>()
            var column = 0
            var next = 0
            while (next < given.size || pending.containsKey(column)) {
                val carried = pending[column]
                if (carried != null) {
                    cells += carried.first
                    if (carried.second <= 1) pending.remove(column) else pending[column] = carried.first to carried.second - 1
                } else {
                    val (attributes, cell) = given[next++]
                    val span = rowspan.find(attributes)?.groupValues?.get(1)?.toIntOrNull() ?: 1
                    if (span > 1) pending[column] = cell to span - 1
                    cells += cell
                }
                column++
            }
            if (cells.size < 6) continue
            val date = sortDate.find(cells[4])?.groupValues?.get(1)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: continue
            val artist = text(cells[1])
            val title = title(text(cells[2]))
            if (artist.isEmpty() || title.isEmpty()) continue
            val weeks = text(cells[5]).filter { it.isDigit() }.toIntOrNull() ?: 0
            out += NumberOne(date, weeks, artist, title)
        }
        return out
    }

    /** A cell's words: no footnote marks, tags or entities. */
    internal fun text(cell: String): String {
        var t = cell.replace(footnotes, "").replace(styles, "").replace(hidden, "")
        t = t.replace(lineBreaks, " ").replace(tags, "")
        return unescape(t).replace('\u00A0', ' ').replace(spaces, " ").trim()
    }

    /** "\"Going Underground\" / \"Dreams of Children\" †" -> "Going Underground / Dreams of Children". */
    internal fun title(text: String): String {
        var t = text.replace(markers, "").trim()
        if (t.startsWith('"')) t = t.replace("\"", "")
        return t.replace(spaces, " ").trim()
    }

    private fun unescape(text: String): String = entity.replace(text) { m ->
        val name = m.groupValues[1]
        when {
            name.startsWith("#x") || name.startsWith("#X") -> name.drop(2).toIntOrNull(16)?.let(::codePoint)
            name.startsWith("#") -> name.drop(1).toIntOrNull()?.let(::codePoint)
            else -> named[name]
        } ?: m.value
    }

    private fun codePoint(code: Int): String? = runCatching { String(Character.toChars(code)) }.getOrNull()

    private val dotAll = setOf(RegexOption.DOT_MATCHES_ALL)
    private val tables = Regex("""<table[^>]*class="[^"]*wikitable[^"]*"[^>]*>(.*?)</table>""", dotAll)
    private val rows = Regex("""<tr[^>]*>(.*?)</tr>""", dotAll)
    private val cellPattern = Regex("""<(td|th)([^>]*)>(.*?)</\1>""", dotAll)
    private val rowspan = Regex("""rowspan="?(\d+)""")
    private val sortDate = Regex("""data-sort-value="0*(\d{4}-\d\d-\d\d)-\d+"""")
    private val footnotes = Regex("""<sup\b.*?</sup>""", dotAll)
    private val styles = Regex("""<style\b.*?</style>""", dotAll)
    private val hidden = Regex("""<span[^>]*display:\s*none[^>]*>.*?</span>""", dotAll)
    private val lineBreaks = Regex("""<br\s*/?>""")
    private val tags = Regex("""<[^>]+>""")
    private val spaces = Regex("""\s+""")
    private val markers = Regex("""[†‡♦¤]+|\s[*#]+$""")
    private val entity = Regex("""&(#?[A-Za-z0-9]+);""")
    private val named = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "ndash" to "–", "mdash" to "—")
}
