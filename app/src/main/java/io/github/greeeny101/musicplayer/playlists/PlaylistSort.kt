package io.github.greeeny101.musicplayer.playlists

import io.github.greeeny101.musicplayer.library.LibrarySort
import io.github.greeeny101.musicplayer.model.Track

/**
 * How an opened playlist's songs are shown (decided 2026-12-21): tap a heading to sort by it, again to reverse,
 * as in the Library. **Only the view changes**: Play and the saved order stay the playlist's own, "#" goes back
 * to it, and songs can only be dragged in that order. Each playlist opens in its own order.
 *
 * Title, Artist, Year, Genre (added 2026-12-22) and Time follow the Library's rules ([LibrarySort]; songs with no
 * genre come last). "Source" (called "Plays from" until 2026-12-22) groups the songs
 * Tablet, YouTube, Not found yet, Not on YouTube, each group in the playlist's order.
 */
data class PlaylistSort(val column: Column = Column.PLACE, val descending: Boolean = false) {

    enum class Column(val label: String, val library: LibrarySort.Column? = null) {
        PLACE("#"),
        TITLE("Title", LibrarySort.Column.TITLE),
        ARTIST("Artist", LibrarySort.Column.ARTIST),
        YEAR("Year", LibrarySort.Column.YEAR),
        GENRE("Genre", LibrarySort.Column.GENRE),
        FROM("Source"),
        TIME("Time", LibrarySort.Column.TIME),
    }

    /** The playlist's own order, the only one songs can be dragged in. */
    val inPlaylistOrder: Boolean get() = column == Column.PLACE && !descending

    fun tap(tapped: Column): PlaylistSort = if (tapped == column) copy(descending = !descending) else PlaylistSort(tapped)

    /** [songs] in the playlist's order, sorted; [fromRank] places a song in the "Source" order. */
    fun sort(songs: List<Track>, fromRank: (Track) -> Int): List<Track> {
        column.library?.let { return LibrarySort(it, descending).sort(songs) }
        return when (column) {
            Column.FROM -> songs.sortedBy { if (descending) -fromRank(it) else fromRank(it) }
            else -> if (descending) songs.reversed() else songs
        }
    }
}
