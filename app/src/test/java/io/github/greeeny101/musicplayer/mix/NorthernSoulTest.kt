package io.github.greeeny101.musicplayer.mix

import io.github.greeeny101.musicplayer.library.Genres
import org.junit.Assert.assertEquals
import org.junit.Test

class NorthernSoulTest {

    @Test
    fun `a mix that skips soul skips Northern Soul too`() {
        val onlyRock = Genres.LIST.toSet() - "Rock" - "Northern Soul"
        assertEquals(Genres.LIST.toSet() - "Rock", NorthernSoul.skipped(onlyRock, done = false))
        assertEquals(setOf("Soul & Motown", "Northern Soul"), NorthernSoul.skipped(setOf("Soul & Motown"), done = false))
    }

    @Test
    fun `a mix that plays soul plays Northern Soul`() {
        assertEquals(emptySet<String>(), NorthernSoul.skipped(emptySet(), done = false))
        assertEquals(setOf("Hip-Hop", "R&B"), NorthernSoul.skipped(setOf("Hip-Hop", "R&B"), done = false))
    }

    @Test
    fun `a later start changes nothing, so staff can allow Northern Soul and still skip soul`() {
        val first = NorthernSoul.skipped(setOf("Soul & Motown"), done = false)
        assertEquals(first, NorthernSoul.skipped(first, done = true))
        assertEquals(setOf("Soul & Motown"), NorthernSoul.skipped(setOf("Soul & Motown"), done = true))
    }

    @Test
    fun `it goes through the saved text`() {
        val text = MixCodec.genresToText(NorthernSoul.skipped(MixCodec.genresFromText("Pop\nSoul & Motown"), done = false))
        assertEquals(setOf("Pop", "Soul & Motown", "Northern Soul"), MixCodec.genresFromText(text))
    }
}
