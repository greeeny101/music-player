package io.github.greeeny101.musicplayer.playlists

import io.github.greeeny101.musicplayer.data.PlaylistSongEntity
import io.github.greeeny101.musicplayer.library.SongMatch
import java.time.LocalDate

/** Rules for playlists that don't need Android: kept-out dates and changing a playlist's order. */
object PlaylistRules {

    /**
     * Saved playlist songs with no year get one from the song list ([yearOf] by artist and title), e.g. after a
     * newer song list from the combiner is imported (decided 2026-12-21). A year already there is never changed.
     * Null when nothing changed.
     */
    fun fillYears(entries: List<PlaylistSongEntity>, yearOf: (artist: String?, title: String?) -> Int?): List<PlaylistSongEntity>? {
        var changed = false
        val filled = entries.map { entry ->
            if (entry.year != null || entry.title.isNullOrBlank()) return@map entry
            val year = yearOf(entry.artist, entry.title) ?: return@map entry
            changed = true
            entry.copy(year = year)
        }
        return filled.takeIf { changed }
    }

    /**
     * When a playlist's songs are imported again ([rows], e.g. a newer song list or Replace): a song the new file
     * has no video for keeps the video found or chosen earlier ([before], by song id), or its "Not on YouTube"
     * mark, so it isn't searched for again. A video in the new file wins.
     */
    fun keepFound(rows: List<PlaylistSongEntity>, before: List<PlaylistSongEntity>): List<PlaylistSongEntity> {
        if (before.isEmpty()) return rows
        val old = before.associateBy { it.songId }
        return rows.map { row ->
            val was = old[row.songId]
            when {
                row.videoId != null || was == null -> row
                was.videoId != null -> row.copy(videoId = was.videoId, startSec = was.startSec, endSec = was.endSec, kind = was.kind)
                was.kind == PlaylistEntries.NOT_ON_YOUTUBE -> row.copy(kind = PlaylistEntries.NOT_ON_YOUTUBE)
                else -> row
            }
        }
    }

    /**
     * Staff chose a video for [song] in a playlist: which of the song list's songs ([songList], by song id) get it too.
     * Those are the same song, when the list has no video for it (not found yet, or not on YouTube) or plays the same
     * video that was just replaced. A song the list has another video for is left alone: that one may be fine.
     */
    fun alsoChosen(song: PlaylistSongEntity, songList: List<PlaylistSongEntity>): List<String> {
        val names = SongMatch.keys(song.artist, song.title).toSet()
        return songList.filter { row ->
            row.songId == song.songId ||
                if (row.videoId == null) {
                    SongMatch.keys(row.artist, row.title).any { it in names }
                } else {
                    row.videoId == song.videoId && (row.startSec ?: 0) == (song.startSec ?: 0)
                }
        }.map { it.songId }
    }

    /** A day of the year as month × 100 + day: 1201 is 1 December. */
    fun dayOf(date: LocalDate): Int = date.monthValue * 100 + date.dayOfMonth

    /**
     * Whether [today] is within a kept-out playlist's "joins Everything" dates, both days included. The range may
     * cross New Year (1215 to 106: 15 December to 6 January). No dates: never.
     */
    fun inDates(from: Int?, to: Int?, today: Int): Boolean {
        if (from == null || to == null) return false
        return if (from <= to) today in from..to else today >= from || today <= to
    }

    /**
     * A playlist's saved order after staff reordered the songs they can see. Songs not on the tablet now are
     * kept (in case they come back) at their old places; the visible ones fill the other places in [shownOrder].
     */
    fun reorder(saved: List<String>, shownOrder: List<String>): List<String> {
        val shown = shownOrder.toSet()
        val next = shownOrder.iterator()
        return saved.map { if (it in shown && next.hasNext()) next.next() else it }
    }

    /** Moves the song at [from] to [to] (indexes in [list]). */
    fun <T> move(list: List<T>, from: Int, to: Int): List<T> {
        if (from !in list.indices || to !in list.indices || from == to) return list
        return list.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** "1 Dec" for 1201. */
    fun dayLabel(day: Int): String = "${day % 100} ${MONTHS.getOrElse(day / 100 - 1) { "?" }}"

    val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    /** Days in each month (29 for February, so 29 Feb can be chosen). */
    fun daysIn(month: Int): Int = when (month) {
        2 -> 29
        4, 6, 9, 11 -> 30
        else -> 31
    }
}
