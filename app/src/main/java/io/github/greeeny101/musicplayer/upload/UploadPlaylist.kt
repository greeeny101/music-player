package io.github.greeeny101.musicplayer.upload

import io.github.greeeny101.musicplayer.data.PlaylistSongEntity
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.playlists.PlaylistEntries

/**
 * The playlist made from a phone's folder (phase 7): it has every ticked song from the start, in the folder's order.
 * One still to come is saved under a mark of its own ([mark]) instead of a tablet song's id; it isn't shown, played or
 * looked for on YouTube, and gets its id when it arrives. The marks are also how an upload that was stopped is
 * recognised when the same folder is picked again. Plain Kotlin, so it can be tested.
 */
object UploadPlaylist {

    /** What a song still to come is saved under: which file on the phone it is. */
    fun mark(song: UploadMatch.Song): String = "${PlaylistEntries.UPLOAD}${song.sizeBytes}:${song.path}"

    /**
     * Songs whose files are on the tablet though their playlist still waits for them: the last to arrive before
     * MusicPlayer was closed. Mark → tablet song.
     */
    fun arrivedUnnoticed(rows: List<PlaylistSongEntity>, library: List<Track>): Map<String, String> {
        val waiting = rows.distinctBy { it.songId }.mapNotNull { row ->
            val (size, path) = row.songId.removePrefix(PlaylistEntries.UPLOAD).split(':', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
            // Without a length, only the very same file counts.
            row.songId to UploadMatch.Song(path, size.toLongOrNull() ?: return@mapNotNull null, row.title, row.artist)
        }
        val answers = UploadMatch(library).check(waiting.map { it.second })
        return waiting.zip(answers).mapNotNull { (song, answer) -> answer.tabletId?.let { song.first to it } }.toMap()
    }

    /** The playlist's entries for the songs of [ticked] (indexes in [songs]). */
    fun entries(songs: List<UploadMatch.Song>, answers: List<UploadMatch.Answer>, ticked: Set<Int>): List<PlaylistEntries.Entry> =
        songs.indices.filter { it in ticked && answers[it].kind != UploadMatch.Kind.REPEAT }.map { i ->
            PlaylistEntries.Entry(
                songId = answers[i].tabletId ?: mark(songs[i]),
                title = answers[i].title,
                artist = answers[i].artist,
                path = songs[i].path,
            )
        }

    /** Those of [entries] that aren't in a playlist yet. [shown]: the ids it shows, which may differ from the saved ones. */
    fun notIn(rows: List<PlaylistSongEntity>, shown: Collection<String>, entries: List<PlaylistEntries.Entry>): List<PlaylistEntries.Entry> {
        val known = rows.mapTo(HashSet(shown)) { it.songId }
        return entries.filter { it.songId !in known }
    }

    /**
     * An upload carried on with: the songs keep their places. One that arrived last time without being noticed gets its
     * tablet copy, one that isn't sent after all (unticked now, or gone from the phone) leaves, and [entries] that
     * weren't in the playlist go at the end.
     */
    fun resume(rows: List<PlaylistSongEntity>, shown: Collection<String>, entries: List<PlaylistEntries.Entry>): List<PlaylistSongEntity> {
        val byPath = entries.associateBy { it.path }
        val kept = rows.mapNotNull { row ->
            if (!row.songId.startsWith(PlaylistEntries.UPLOAD)) return@mapNotNull row
            byPath[row.path]?.let { PlaylistSongEntity.of(it, row.playlistId, row.position) }
        }
        return kept + notIn(kept, shown, entries).map { PlaylistSongEntity.of(it, 0, 0) }
    }

    /**
     * Which songs start without a tick when an upload is carried on with: the ones that were left out last time (they
     * aren't in the playlist, by where they are in the folder or by their tablet copy).
     */
    fun leftOut(
        songs: List<UploadMatch.Song>,
        answers: List<UploadMatch.Answer>,
        rows: List<PlaylistSongEntity>,
        shown: Collection<String>,
    ): Set<Int> {
        val paths = rows.mapNotNullTo(HashSet()) { it.path }
        val ids = rows.mapTo(HashSet(shown)) { it.songId }
        return songs.indices.filterTo(HashSet()) { songs[it].path !in paths && answers[it].tabletId !in ids }
    }
}
