package io.github.greeeny101.musicplayer.youtube

import io.github.greeeny101.musicplayer.model.YouTubeVideo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeLinksTest {

    private val id = "gGdGFtwCNBE"

    @Test
    fun `reads the usual kinds of link`() {
        listOf(
            "https://www.youtube.com/watch?v=$id",
            "https://youtube.com/watch?feature=share&v=$id&list=RD123",
            "https://m.youtube.com/watch?v=$id",
            "https://music.youtube.com/watch?v=$id&si=abcDEF",
            "https://youtu.be/$id?si=Xyz_123",
            "https://www.youtube.com/shorts/$id",
            "https://www.youtube.com/live/$id?feature=shared",
            "https://www.youtube.com/embed/$id",
            "youtu.be/$id",
            "Check this out https://youtu.be/$id please",
        ).forEach { assertEquals(it, YouTubeVideo(id), YouTubeLinks.video(it)) }
    }

    @Test
    fun `keeps a start time`() {
        assertEquals(YouTubeVideo(id, 90), YouTubeLinks.video("https://youtu.be/$id?t=90"))
        assertEquals(YouTubeVideo(id, 90), YouTubeLinks.video("https://www.youtube.com/watch?v=$id&t=1m30s"))
        assertEquals(YouTubeVideo(id, 3723), YouTubeLinks.video("https://youtube.com/watch?v=$id&t=1h2m3s"))
        assertEquals(YouTubeVideo(id, 0), YouTubeLinks.video("https://youtube.com/watch?v=$id&t=soon"))
    }

    @Test
    fun `ignores what isn't a video link`() {
        assertNull(YouTubeLinks.video("mr brightside"))
        assertNull(YouTubeLinks.video("https://www.youtube.com/playlist?list=PL123"))
        assertNull(YouTubeLinks.video("https://youtu.be/tooShort"))
        assertNull(YouTubeLinks.video("https://youtu.be/${id}EXTRA"))
        assertNull(YouTubeLinks.video("https://example.com/watch?v=$id"))
    }

    @Test
    fun `spots playlist links`() {
        assertTrue(YouTubeLinks.isPlaylist("https://www.youtube.com/playlist?list=PLabc_123"))
        assertTrue(YouTubeLinks.isPlaylist("https://music.youtube.com/playlist?list=OLAK5uy"))
        assertFalse(YouTubeLinks.isPlaylist("https://youtu.be/$id"))
    }

    @Test
    fun `reads times`() {
        assertEquals(42, YouTubeLinks.seconds("42"))
        assertEquals(42, YouTubeLinks.seconds("42s"))
        assertEquals(150, YouTubeLinks.seconds("2m30s"))
        assertNull(YouTubeLinks.seconds("2m30x"))
    }
}
