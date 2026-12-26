package io.github.greeeny101.musicplayer.upload

import io.github.greeeny101.musicplayer.data.SongListEntry
import io.github.greeeny101.musicplayer.library.SongList
import io.github.greeeny101.musicplayer.library.SongMatch
import io.github.greeeny101.musicplayer.mix.Everything
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.UNKNOWN_ARTIST
import kotlin.math.abs

/**
 * Which of a phone's songs the tablet needs (phase 7, decided 2026-12-26), from what the phone's page read in the files,
 * before anything is sent. Plain Kotlin, so it can be tested.
 *
 * A song is **already here** when the tablet has the very same file, or the same song (by the song list's id, else by
 * artist and title) of about the same length. Names ignore Live and Remix, so the length decides: more than
 * [SAME_LENGTH_SEC] apart is **another version**, sent and kept beside the tablet's. When it can't be told (no names
 * in the file, or no length) the song is sent. When the tablet has several copies, the companion's is the one used.
 */
class UploadMatch(library: List<Track>, private val songList: Map<String, SongListEntry> = emptyMap()) {

    /** A song file on the phone, as its page read it. */
    data class Song(
        /**
         * Where it is in the folder picked, starting with that folder's name ("Friday Disco/01 Venus.mp3"), or just the
         * file's name for songs picked one by one. With the size it says which file it is when it's picked again.
         */
        val path: String,
        val sizeBytes: Long,
        /** The names in the file, null when it has none. */
        val title: String? = null,
        val artist: String? = null,
        /** Null when the phone couldn't tell. */
        val seconds: Int? = null,
        /** The song list's id, in a copy made by the companion (step 9b). */
        val listId: String? = null,
    ) {
        val fileName: String get() = path.substringAfterLast('/')
    }

    enum class Kind {
        /** The tablet has it: nothing to send. */
        HERE,
        SEND,

        /** The tablet has the song, but another version of it. */
        OTHER_VERSION,

        /** No names in the file, or no length to compare: it may be on the tablet already. */
        UNSURE,

        /** The same song as an earlier one of the phone's: left out. */
        REPEAT;

        val toSend: Boolean get() = this == SEND || this == OTHER_VERSION || this == UNSURE
    }

    data class Answer(
        val kind: Kind,
        /** The tablet's own names for a song it has; else the file's, or its name. */
        val title: String,
        val artist: String?,
        /** The tablet's copy, for [Kind.HERE]. */
        val tabletId: String? = null,
        /** For [Kind.OTHER_VERSION]: seconds longer than the tablet's (less than 0: shorter). */
        val longerBy: Int? = null,
    )

    private val songs = library.filter { !it.isYouTube && it.uri != null }
    private val byFile: Map<Pair<String, Long>, List<Track>> = songs.filter { it.fileName.isNotEmpty() }.groupBy { fileKey(it.fileName, it.sizeBytes) }
    private val byIdInFile: Map<String?, Track> = songs.filter { it.hasIdInFile }.associateBy { it.listId }

    /** Every copy of a song, by each of its keys. */
    private val byKey: Map<String, List<Track>> = songs.flatMap { track -> Everything.keys(track).map { it to track } }.groupBy({ it.first }, { it.second })

    /** An answer for each of [offered], in the same order. */
    fun check(offered: List<Song>): List<Answer> {
        val here = HashSet<String>()
        val files = HashSet<Pair<Pair<String, Long>, String>>()
        val lengths = HashMap<String, MutableList<Int>>() // of the songs to send so far, by key
        return offered.map { song ->
            val (artist, title) = SongMatch.artistAndTitle(song.artist, song.title?.trim()?.ifEmpty { null } ?: song.fileName.substringBeforeLast('.'))
            val keys = keysOf(song, artist, title)
            val answer = answer(song, artist, title, keys)
            val repeat = when {
                !files.add(fileKey(song.fileName, song.sizeBytes) to SongMatch.norm(song.title.orEmpty())) -> true
                answer.tabletId != null -> !here.add(answer.tabletId)
                song.seconds == null -> false
                else -> keys.any { key -> lengths[key]?.any { sameLength(it, song.seconds) } == true }
            }
            if (repeat) return@map answer.copy(kind = Kind.REPEAT)
            if (answer.kind.toSend && song.seconds != null) keys.forEach { lengths.getOrPut(it) { mutableListOf() } += song.seconds }
            answer
        }
    }

    private fun answer(song: Song, artist: String?, title: String, keys: List<String>): Answer {
        fun here(track: Track) = Answer(Kind.HERE, track.title, track.artist.takeIf { it != UNKNOWN_ARTIST }, tabletId = track.id)
        val sameFile = byFile[fileKey(song.fileName, song.sizeBytes)]?.find { agree(song.title, it.title) }
        (sameFile ?: song.listId?.let(byIdInFile::get))?.let { return here(it) }

        val copies = keys.flatMap { byKey[it].orEmpty() }.distinctBy { it.id }
        if (copies.isEmpty()) return Answer(if (artist == null) Kind.UNSURE else Kind.SEND, title, artist)
        val known = copies.filter { it.durationSec > 0 }
        if (song.seconds == null || known.isEmpty()) return Answer(Kind.UNSURE, title, artist)
        fun apart(track: Track) = abs(song.seconds - track.durationSec)
        known.filter { sameLength(it.durationSec, song.seconds) }
            .minWithOrNull(compareBy({ !it.hasIdInFile }, { it.hidden }, ::apart))
            ?.let { return here(it) }
        return Answer(Kind.OTHER_VERSION, title, artist, longerBy = song.seconds - known.minBy(::apart).durationSec)
    }

    /** By the song list's id (the file's, or the list's for its names), then by artist and title. */
    private fun keysOf(song: Song, artist: String?, title: String): List<String> {
        val listed = SongList.find(songList, song.listId, artist, title)?.listId
        return listOfNotNull(song.listId, listed).distinct().map(SongMatch::idKey) + SongMatch.keys(artist, title)
    }

    /** The name as it's saved here: the phone's may have a character the tablet's files can't. */
    private fun fileKey(name: String, size: Long) = UploadStore.safeName(name).lowercase() to size

    /**
     * Two songs called "1.mp3" can have the very same size, so a title in the file has to agree. One with no Latin
     * letters says nothing here ([SongMatch.norm] leaves none of it).
     */
    private fun agree(title: String?, tablets: String): Boolean {
        val a = SongMatch.norm(title.orEmpty())
        val b = SongMatch.norm(tablets)
        return a.isEmpty() || b.isEmpty() || a == b
    }

    private fun sameLength(a: Int, b: Int) = abs(a - b) <= SAME_LENGTH_SEC

    companion object {
        /** Two files of one song can be a few seconds apart: silence at the end, another pressing. */
        const val SAME_LENGTH_SEC = 10
    }
}
