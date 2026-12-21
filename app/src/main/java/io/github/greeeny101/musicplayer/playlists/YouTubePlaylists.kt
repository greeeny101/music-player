package io.github.greeeny101.musicplayer.playlists

import io.github.greeeny101.musicplayer.data.PlaylistSongEntity
import io.github.greeeny101.musicplayer.youtube.TabletMatch
import io.github.greeeny101.musicplayer.youtube.YouTubeLinks

/**
 * Importing a YouTube playlist as a tablet copy (step 6d, decided 2026-12-21). Plain Kotlin, so it can be tested.
 *
 * - Each video becomes a song: artist and title from the video's title or channel ([TabletMatch] rules), the year
 *   from the song list, else a year in brackets in the title. The video plays unless the tablet has the song
 *   (worked out each time, as in every playlist).
 * - Private, deleted and blocked videos, and ones that can't play in other apps, are left out.
 * - Videos over 15 minutes (mixes, whole albums) only play by hand.
 * - Each song remembers its video in [PlaylistSongEntity.path] (the watch link), so an update can still tell
 *   which songs came from which video after a gone video has become a song to find.
 * - Updates add videos new on YouTube at the end and drop ones removed on YouTube; the tablet's order and its
 *   own edits stay.
 */
object YouTubePlaylists {

    /** Over this, a video only plays when chosen by hand. */
    const val LONG_SECONDS = 15 * 60

    enum class Status { OK, PRIVATE_OR_DELETED, NOT_EMBEDDABLE, BLOCKED_HERE }

    /** One video of the playlist, as YouTube lists it. [seconds] is null when YouTube didn't say. */
    data class Item(
        val videoId: String,
        val title: String,
        val channel: String,
        val seconds: Int? = null,
        val status: Status = Status.OK,
    )

    data class Converted(
        val entries: List<PlaylistEntries.Entry>,
        /** Kept, but only played by hand. */
        val longVideos: Int,
        /** Left out, by why. */
        val leftOut: Map<Status, Int>,
        /** Videos in the playlist more than once, kept once. */
        val repeats: Int,
    )

    /**
     * The songs of a playlist's [items], in order.
     * @param yearOf the song list's year for an artist and title, or null when it doesn't have the song
     */
    fun convert(items: List<Item>, thisYear: Int, yearOf: (artist: String, title: String) -> Int?): Converted {
        val seen = HashSet<String>()
        val entries = mutableListOf<PlaylistEntries.Entry>()
        val leftOut = mutableMapOf<Status, Int>()
        var long = 0
        var repeats = 0
        for (item in items) {
            if (item.status != Status.OK) {
                leftOut.merge(item.status, 1, Int::plus)
                continue
            }
            if (!seen.add(item.videoId)) {
                repeats++
                continue
            }
            val guesses = TabletMatch.guesses(item.title, item.channel).filter { (a, t) -> a.isNotBlank() && t.isNotBlank() }
            val known = guesses.firstNotNullOfOrNull { (a, t) -> yearOf(a, t)?.let { Triple(a, t, it) } }
            val (artist, title) = known?.let { it.first to it.second } ?: guesses.firstOrNull() ?: (item.channel to item.title)
            val isLong = (item.seconds ?: 0) > LONG_SECONDS
            if (isLong) long++
            entries += PlaylistEntries.Entry(
                songId = "yt:${item.videoId}",
                title = title,
                artist = artist,
                year = known?.third ?: yearInTitle(item.title, thisYear),
                videoId = item.videoId,
                kind = if (isLong) PlaylistEntries.WHOLE_VIDEO else null,
                path = watchLink(item.videoId),
            )
        }
        return Converted(entries, long, leftOut, repeats)
    }

    /** "Africa (1982)" or "[1982]" -> 1982; a year on its own in brackets, from 1950 to this year. */
    fun yearInTitle(title: String, thisYear: Int): Int? =
        Regex("""[(\[]\s*((?:19|20)\d\d)\s*[)\]]""").findAll(title)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .firstOrNull { it in 1950..thisYear }

    fun watchLink(videoId: String) = "https://www.youtube.com/watch?v=$videoId"

    /** The video a saved song came from: its watch link, else its video. */
    fun sourceVideo(row: PlaylistSongEntity): String? = row.path?.let { YouTubeLinks.video(it)?.id } ?: row.videoId

    /** What changed on YouTube since [seen]: videos [added] (in YouTube's order) and [removed]. */
    data class Change(val added: List<String>, val removed: Set<String>) {
        val isEmpty: Boolean get() = added.isEmpty() && removed.isEmpty()
    }

    /** [now] is every video YouTube lists now, including ones left out (so they don't count as new later). */
    fun change(seen: Collection<String>, now: List<String>): Change {
        val before = seen.toSet()
        val nowSet = now.toSet()
        return Change(now.filter { it !in before }.distinct(), before - nowSet)
    }

    /**
     * The tablet copy after an update: songs whose video was [removed] on YouTube go; [added] songs go at the end
     * (unless the copy already has their video). The rest, and their order, stay as staff left them.
     */
    fun applyUpdate(rows: List<PlaylistSongEntity>, added: List<PlaylistEntries.Entry>, removed: Set<String>): List<PlaylistSongEntity> {
        val kept = rows.filterNot { sourceVideo(it) in removed }
        val have = kept.mapNotNullTo(HashSet()) { sourceVideo(it) }
        val playlistId = rows.firstOrNull()?.playlistId ?: 0
        val extra = added.filter { e -> e.videoId != null && have.add(e.videoId) }
        return (kept + extra.map { PlaylistSongEntity.of(it, playlistId, 0) }).mapIndexed { i, row -> row.copy(position = i) }
    }

    /** "3 new, 1 removed". */
    fun changeText(new: Int, removed: Int): String = listOfNotNull(
        if (new > 0) "$new new" else null,
        if (removed > 0) "$removed removed" else null,
    ).joinToString(", ")
}
