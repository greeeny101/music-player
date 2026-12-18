package io.github.greeeny101.musicplayer.mix

import io.github.greeeny101.musicplayer.model.Decade
import io.github.greeeny101.musicplayer.model.MixSettings
import io.github.greeeny101.musicplayer.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MixEngineTest {

    private fun song(id: String, decade: Decade, genre: String? = "Pop", hidden: Boolean = false) =
        Track(id = id, title = id, artist = "A", durationSec = 200, genre = genre, guessedDecade = decade, hidden = hidden)

    private fun mix(vararg faders: Pair<Decade, Int>, skipped: Set<String> = emptySet()) =
        MixSettings(Decade.entries.associateWith { 0 } + faders, skipped)

    private val engine = MixEngine(Random(1))

    @Test
    fun `a decade at zero never plays`() {
        val pool = listOf(song("a", Decade.EIGHTIES), song("b", Decade.TWENTY_TWENTIES))
        val m = mix(Decade.EIGHTIES to 50)
        repeat(200) { assertEquals("a", engine.pick(pool, m, emptySet())?.id) }
    }

    @Test
    fun `skipped genres and hidden songs never play`() {
        val pool = listOf(song("rock", Decade.EIGHTIES, "Rock"), song("hidden", Decade.EIGHTIES, hidden = true), song("pop", Decade.EIGHTIES))
        val m = mix(Decade.EIGHTIES to 100, skipped = setOf("Rock"))
        repeat(200) { assertEquals("pop", engine.pick(pool, m, emptySet())?.id) }
    }

    @Test
    fun `faders set how often each decade plays`() {
        val pool = listOf(song("70s", Decade.SEVENTIES), song("80s", Decade.EIGHTIES))
        val m = mix(Decade.SEVENTIES to 25, Decade.EIGHTIES to 75)
        val eighties = (1..4000).count { engine.pick(pool, m, emptySet())?.id == "80s" }
        assertTrue("about 3 in 4, got $eighties of 4000", eighties in 2800..3200)
    }

    @Test
    fun `nothing to pick gives null`() {
        assertNull(engine.pick(listOf(song("a", Decade.EIGHTIES)), mix(Decade.EIGHTIES to 50), exclude = setOf("a")))
        assertNull(engine.pick(emptyList(), mix(Decade.EIGHTIES to 50), emptySet()))
    }
}
