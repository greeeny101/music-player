package io.github.greeeny101.musicplayer.mix

import io.github.greeeny101.musicplayer.model.Decade
import io.github.greeeny101.musicplayer.model.MixSettings
import io.github.greeeny101.musicplayer.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MixEngineTest {

    private fun song(
        id: String,
        decade: Decade,
        genre: String? = "Pop",
        hidden: Boolean = false,
        artist: String = "Artist $id",
        lastPlayedAt: Long? = null,
    ) = Track(
        id = id,
        title = id,
        artist = artist,
        durationSec = 200,
        genre = genre,
        guessedDecade = decade,
        hidden = hidden,
        lastPlayedAt = lastPlayedAt,
    )

    private fun mix(vararg faders: Pair<Decade, Int>, skipped: Set<String> = emptySet()) =
        MixSettings(MixEngine.faders(*faders), skipped)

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
    fun `faders set each decade's share of the music, however many songs it has`() {
        // The example agreed with the owner: 70s 90% / 80s 80% / 90s 20% plays about 47% / 42% / 11%.
        val pool = List(30) { song("70s-$it", Decade.SEVENTIES) } +
            List(300) { song("80s-$it", Decade.EIGHTIES) } +
            List(100) { song("90s-$it", Decade.NINETIES) }
        val m = mix(Decade.SEVENTIES to 90, Decade.EIGHTIES to 80, Decade.NINETIES to 20)
        val picks = (1..10_000).mapNotNull { engine.pick(pool, m, emptySet())?.decade }
        val share = picks.groupingBy { it }.eachCount()
        assertTrue("70s ${share[Decade.SEVENTIES]}", share.getValue(Decade.SEVENTIES) in 4500..4950)
        assertTrue("80s ${share[Decade.EIGHTIES]}", share.getValue(Decade.EIGHTIES) in 3950..4450)
        assertTrue("90s ${share[Decade.NINETIES]}", share.getValue(Decade.NINETIES) in 900..1300)
    }

    @Test
    fun `a decade whose songs have all played recently gives its share to the others`() {
        val pool = listOf(song("70s", Decade.SEVENTIES), song("80s-1", Decade.EIGHTIES), song("80s-2", Decade.EIGHTIES))
        val m = mix(Decade.SEVENTIES to 100, Decade.EIGHTIES to 10)
        repeat(200) {
            assertTrue(engine.pick(pool, m, emptySet(), playedRecently = setOf("70s"))!!.id.startsWith("80s"))
        }
    }

    @Test
    fun `songs played recently wait, unless nothing else can play`() {
        val pool = listOf(
            song("old", Decade.EIGHTIES, lastPlayedAt = 1_000),
            song("older", Decade.EIGHTIES, lastPlayedAt = 500),
            song("fresh", Decade.EIGHTIES),
        )
        val m = mix(Decade.EIGHTIES to 50)
        repeat(100) { assertEquals("fresh", engine.pick(pool, m, emptySet(), playedRecently = setOf("old", "older"))?.id) }
        // Everything has played recently: the one played longest ago comes back first.
        val all = setOf("old", "older", "fresh")
        assertEquals("older", engine.pick(pool.dropLast(1), m, emptySet(), playedRecently = all)?.id)
    }

    @Test
    fun `the same artist is kept apart when possible`() {
        val pool = listOf(
            song("madonna-1", Decade.EIGHTIES, artist = "Madonna"),
            song("madonna-2", Decade.EIGHTIES, artist = "Madonna feat. Someone"),
            song("toto", Decade.EIGHTIES, artist = "Toto"),
        )
        val m = mix(Decade.EIGHTIES to 50)
        val recent = setOfNotNull(MixEngine.artistKey("Madonna"))
        repeat(100) { assertEquals("toto", engine.pick(pool, m, emptySet(), recentArtists = recent)?.id) }
        // Only Madonna left: the artist rule gives way rather than stopping the music.
        val onlyMadonna = engine.pick(pool, m, exclude = setOf("toto"), recentArtists = recent)
        assertNotEquals(null, onlyMadonna)
    }

    @Test
    fun `artists are compared by their main name`() {
        assertEquals(MixEngine.artistKey("Mike Oldfield"), MixEngine.artistKey("Mike Oldfield feat. Bonnie Tyler"))
        assertEquals(MixEngine.artistKey("Tina Turner"), MixEngine.artistKey("Tina Turner & Eros Ramazzotti"))
        assertNull(MixEngine.artistKey("Unknown artist"))
    }

    @Test
    fun `nothing to pick gives null`() {
        assertNull(engine.pick(listOf(song("a", Decade.EIGHTIES)), mix(Decade.EIGHTIES to 50), exclude = setOf("a")))
        assertNull(engine.pick(emptyList(), mix(Decade.EIGHTIES to 50), emptySet()))
        assertNull(engine.pick(listOf(song("a", Decade.EIGHTIES)), mix(Decade.SEVENTIES to 50), emptySet()))
    }
}
