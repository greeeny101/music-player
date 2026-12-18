package io.github.greeeny101.musicplayer.mix

import io.github.greeeny101.musicplayer.model.MixSettings
import io.github.greeeny101.musicplayer.model.Track
import kotlin.random.Random

/**
 * Picks the next random song. A song's chance is its decade fader (0–100); skipped genres and hidden
 * songs never play. Phase 3 adds the no-repeat window and playlists to this.
 */
class MixEngine(private val random: Random = Random.Default) {

    fun weight(track: Track, mix: MixSettings): Int {
        if (track.hidden || track.isYouTube) return 0
        val genre = track.effectiveGenre
        if (genre != null && genre in mix.skippedGenres) return 0
        return mix.faders[track.decade] ?: 0
    }

    /** A random song from [pool] that isn't in [exclude], or null if none can play. */
    fun pick(pool: List<Track>, mix: MixSettings, exclude: Set<String>): Track? {
        val weighted = pool.filter { it.id !in exclude }.map { it to weight(it, mix) }.filter { it.second > 0 }
        if (weighted.isEmpty()) return null
        var r = random.nextInt(weighted.sumOf { it.second })
        for ((track, w) in weighted) {
            if (r < w) return track
            r -= w
        }
        return weighted.last().first
    }
}
