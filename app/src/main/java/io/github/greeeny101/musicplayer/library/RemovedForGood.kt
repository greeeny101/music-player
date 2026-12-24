package io.github.greeeny101.musicplayer.library

import io.github.greeeny101.musicplayer.mix.Everything
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.UNKNOWN_ARTIST
import io.github.greeeny101.musicplayer.youtube.TabletMatch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * The songs staff removed for good (decided 2026-12-23): they never play by themselves, from Everything, the mix
 * or a playlist, and asking for one asks first. The list stays on this tablet: it's never sent to the companion
 * or to another tablet.
 *
 * A song is on the list when it's the very song that was removed (its id), or the same song by artist and title
 * with version words ignored ([SongMatch]), so every copy and version of it goes, ones added later included. A
 * YouTube video's title and channel are read as [TabletMatch] reads them. Songs with no artist match by id only:
 * two "Track 1"s with no artist aren't the same song.
 *
 * Never changed once made; [io.github.greeeny101.musicplayer.data.RemovedSongs] keeps the current one.
 */
class RemovedForGood(val entries: List<Entry> = emptyList()) {

    /** One removed song, named as it was when it was removed. [songId]: the tablet song or video it was. */
    data class Entry(val id: Long, val artist: String, val title: String, val removedAt: Long, val songId: String? = null) {

        internal val keys: Set<String> by lazy {
            val names = names(artist, title)
            if (songId?.startsWith("yt:") == true) names + videoKeys(artist, title) else names
        }

        /** "23 Dec", or "23 Dec 2026" once it's another year. */
        fun day(today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): String {
            val date = Instant.ofEpochMilli(removedAt).atZone(zone).toLocalDate()
            return (if (date.year == today.year) dayMonth else dayMonthYear).format(date)
        }
    }

    private val byId = entries.filter { it.songId != null }.associateBy { it.songId!! }
    private val byKey: Map<String, List<Entry>> =
        entries.flatMap { entry -> entry.keys.map { it to entry } }.groupBy({ it.first }, { it.second })

    val isEmpty: Boolean get() = entries.isEmpty()

    fun matches(track: Track): Boolean =
        !isEmpty && (track.id in byId || names(track).any { it in byKey } || (track.isYouTube && videoKeys(track.artist, track.title).any { it in byKey }))

    /** What [track] is on the list as; empty if it isn't on it. */
    fun entriesFor(track: Track): List<Entry> {
        if (isEmpty) return emptyList()
        val keys = if (track.isYouTube) names(track) + videoKeys(track.artist, track.title) else names(track)
        return (listOfNotNull(byId[track.id]) + keys.flatMap { byKey[it].orEmpty() }).distinct()
    }

    /** Those of [tracks] that aren't on the list yet, each song once (two copies of a song are one entry). */
    fun notListed(tracks: List<Track>): List<Track> {
        val seen = HashSet<String>()
        return tracks.distinctBy { it.id }.filter { track ->
            if (matches(track)) return@filter false
            val keys = names(track)
            val new = keys.none { it in seen }
            seen += keys
            new
        }
    }

    companion object {
        /** "Wooden Heart · Elvis Presley was removed for good on 23 Dec." */
        fun describe(entries: List<Entry>, today: LocalDate = LocalDate.now()): String {
            val one = entries.singleOrNull() ?: return "These ${entries.size} songs were removed for good."
            return "${one.title} · ${one.artist} was removed for good on ${one.day(today)}."
        }

        /** Works out [track]'s keys ahead of time, off the main thread (thousands of songs once playlists load). */
        fun warm(track: Track) {
            names(track)
            if (track.isYouTube) videoKeys(track.artist, track.title)
        }

        private fun names(track: Track): List<String> =
            if (track.artist == UNKNOWN_ARTIST) emptyList() else Everything.keys(track)

        private fun names(artist: String, title: String): Set<String> =
            if (artist == UNKNOWN_ARTIST) emptySet() else SongMatch.keys(artist, title).toSet()

        /** What a video's title and channel add to its plain artist and title; nothing for most playlist songs. */
        private fun videoKeys(artist: String, title: String): Set<String> = videoKeyCache.getOrPut(artist + '\u0001' + title) {
            TabletMatch.songKeys(Track(id = "", title = title, artist = artist, durationSec = 0)).toSet() - names(artist, title)
        }

        private val videoKeyCache = ConcurrentHashMap<String, Set<String>>()
        private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.UK)
        private val dayMonthYear = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK)
    }
}
