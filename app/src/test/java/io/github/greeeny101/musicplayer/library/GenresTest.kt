package io.github.greeeny101.musicplayer.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GenresTest {

    private fun tag(text: String?, year: Int? = null) = Genres.fromTag(text, year)

    @Test
    fun `there are 19 genres, none with a character the app splits tags on`() {
        assertEquals(19, Genres.LIST.size)
        assertEquals(19, Genres.LIST.toSet().size)
        assertTrue(Genres.LIST.none { name -> listOf(",", ";", "/", "|").any { it in name } })
    }

    @Test
    fun `the 80s compilation's tag becomes Pop`() {
        assertEquals("Pop", tag("Dance.Pop,Rock,Slow,80s"))
    }

    @Test
    fun `everyday tags map onto the list`() {
        assertEquals("Hip-Hop", tag("hip hop"))
        assertEquals("Hip-Hop", tag("Rap/Hip Hop"))
        assertEquals("Rock", tag("ROCK"))
        assertEquals("Pop", tag("POP"))
        assertEquals("New Wave & Synth-pop", tag("Synth-pop"))
        assertEquals("New Wave & Synth-pop", tag("Synthpop"))
        assertEquals("Hard Rock & Metal", tag("Heavy Metal"))
        assertEquals("Indie & Alternative", tag("Alternative Rock"))
        assertEquals("Dance & Electronic", tag("Eurodance"))
        assertEquals("Dance & Electronic", tag("Drum & Bass"))
        assertEquals("Rock & Roll", tag("Rock 'n' Roll"))
        assertEquals("Rock & Roll", tag("Rock & Roll/Rockabilly"))
        assertEquals("Funk & Disco", tag("Disco"))
        assertEquals("Reggae & Ska", tag("2 Tone"))
        assertEquals("Country & Folk", tag("Country"))
        assertEquals("Jazz & Swing", tag("Easy Listening"))
        assertEquals("Party & Novelty", tag("Novelty"))
    }

    @Test
    fun `the first part that fits wins, skipping decades and words that aren't genres`() {
        assertEquals("Soul & Motown", tag("Slow;80s;Soul"))
        assertEquals("Rock", tag("Pop Rock, Pop"))
        assertEquals("Pop", tag("Other/Pop"))
    }

    @Test
    fun `the list's own names are kept as they are`() {
        for (genre in Genres.LIST) assertEquals(genre, tag(genre))
        assertEquals("New Wave & Synth-pop", tag("new wave & synth-pop"))
    }

    @Test
    fun `Deezer's names, which taggers write into files`() {
        assertEquals("Soul & Motown", tag("Soul & Funk"))
        assertEquals("Hip-Hop", tag("Rap/Hip Hop"))
        assertEquals("Reggae & Ska", tag("Dancehall/Ragga"))
        assertEquals("Dance & Electronic", tag("Electro Pop/Electro Rock"))
        assertEquals("Dance & Electronic", tag("Techno/House"))
    }

    @Test
    fun `R&B and electropop depend on the year, as in the combiner`() {
        assertEquals("Soul & Motown", tag("R&B", 1966))
        assertEquals("R&B", tag("R&B", 1995))
        assertEquals("R&B", tag("R&B/Soul"))
        assertEquals("New Wave & Synth-pop", tag("Electropop", 1983))
        assertEquals("Pop", tag("Electropop", 2010))
    }

    @Test
    fun `tags that fit nothing give no genre`() {
        assertNull(tag("(13)"))
        assertNull(tag("Slow"))
        assertNull(tag("Schlager"))
        assertNull(tag(" "))
        assertNull(tag(null))
    }

    @Test
    fun `Northern Soul comes after Soul & Motown, and only a file that says exactly that gets it`() {
        assertEquals("Northern Soul", Genres.LIST[Genres.LIST.indexOf("Soul & Motown") + 1])
        assertEquals("Northern Soul", tag("northern soul"))
        assertEquals("Soul & Motown", tag("Soul", 1966))
        assertEquals("Soul & Motown", tag("Soul;Northern Soul"))
    }

    @Test
    fun `the panel order is the list's, then anything else`() {
        val ordered = Genres.ordered(listOf("Dance Pop", "Rock", "Pop", "Acid Jazz"))
        assertEquals(Genres.LIST, ordered.take(19))
        assertEquals(listOf("Acid Jazz", "Dance Pop"), ordered.drop(19))
    }
}
