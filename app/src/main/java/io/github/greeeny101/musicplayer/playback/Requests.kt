package io.github.greeeny101.musicplayer.playback

import io.github.greeeny101.musicplayer.model.QueueItem
import io.github.greeeny101.musicplayer.model.Track

/** Play now, Next (top of Up Next) or Queue (bottom of Up Next), from the tablet or a phone. */
enum class RequestAction { PLAY_NOW, NEXT, QUEUE }

/**
 * Putting requested songs into Up Next without a song appearing twice (decided 2026-12-19):
 * - a song not in Up Next goes at the top (Play next, Play now) or at the bottom (Add to queue);
 * - a song already in Up Next isn't added again: it's marked as a request, and Play next / Play now
 *   move it to the top. Add to queue leaves it where it is, since it's coming up anyway;
 * - the song playing now isn't added again either: it's marked as a request.
 */
object Requests {

    data class Outcome(
        val current: QueueItem?,
        val upNext: List<QueueItem>,
        /** New to Up Next. */
        val added: Int = 0,
        /** Already in Up Next, moved to the top. */
        val moved: Int = 0,
        /** Already in Up Next as a random song: now a request, in the same place. */
        val marked: Int = 0,
        /** Already a request in Up Next: nothing changed. */
        val unchanged: Int = 0,
        /** The song playing now was asked for. */
        val playing: Boolean = false,
    )

    fun insert(
        current: QueueItem?,
        upNext: List<QueueItem>,
        tracks: List<Track>,
        atFront: Boolean,
        newKey: () -> Long,
    ): Outcome {
        val currentId = current?.track?.id
        val wanted = tracks.distinctBy { it.id }
        val playing = currentId != null && wanted.any { it.id == currentId }
        val asked = wanted.filterNot { it.id == currentId }
        val list = upNext.toMutableList()
        var added = 0
        var moved = 0
        var marked = 0
        var unchanged = 0
        if (atFront) {
            val top = asked.map { track ->
                // Keeping the song's key means the player doesn't reload it if it was already next.
                val existing = list.firstOrNull { it.track.id == track.id }
                list.removeAll { it.track.id == track.id }
                if (existing != null) {
                    moved++
                    existing.copy(isRequest = true)
                } else {
                    added++
                    QueueItem(newKey(), track, isRequest = true)
                }
            }
            list.addAll(0, top)
        } else {
            for (track in asked) {
                val i = list.indexOfFirst { it.track.id == track.id }
                if (i < 0) {
                    added++
                    list += QueueItem(newKey(), track, isRequest = true)
                    continue
                }
                val kept = list[i]
                if (kept.isRequest) unchanged++ else marked++
                list[i] = kept.copy(isRequest = true)
                list.removeAll { it.track.id == track.id && it.key != kept.key }
            }
        }
        return Outcome(
            current = if (playing) current?.copy(isRequest = true) else current,
            upNext = list,
            added = added,
            moved = moved,
            marked = marked,
            unchanged = unchanged,
            playing = playing,
        )
    }

    /**
     * Moves the song with [key] to [toIndex] in Up Next: dragged on the tablet, or "move to top" on a phone.
     * A random song that's moved becomes a request (decided 2026-12-21), so moving a fader won't replace it.
     * Null if the song isn't in Up Next any more (it may have started playing meanwhile).
     */
    fun move(upNext: List<QueueItem>, key: Long, toIndex: Int): List<QueueItem>? {
        val from = upNext.indexOfFirst { it.key == key }
        if (from < 0) return null
        val list = upNext.toMutableList()
        val item = list.removeAt(from)
        list.add(toIndex.coerceIn(0, list.size), item.copy(isRequest = true))
        return list
    }

    /**
     * Says what a request did, including songs that were already in Up Next or playing, e.g. "Faith will
     * play next". [musicPlaying] is whether music is playing now. Shown on the tablet and the phone page.
     */
    fun describe(titles: List<String>, r: Outcome, next: Boolean, musicPlaying: Boolean): String {
        val onNow = if (musicPlaying) "is playing now" else "is the current song"
        if (titles.size == 1) {
            val title = titles.first()
            return when {
                r.playing -> "$title $onNow"
                r.moved > 0 -> "$title was already in Up Next, so it moved to the top"
                r.marked > 0 -> "$title was already in Up Next, so it's now marked as a request"
                r.unchanged > 0 -> "$title is already requested in Up Next"
                next -> "$title will play next"
                else -> "$title added to the end of Up Next"
            }
        }
        val already = r.moved + r.marked + r.unchanged
        val parts = buildList {
            if (next && r.added + r.moved > 0) add("${songs(r.added + r.moved)} will play next")
            if (!next && r.added > 0) add("${songs(r.added)} added to the end of Up Next")
            if (already > 0) add(if (already == 1) "1 was already there" else "$already were already there")
            if (r.playing) add("1 $onNow")
        }
        return parts.joinToString(", ").replaceFirstChar { it.uppercase() }
    }

    private fun songs(count: Int) = if (count == 1) "1 song" else "$count songs"
}
