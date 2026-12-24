package io.github.greeeny101.musicplayer.mix

import io.github.greeeny101.musicplayer.library.SongMatch
import io.github.greeeny101.musicplayer.model.Decade
import io.github.greeeny101.musicplayer.model.MixSettings
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.UNKNOWN_ARTIST
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * Picks the next random song (decided 2026-12-18):
 * - the faders set each decade's **share of the music**: first a decade is drawn, with a chance in proportion
 *   to its fader, then a song from that decade. So 70s 90% / 80s 80% / 90s 20% plays about 47% / 42% / 11%,
 *   however many songs each decade has;
 * - skipped genres, hidden songs and decades at Off never play;
 * - a song doesn't come back within the no-repeat window, and the same artist is kept 10 songs apart.
 *   When the mix can't manage that, the artist rule gives way first, then the song played longest ago is used.
 */
class MixEngine(private val random: Random = Random.Default) {

    /** The song's fader, or 0 when it can't play in this mix. */
    fun weight(track: Track, mix: MixSettings): Int {
        if (track.hidden) return 0
        val genre = track.effectiveGenre
        if (genre != null && genre in mix.skippedGenres) return 0
        return mix.faders[track.decade] ?: 0
    }

    /**
     * A random song from [pool], or null if none can play.
     * @param exclude songs that mustn't be picked at all (already playing or in Up Next)
     * @param playedRecently songs inside the no-repeat window
     * @param recentArtists [artistKey]s of the last songs before this one
     */
    fun pick(
        pool: List<Track>,
        mix: MixSettings,
        exclude: Set<String>,
        playedRecently: Set<String> = emptySet(),
        recentArtists: Set<String> = emptySet(),
    ): Track? {
        val playable = pool.filter { it.id !in exclude && weight(it, mix) > 0 }
        if (playable.isEmpty()) return null
        val fresh = playable.filter { it.id !in playedRecently }
        val best = fresh.filter { artistKey(it.artist) !in recentArtists }
        return byShare(best, mix) ?: byShare(fresh, mix) ?: longestAgo(playable, recentArtists)
    }

    private fun byShare(songs: List<Track>, mix: MixSettings): Track? {
        if (songs.isEmpty()) return null
        val byDecade = songs.groupBy { it.decade }
        val decades = byDecade.keys.map { it to (mix.faders[it] ?: 0) }.filter { it.second > 0 }
        if (decades.isEmpty()) return null
        var r = random.nextInt(decades.sumOf { it.second })
        val decade = decades.first { (_, fader) -> (r < fader).also { r -= fader } }.first
        return byDecade.getValue(decade).random(random)
    }

    /** Every song has played recently: take the one played longest ago, keeping artists apart if possible. */
    private fun longestAgo(songs: List<Track>, recentArtists: Set<String>): Track {
        val pool = songs.filter { artistKey(it.artist) !in recentArtists }.ifEmpty { songs }
        return pool.shuffled(random).minBy { it.lastPlayedAt ?: 0L }
    }

    companion object {
        /** How many songs must come between two by the same artist (requests don't count). */
        const val ARTIST_GAP = 10

        /**
         * The main artist, for keeping artists apart: "Mike Oldfield feat Bonnie Tyler" counts as Mike Oldfield.
         * Null for songs with no artist, which are never held back.
         */
        fun artistKey(artist: String): String? =
            artistKeys.getOrPut(artist) {
                if (artist.isBlank() || artist.equals(UNKNOWN_ARTIST, ignoreCase = true)) "" else SongMatch.norm(SongMatch.mainArtist(artist))
            }.ifEmpty { null }

        /**
         * Worked out once per artist name: tidying a name is slow, and each pick checks every song in the pool
         * (picking 10 songs from the 3,500-song list took about 2 s on the bar tablet). "" stands for none.
         */
        private val artistKeys = ConcurrentHashMap<String, String>()

        /** Every decade, with the given faders and the rest at Off. */
        fun faders(vararg values: Pair<Decade, Int>): Map<Decade, Int> = Decade.entries.associateWith { 0 } + values
    }
}
