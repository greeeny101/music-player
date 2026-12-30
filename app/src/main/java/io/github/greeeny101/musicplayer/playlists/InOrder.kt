package io.github.greeeny101.musicplayer.playlists

import io.github.greeeny101.musicplayer.model.Track

/**
 * A playlist started with its Play button: every song in the playlist's own order, then round again. Staff picked it
 * by hand, so the faders and skipped genres don't apply (decided 2026-12-30: a football playlist dated 2009 hardly
 * played in a mix with the 2000s Off). Only hidden songs are left out. Shuffle follows the mix, in MixEngine.
 */
object InOrder {

    /** The place in [pool] of the next song from [cursor] on, starting again after the last; null if there's none. */
    fun next(pool: List<Track>, cursor: Int, exclude: Set<String>): Int? =
        pool.indices.asSequence()
            .map { (cursor + it) % pool.size }
            .firstOrNull { !pool[it].hidden && pool[it].id !in exclude }
}
