package io.github.greeeny101.musicplayer.prototype

import io.github.greeeny101.musicplayer.model.Decade
import io.github.greeeny101.musicplayer.model.MixPreset
import io.github.greeeny101.musicplayer.model.MixSettings
import io.github.greeeny101.musicplayer.model.YouTubeResult

/**
 * What's still made up while the app is being built: mix presets (saved from phase 3),
 * YouTube search results (phase 5) and other tablets on the Wi-Fi (phase 7).
 */
object FakeData {

    private fun faders(vararg values: Int): Map<Decade, Int> = Decade.entries.zip(values.toList()).toMap()

    val presets: List<MixPreset> = listOf(
        MixPreset("Afternoon 50+", MixSettings(faders(70, 90, 80, 40, 20, 10, 0, 30), setOf("Hip-Hop"))),
        MixPreset("Friday night", MixSettings(faders(30, 60, 90, 80, 60, 40, 20, 50), emptySet())),
        MixPreset("Everything equal", MixSettings(faders(50, 50, 50, 50, 50, 50, 50, 50), emptySet())),
    )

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
