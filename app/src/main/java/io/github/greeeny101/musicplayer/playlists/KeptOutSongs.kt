package io.github.greeeny101.musicplayer.playlists

import io.github.greeeny101.musicplayer.library.RemovedForGood
import io.github.greeeny101.musicplayer.mix.Everything
import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.model.Track

/**
 * What deleting a kept-out playlist lets go (decided 2026-12-28): the playlist is all that keeps its songs out of
 * Everything, so staff are asked first, and may remove the songs for good instead.
 *
 * [songs]: those only this playlist holds back, so not the ones another kept-out playlist has too, nor the ones
 * already removed for good. Songs that aren't in the song list yet count: they may be after its next update.
 * [elsewhere]: how many of them ordinary playlists have as well, and would lose if they were removed for good.
 */
class KeptOutSongs(val songs: List<Track>, val elsewhere: Int) {

    companion object {
        fun of(playlist: Playlist, playlists: List<Playlist>, library: List<Track>, removed: RemovedForGood = RemovedForGood()): KeptOutSongs {
            if (!playlist.keptOut) return KeptOutSongs(emptyList(), 0)
            val byId = library.associateBy { it.id }
            fun tracks(of: Playlist) = of.trackIds.mapNotNull { of.track(it, byId) }
            fun keysOf(others: List<Playlist>) = others.flatMapTo(HashSet()) { p -> tracks(p).flatMap { Everything.keys(it) + it.id } }
            fun Track.isIn(keys: Set<String>) = id in keys || Everything.keys(this).any { it in keys }

            val (out, ordinary) = playlists.filter { it.id != playlist.id && !it.isSongList }.partition { it.keptOut }
            val heldAnyway = keysOf(out)
            val songs = tracks(playlist).distinctBy { it.id }.filterNot { it.isIn(heldAnyway) || removed.matches(it) }
            val inOrdinary = keysOf(ordinary)
            return KeptOutSongs(songs, songs.count { it.isIn(inOrdinary) })
        }
    }
}
