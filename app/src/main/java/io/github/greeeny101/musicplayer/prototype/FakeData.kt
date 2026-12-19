package io.github.greeeny101.musicplayer.prototype

import io.github.greeeny101.musicplayer.model.YouTubeResult

/**
 * What's still made up while the app is being built: YouTube search results (phase 5)
 * and other tablets on the Wi-Fi (phase 7).
 */
object FakeData {

    val otherDevices = listOf("Bar tablet 2", "Office tablet")

    /** Pretend search results built from whatever was typed. */
    fun youTubeResults(query: String): List<YouTubeResult> {
        val q = query.trim().replaceFirstChar { it.uppercase() }
        val salt = q.hashCode().toString()
        return listOf(
            YouTubeResult("a$salt", "$q (Official Video)", "Official Artist Channel", 227),
            YouTubeResult("b$salt", "$q (Lyrics)", "Lyric Vault", 223),
            YouTubeResult("c$salt", "$q – Live at Wembley", "Concert Archive", 252),
            YouTubeResult("d$salt", "$q (Remastered)", "Classic Hits", 230),
            YouTubeResult("e$salt", "$q – Extended Mix", "Club Classics", 341),
        )
    }
}
