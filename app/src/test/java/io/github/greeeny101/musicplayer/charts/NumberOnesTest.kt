package io.github.greeeny101.musicplayer.charts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class NumberOnesTest {

    private fun date(text: String) = LocalDate.parse(text)

    private fun row(no: String, artist: String?, single: String, date: String, weeks: Int, artistRows: Int = 1) = buildString {
        append("<tr>\n<th scope=\"row\" style=\"text-align:center;\">$no\n</th>\n")
        if (artist != null) append("<td${if (artistRows > 1) " rowspan=\"$artistRows\"" else ""}>$artist\n</td>\n")
        append("<td>$single\n</td>\n<td><a href=\"/wiki/Island_Records\">Island</a>\n</td>\n")
        append("<td><span data-sort-value=\"00000000$date-0000\" style=\"white-space:nowrap\">$date</span>\n</td>\n")
        append("<td align=\"center\">$weeks\n</td></tr>\n")
    }

    // Modelled on Wikipedia's pages: a navigation table first, then the main table.
    private val page = """
        <table class="wikitable plainrowheaders"><tbody><tr><td>1980 1981</td></tr></tbody></table>
        <table class="wikitable plainrowheaders sortable"><tbody>
        <tr><th scope="col">No.</th><th scope="col">Artist<sup class="reference"><a href="#n">[nb 1]</a></sup></th>
        <th scope="col">Single</th><th scope="col">Record label</th><th scope="col">Week ending date</th>
        <th scope="col">Weeks at<br />number one</th></tr>
        <tr class="unsortable"><th scope="row" colspan="6">2024</th></tr>
    """.trimIndent() +
        row("1427", "<a href=\"/wiki/Eminem\">Eminem</a>", "\"<a href=\"/wiki/Houdini\">Houdini</a>\"", "2024-06-13", 2) +
        row("1428", "<a href=\"/wiki/Sabrina\">Sabrina Carpenter</a>", "\"<a>Please Please Please</a>\"", "2024-06-27", 3, artistRows = 3) +
        row("re", null, "\"<a>Espresso</a>\"", "2024-07-18", 2) +
        row("re", null, "\"<a>Please Please Please</a>\" <sup class=\"reference\"><a>[nb 3]</a></sup>", "2024-08-01", 2) +
        row("1429", "<a>Charli XCX</a> featuring <a>Billie Eilish</a>", "\"<a>Guess</a>\" †", "2024-08-15", 1) +
        row("1430", "<a>The Jam</a>", "\"<a>Going Underground</a>\" / \"<a>Dreams of Children</a>\"", "2024-08-22", 3) +
        row("1431", "<a>George Harrison</a>", "\"<a>My Sweet Lord</a>\" (reissue)", "2024-09-12", 1) +
        row("1432", "<a>will.i.am</a>", "\"<a>#thatPOWER</a>\"", "2024-09-19", 1) +
        "</tbody></table>\n<table class=\"wikitable\"><tr><th>Artist</th><th>Weeks</th></tr></table>"

    @Test
    fun readsWikipediasTable() {
        val list = WikiNumberOnes.read(page)
        assertEquals(8, list.size)
        assertEquals(NumberOne(date("2024-06-13"), 2, "Eminem", "Houdini"), list[0])
        // The artist cell spans three rows, including the two returns ("re") to number one.
        assertEquals(listOf("Sabrina Carpenter"), list.subList(1, 4).map { it.artist }.distinct())
        assertEquals("Espresso", list[2].title)
        assertEquals("Please Please Please", list[3].title)
        assertEquals("Charli XCX featuring Billie Eilish", list[4].artist)
        assertEquals("Guess", list[4].title)
        assertEquals("Going Underground / Dreams of Children", list[5].title)
        assertEquals("My Sweet Lord (reissue)", list[6].title)
        assertEquals("#thatPOWER", list[7].title)
    }

    @Test
    fun readsNothingFromAnotherPage() {
        assertEquals(emptyList<NumberOne>(), WikiNumberOnes.read("<html><table class=\"wikitable\"><tr><th>Other</th></tr></table></html>"))
    }

    private val list = listOf(
        NumberOne(date("1987-02-28"), 2, "Ben E. King", "Stand by Me"),
        NumberOne(date("1987-03-14"), 2, "Boy George", "Everything I Own"),
        NumberOne(date("1987-03-28"), 3, "Ferry Aid", "Let It Be"),
    )

    @Test
    fun findsTheWeekADateFallsIn() {
        val around = NumberOnes.around(list, date("1987-03-10"))!!
        assertEquals("Everything I Own", around.that.title)
        assertEquals("Stand by Me", around.before?.title)
        assertEquals("Let It Be", around.after?.title)
        // Still at number one a week later.
        assertEquals("Everything I Own", NumberOnes.around(list, date("1987-03-17"))!!.that.title)
        // The last one has nothing after it.
        assertNull(NumberOnes.around(list, date("1987-04-20"))!!.after)
    }

    @Test
    fun nothingBeforeTheFirstChart() {
        assertNull(NumberOnes.around(list, date("1950-06-01")))
    }

    @Test
    fun joinsDecadePagesWithoutTheCarriedOverSong() {
        val sixties = listOf(NumberOne(date("1969-11-30"), 1, "A", "One"), NumberOne(date("1969-12-14"), 6, "Rolf Harris", "Two Little Boys"))
        // The 1970s page starts with the same song, dated on another weekday.
        val seventies = listOf(NumberOne(date("1969-12-20"), 6, "Rolf Harris", "Two Little Boys"), NumberOne(date("1970-01-31"), 3, "B", "Two"))
        val joined = NumberOnes.join(listOf(sixties, seventies))
        assertEquals(listOf("One", "Two Little Boys", "Two"), joined.map { it.title })
        assertEquals(date("1969-12-14"), joined[1].weekEnding)
    }

    @Test
    fun updateReplacesFromTheFreshPagesStart() {
        val fresh = listOf(NumberOne(date("1987-03-14"), 3, "Boy George", "Everything I Own"), NumberOne(date("1987-04-04"), 1, "C", "New"))
        assertEquals(listOf("Stand by Me", "Everything I Own", "New"), NumberOnes.update(list, fresh).map { it.title })
    }

    @Test
    fun keepsTheListAsText() {
        assertEquals(list, NumberOnes.fromText(NumberOnes.toText(list)))
        assertEquals(1, NumberOnes.fromText("bad line\n1987-03-14\t2\tBoy George\tEverything I Own\n").size)
    }
}
