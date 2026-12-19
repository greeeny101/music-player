package io.github.greeeny101.musicplayer.mix

import io.github.greeeny101.musicplayer.model.Decade
import io.github.greeeny101.musicplayer.model.PlaySource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MixCodecTest {

    @Test
    fun `faders survive saving and loading`() {
        val faders = MixEngine.faders(Decade.SEVENTIES to 90, Decade.EIGHTIES to 80, Decade.UNKNOWN to 30)
        assertEquals(faders, MixCodec.fadersFromText(MixCodec.fadersToText(faders)))
    }

    @Test
    fun `old or broken fader text is tolerated`() {
        // FORTIES doesn't exist; NINETIES is out of range; the rest is junk.
        val read = MixCodec.fadersFromText("FORTIES=40;SEVENTIES=70;NINETIES=250;junk")!!
        assertEquals(70, read[Decade.SEVENTIES])
        assertEquals(100, read[Decade.NINETIES])
        assertEquals(0, read[Decade.EIGHTIES])
        assertNull(MixCodec.fadersFromText(""))
        assertNull(MixCodec.fadersFromText("nothing useful"))
    }

    @Test
    fun `mixes saved before the 50s fader came back get some 50s`() {
        val old = "SIXTIES=70;SEVENTIES=90;EIGHTIES=80;NINETIES=40;TWO_THOUSANDS=20;TWENTY_TENS=10;TWENTY_TWENTIES=0;UNKNOWN=30"
        assertEquals(MixCodec.FIFTIES_IN_OLD_MIXES, MixCodec.fadersFromText(old)!![Decade.FIFTIES])
        val equal = "SIXTIES=50;SEVENTIES=50;EIGHTIES=50;NINETIES=50;TWO_THOUSANDS=50;TWENTY_TENS=50;TWENTY_TWENTIES=50;UNKNOWN=50"
        assertEquals(50, MixCodec.fadersFromText(equal)!![Decade.FIFTIES])
        assertEquals(0, MixCodec.fadersFromText("FIFTIES=0;SIXTIES=70")!![Decade.FIFTIES])
    }

    @Test
    fun `genres with commas survive`() {
        val genres = setOf("Hip-Hop", "Rock, Pop", "R&B")
        assertEquals(genres, MixCodec.genresFromText(MixCodec.genresToText(genres)))
        assertEquals(emptySet<String>(), MixCodec.genresFromText(null))
    }

    @Test
    fun `sources survive`() {
        listOf(
            PlaySource.Everything,
            PlaySource.FromPlaylists(listOf("3", "7"), shuffle = true),
            PlaySource.FromPlaylists(listOf("3"), shuffle = false),
        ).forEach { assertEquals(it, MixCodec.sourceFromText(MixCodec.sourceToText(it))) }
        assertEquals(PlaySource.Everything, MixCodec.sourceFromText("playlists:shuffle:"))
        assertEquals(PlaySource.Everything, MixCodec.sourceFromText(null))
    }

    @Test
    fun `up next keeps order and requests`() {
        val queue = listOf("12" to true, "7" to false, "99" to false)
        assertEquals(queue, MixCodec.queueFromText(MixCodec.queueToText(queue)))
        assertEquals(emptyList<Pair<String, Boolean>>(), MixCodec.queueFromText("R:\nX:5\n"))
    }
}
