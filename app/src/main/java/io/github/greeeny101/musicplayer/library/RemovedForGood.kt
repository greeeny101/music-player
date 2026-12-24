package io.github.greeeny101.musicplayer.library

import io.github.greeeny101.musicplayer.data.SongListEntry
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
 * A song is on the list when it's the very song that was removed (its id), or the same song: **the song list's id
 * decides when both have one** (step 9b, the user's rule of 2026-12-24); when either has none, artist and title do, with
 * version words ignored ([SongMatch]), so every copy and version of it goes, ones added later included. A YouTube
 * video's title and channel are read as [TabletMatch] reads them. Songs with no artist match by id only: two "Track 1"s
 * with no artist aren't the same song.
 *
 * Never changed once made; [io.github.greeeny101.musicplayer.data.RemovedSongs] keeps the current one.
 */
class RemovedForGood(val entries: List<Entry> = emptyList()) {

    /**
     * One removed song, named as it was when it was removed. [songId]: the tablet song or video it was; [listId]: which
     * song of the owner's song list it is, if any.
     */
    data class Entry(
        val id: Long,
        val artist: String,
        val title: String,
        val removedAt: Long,
        val songId: String? = null,
        val listId: String? = null,
    ) {
        internal val names: Set<String> by lazy {
            val names = names(artist, title)
            if (songId?.startsWith("yt:") == true) names + videoKeys(artist, title) else names
        }

        /** The entry knowing which song of the owner's [songList] it is ([SongList.index]), if it's in there. */
        fun matchedTo(songList: Map<String, SongListEntry>): Entry {
            val ids = listOfNotNull(listId, videoListId(songId)).map(SongMatch::idKey)
            return copy(listId = (ids + names).firstNotNullOfOrNull(songList::get)?.listId ?: listId)
        }

        /** "23 Dec", or "23 Dec 2026" once it's another year. */
        fun day(today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): String {
            val date = Instant.ofEpochMilli(removedAt).atZone(zone).toLocalDate()
            return (if (date.year == today.year) dayMonth else dayMonthYear).format(date)
        }
    }

    private val byId = entries.filter { it.songId != null }.associateBy { it.songId!! }
    private val byListId: Map<String?, List<Entry>> = entries.filter { it.listId != null }.groupBy { it.listId }
    private val byName: Map<String, List<Entry>> =
        entries.flatMap { entry -> entry.names.map { it to entry } }.groupBy({ it.first }, { it.second })

    val isEmpty: Boolean get() = entries.isEmpty()

    fun matches(track: Track): Boolean =
        !isEmpty && (track.id in byId || track.listId in byListId || names(track).any { named(it, track) } ||
            (track.isYouTube && videoKeys(track.artist, track.title).any { named(it, track) }))

    /** Whether an entry called [name] is [track]: names don't count when both have the song list's id, which differ then. */
    private fun named(name: String, track: Track): Boolean = byName[name]?.any { it.mayBeByName(track) } == true

    private fun Entry.mayBeByName(track: Track): Boolean = listId == null || track.knownListId == null

    /** What [track] is on the list as; empty if it isn't on it. */
    fun entriesFor(track: Track): List<Entry> {
        if (isEmpty) return emptyList()
        val names = if (track.isYouTube) names(track) + videoKeys(track.artist, track.title) else names(track)
        val byNames = names.flatMap { byName[it].orEmpty() }.filter { it.mayBeByName(track) }
        return (listOfNotNull(byId[track.id]) + byListId[track.listId].orEmpty() + byNames).distinct()
    }

    /** Those of [tracks] that aren't on the list yet, each song once (two copies of a song are one entry). */
    fun notListed(tracks: List<Track>): List<Track> {
        val seen = HashMap<String, MutableSet<String?>>() // the ids of the songs taken so far, by name and by id
        return tracks.distinctBy { it.id }.filter { track ->
            if (matches(track)) return@filter false
            val id = track.knownListId
            val keys = listOfNotNull(id?.let(SongMatch::idKey)) + names(track)
            val new = keys.none { key -> seen[key]?.any { it == null || id == null || it == id } == true }
            keys.forEach { seen.getOrPut(it) { mutableSetOf() } += id }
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
            if (track.artist == UNKNOWN_ARTIST) emptyList() else Everything.names(track)

        /** The id the song list would give a removed video ("yt:<id>", or "yt:<id>@<start>-<end>" for a part). */
        private fun videoListId(songId: String?): String? {
            val video = songId?.takeIf { it.startsWith("yt:") }?.removePrefix("yt:") ?: return null
            return video.take(VIDEO_ID_LENGTH) + video.drop(VIDEO_ID_LENGTH).substringBefore('-')
        }

        private const val VIDEO_ID_LENGTH = 11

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
