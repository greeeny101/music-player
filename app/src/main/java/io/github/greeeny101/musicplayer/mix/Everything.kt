package io.github.greeeny101.musicplayer.mix

import io.github.greeeny101.musicplayer.library.RemovedForGood
import io.github.greeeny101.musicplayer.library.SongMatch
import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.playlists.PlaylistRules
import java.util.concurrent.ConcurrentHashMap

/**
 * What "Everything" plays (decided 2026-12-22, phase 9 step 9a):
 * - the owner's **song list**, each song from its tablet copy, else its YouTube video (or found at its turn), but
 *   not its whole-video mixes (only by hand) or songs marked "Not on YouTube";
 * - plus the YouTube songs staff **added to Everything** themselves ([Playlist.isAdded], decided 2027-01-02), each until
 *   the list has the song too;
 * - plus **every other song on the tablet** (the 80s compilation, the old tablet's music…); a tablet song that's
 *   the same song as one in the list, by the list's id or by artist and title, is that song already, not another one;
 * - minus the songs of **kept-out playlists** (Christmas, football teams), except between their dates. A song is
 *   kept out when it's in such a playlist, or when it's the same song by the list's id or by artist and title, so a
 *   song list video of a kept-out song stays out even when the playlist has another upload, or the tablet's copy;
 * - minus songs **removed for good** on this tablet ([RemovedForGood], decided 2026-12-23), whatever playlist or
 *   newer song list they're in.
 *
 * Without a song list it's every song on the tablet, as before phase 9. Hidden songs, skipped genres and the
 * faders are the mix's business ([MixEngine.weight]).
 */
object Everything {

    /**
     * [songs] in Everything; [keptOut]: songs that would be in it but are kept out today; [keepsOut]: whether any song
     * is one of a kept-out playlist's, also one that wouldn't be in Everything anyway (a video only that playlist has).
     */
    class Pool(val songs: List<Track>, val keptOut: Set<String>, val keepsOut: (Track) -> Boolean = { false })

    fun build(
        library: List<Track>,
        playlists: List<Playlist>,
        today: Int,
        removed: RemovedForGood = RemovedForGood(),
        keysOf: (Track) -> List<String> = ::keys,
    ): Pool {
        val byId = library.associateBy { it.id }
        val candidates = LinkedHashMap<String, Track>()
        val listKeys = HashSet<String>()
        playlists.firstOrNull { it.isSongList }?.let { list ->
            for (id in list.trackIds) {
                if (id in list.byHandOnly || id in list.notOnYouTube) continue
                val track = list.track(id, byId) ?: continue
                if (candidates.putIfAbsent(id, track) == null) listKeys += keysOf(track)
            }
        }
        playlists.firstOrNull { it.isAdded }?.let { added ->
            for (id in added.trackIds) {
                if (id in candidates || id in added.byHandOnly || id in added.notOnYouTube) continue
                val track = added.track(id, byId) ?: continue
                val keys = keysOf(track)
                if (keys.any { it in listKeys }) {
                    // The list has the song. Only if its video still has to be looked for, this one plays instead.
                    val waiting = candidates.values.filter { it.toFind && keysOf(it).any(keys::contains) }
                    if (track.toFind || waiting.isEmpty()) continue
                    waiting.forEach { candidates -= it.id }
                }
                candidates[id] = track
                listKeys += keys
            }
        }
        // The tablet's *other* songs: a second copy of a song the list has (the 80s compilation's and the
        // companion's copy, say) isn't added again, or that song would come up twice as often.
        for (track in library) {
            if (track.id in candidates || keysOf(track).any { it in listKeys }) continue
            candidates[track.id] = track
        }

        if (!removed.isEmpty) candidates.values.removeAll(removed::matches)

        val keepsOut = keepsOut(library, playlists, today, keysOf) ?: return Pool(candidates.values.toList(), emptySet())
        val (out, songs) = candidates.values.partition(keepsOut)
        return Pool(songs, out.mapTo(HashSet()) { it.id }, keepsOut)
    }

    /** Whether a song is one of a playlist's that's kept out [today]; null when no playlist is. */
    fun keepsOut(
        library: List<Track>,
        playlists: List<Playlist>,
        today: Int,
        keysOf: (Track) -> List<String> = ::keys,
    ): ((Track) -> Boolean)? {
        // The song list itself can't be kept out (its menu doesn't offer it).
        val keptOutLists = playlists.filter { it.keptOut && !it.isSongList && !PlaylistRules.inDates(it.joinFrom, it.joinTo, today) }
        if (keptOutLists.isEmpty()) return null
        val byId = library.associateBy { it.id }
        val outIds = HashSet<String>()
        val outKeys = HashSet<String>()
        for (list in keptOutLists) {
            for (id in list.trackIds) {
                outIds += id
                list.track(id, byId)?.let { outKeys += keysOf(it) }
            }
        }
        return { track -> track.id in outIds || keysOf(track).any { it in outKeys } }
    }

    /**
     * What a song is known by: its id in the song list ([SongMatch.idKey], step 9b), then its [names]. Two tracks that
     * share any of them are the same song.
     */
    fun keys(track: Track): List<String> =
        if (track.listId == null) names(track) else listOf(SongMatch.idKey(track.listId)) + names(track)

    /**
     * A song's [SongMatch.keys], worked out once per artist and title: tidying names is slow, and Everything is
     * built again whenever the library or a playlist changes (thousands of songs once the song list is in).
     */
    fun names(track: Track): List<String> =
        keyCache.getOrPut(track.artist + '\u0001' + track.title) { SongMatch.keys(track.artist, track.title) }

    private val keyCache = ConcurrentHashMap<String, List<String>>()
}
