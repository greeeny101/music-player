package io.github.greeeny101.musicplayer.playback

import io.github.greeeny101.musicplayer.model.QueueItem
import io.github.greeeny101.musicplayer.model.Track

/**
 * The songs played, newest last: what Previous goes back to, and what the mix keeps its distance from.
 *
 * Previous goes back whatever the source is now, as a song asked for or skipped by mistake is in no source. The
 * exception (decided 2026-12-26) is playlists kept out of Everything, whose songs only play when their playlist is the
 * source or somebody asks for one: once the source has changed, Previous passes over the ones from before
 * ([passOver]). One asked for after that is gone back to like any other.
 */
class PlayedSongs(private val size: Int) {
    private val songs = ArrayDeque<QueueItem>()

    /** Queue keys of songs from before the source changed that no longer belong. */
    private val passedOver = HashSet<Long>()

    fun add(song: QueueItem) {
        songs.addLast(song)
        if (songs.size > size) passedOver -= songs.removeFirst().key
    }

    /**
     * The source has changed: of the songs played so far, and [current], which joins them when it ends, those that
     * [leftOut] says yes to are passed over from now on. The others, passed over before or not, aren't.
     */
    fun passOver(current: QueueItem?, leftOut: (Track) -> Boolean) {
        passedOver.clear()
        (songs + listOfNotNull(current)).forEach { if (leftOut(it.track)) passedOver += it.key }
    }

    fun isPassedOver(song: QueueItem): Boolean = song.key in passedOver

    /** Takes out the song Previous goes back to; null when there's none. */
    fun back(): QueueItem? {
        val i = songs.indexOfLast { it.key !in passedOver }
        return if (i < 0) null else songs.removeAt(i)
    }

    fun remove(which: (Track) -> Boolean) {
        songs.removeAll { which(it.track) }
    }

    fun find(key: Long): QueueItem? = songs.lastOrNull { it.key == key }

    fun last(count: Int): List<QueueItem> = songs.takeLast(count)
}
