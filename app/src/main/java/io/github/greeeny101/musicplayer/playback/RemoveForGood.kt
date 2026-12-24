package io.github.greeeny101.musicplayer.playback

import io.github.greeeny101.musicplayer.data.RemovedSongs
import io.github.greeeny101.musicplayer.library.RemovedForGood
import io.github.greeeny101.musicplayer.model.Track

/**
 * Remove for good and its Undo, the same from the tablet's screens and a phone (decided 2026-12-23): the songs go
 * on the list ([RemovedSongs]), leave Up Next, and one that's playing makes way for the next song. No question is
 * asked, so [undo] puts everything back as it was. Use it from the main thread only.
 */
class RemoveForGood(private val songs: RemovedSongs, private val queue: QueueController) {

    /** [token] is for [undo]; [text] says what happened. */
    data class Done(val token: Long, val text: String)

    private class Removal(val titles: List<String>, val entries: List<RemovedForGood.Entry>, val dropped: QueueController.Dropped)

    /** The last few, so an Undo tapped late on a phone still finds its own. */
    private val removals = object : LinkedHashMap<Long, Removal>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Removal>?) = size > KEPT
    }

    // From the clock, so a phone's old Undo can't match a new removal after the app restarts.
    private var nextToken = System.currentTimeMillis()

    suspend fun remove(tracks: List<Track>): Done {
        val entries = songs.add(tracks)
        // A song already on the list (it was playing "once anyway") still leaves Up Next.
        val list = songs.now
        val just = RemovedForGood(tracks.flatMapTo(LinkedHashSet(), list::entriesFor).toList())
        val token = nextToken++
        removals[token] = Removal(tracks.map { it.title }, entries, queue.dropRemoved(just))
        return Done(token, "Removed ${name(tracks.map { it.title })} for good")
    }

    /** Puts back what [remove] did; returns what to say. */
    suspend fun undo(token: Long): String {
        val removal = removals.remove(token) ?: return "That has been put back already"
        songs.putBack(removal.entries)
        val playsNext = queue.putBackDropped(removal.dropped)
        val back = "${name(removal.titles)} ${if (removal.titles.size == 1) "is" else "are"} back"
        return if (playsNext && removal.titles.size == 1) "$back, and plays next" else back
    }

    private fun name(titles: List<String>) = titles.singleOrNull() ?: "${titles.size} songs"

    private companion object {
        const val KEPT = 20
    }
}
