package io.github.greeeny101.musicplayer.library

import io.github.greeeny101.musicplayer.model.Decade
import io.github.greeeny101.musicplayer.model.Track

/**
 * How the Library's song list is sorted (decided 2026-12-21): tap any column's heading to sort by it, and
 * again to reverse it. Plain Kotlin, so it can be tested.
 *
 * - **Artist** ignores a leading "The", so The Killers file under K.
 * - **Year** goes by decade, then year; a song with only a decade comes after that decade's dated songs.
 * - **Time** starts shortest first; **Added** starts newest first; the others A–Z / oldest first.
 * - Songs with no year, no genre, or no known date added, stay at the end either way round.
 * - Ties go by title, then artist, always A–Z.
 */
data class LibrarySort(val column: Column = Column.TITLE, val descending: Boolean = false) {

    enum class Column(val label: String, val startsDescending: Boolean = false) {
        TITLE("Title"),
        ARTIST("Artist"),
        YEAR("Year"),
        GENRE("Genre"),
        TIME("Time"),
        ADDED("Added", startsDescending = true),
    }

    /** What tapping [tapped]'s heading does: reverse this column, or switch to [tapped] its usual way round. */
    fun tap(tapped: Column): LibrarySort =
        if (tapped == column) copy(descending = !descending) else LibrarySort(tapped, tapped.startsDescending)

    fun sort(songs: List<Track>): List<Track> {
        val main: Comparator<Track> = when (column) {
            Column.TITLE -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.title }
            Column.ARTIST -> compareBy(String.CASE_INSENSITIVE_ORDER) { artistSortName(it.artist) }
            Column.YEAR -> compareBy<Track> { it.decade.ordinal }.thenBy { it.year ?: Int.MAX_VALUE }
            Column.GENRE -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.effectiveGenre.orEmpty() }
            Column.TIME -> compareBy { it.durationSec }
            Column.ADDED -> compareBy { it.addedAt }
        }
        val known: (Track) -> Boolean = when (column) {
            Column.YEAR -> { t -> t.decade != Decade.UNKNOWN }
            Column.GENRE -> { t -> t.effectiveGenre != null }
            Column.ADDED -> { t -> t.addedAt > 0 }
            else -> { _ -> true }
        }
        val ties = compareBy<Track, String>(String.CASE_INSENSITIVE_ORDER) { it.title }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { artistSortName(it.artist) }
        val ordered = (if (descending) main.reversed() else main).then(ties)
        val (withValue, without) = songs.partition(known)
        return withValue.sortedWith(ordered) + without.sortedWith(ties)
    }

    /** Saved in Settings as e.g. "ARTIST:desc". */
    fun encode(): String = column.name + if (descending) ":desc" else ":asc"

    companion object {
        fun decode(text: String?): LibrarySort {
            val parts = text?.split(':') ?: return LibrarySort()
            val column = Column.entries.find { it.name == parts[0] } ?: return LibrarySort()
            return LibrarySort(column, parts.getOrNull(1) == "desc")
        }

        /** "The Killers" sorts as "Killers"; "The The" and "The" stay as they are. */
        fun artistSortName(artist: String): String {
            val trimmed = artist.trim()
            if (!trimmed.startsWith("the ", ignoreCase = true)) return trimmed
            val rest = trimmed.substring(4).trimStart()
            return if (rest.isEmpty() || rest.equals("the", ignoreCase = true)) trimmed else rest
        }
    }
}
