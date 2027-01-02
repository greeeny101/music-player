package io.github.greeeny101.musicplayer.playlists

import io.github.greeeny101.musicplayer.data.PlaylistRepository
import io.github.greeeny101.musicplayer.data.RemovedSongs
import io.github.greeeny101.musicplayer.library.RemovedForGood
import io.github.greeeny101.musicplayer.mix.Everything
import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.youtube.RecentRequests
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Add to playlist for one song: the one playing, or a recent YouTube request, from the tablet or a phone. The same rules
 * and words on both. A YouTube song is saved with its video under the names staff agreed to; the tablet's own copy plays
 * instead if it has one, now or later, as in every playlist. It can also go straight into Everything, with no playlist
 * (decided 2027-01-02); tablet songs are in Everything anyway.
 */
class AddToPlaylist(
    private val playlists: PlaylistRepository,
    private val removedSongs: RemovedSongs,
    private val recent: RecentRequests,
    private val songs: StateFlow<List<Track>?>,
) {
    sealed interface Where {
        data object InEverything : Where
        data class Existing(val id: String) : Where
        data class New(val name: String, val keptOut: Boolean) : Where
    }

    data class Done(val ok: Boolean, val text: String)

    /** Playlists a song can go in: not the ones made from a folder, nor the song list or "Added to Everything". */
    fun choices(): List<Playlist> = playlists.playlists.value.filter { it.takesSongs }

    /** Why [track] can't be added, or null. */
    fun problem(track: Track): String? {
        val entries = removedSongs.now.entriesFor(track)
        return when {
            entries.isNotEmpty() -> "${RemovedForGood.describe(entries)} Put it back first, in Library › Removed for good"
            track.toFind -> "This song's video hasn't been found yet"
            else -> null
        }
    }

    /** What to call [track] at first. */
    fun names(track: Track): SavedVideos.Names =
        if (track.isYouTube) SavedVideos.names(track, playlists.playlists.value) else SavedVideos.Names(track.artist, track.title)

    /** Whether the tablet has its own copy of the YouTube song [track] under these [names], which would play instead. */
    fun onTablet(track: Track, names: SavedVideos.Names): Boolean =
        track.isYouTube && SavedVideos.entry(track, names)?.let(playlists::tabletCopy) != null

    suspend fun save(track: Track, names: SavedVideos.Names, where: Where): Done {
        val clean = SavedVideos.Names(names.artist.trim().take(MAX_NAME), names.title.trim().take(MAX_NAME))
        if (track.isYouTube && (clean.artist.isEmpty() || clean.title.isEmpty())) return Done(false, "Type the song's title and artist first")
        // Under its new names too: they may be what shows it's a removed song.
        (problem(track) ?: if (track.isYouTube) problem(track.copy(artist = clean.artist, title = clean.title)) else null)
            ?.let { return Done(false, it) }
        val (id, name) = when (where) {
            Where.InEverything -> return inEverything(track, clean)
            is Where.Existing -> choices().find { it.id == where.id }?.let { it.id to it.name } ?: return Done(false, "That playlist isn't on the tablet any more")
            is Where.New -> {
                val name = where.name.trim().take(MAX_NAME)
                if (name.isEmpty()) return Done(false, "Type a name for the playlist first")
                if (isTaken(name)) return Done(false, "There's already a playlist called \"$name\"")
                playlists.create(name, emptyList(), where.keptOut) to name
            }
        }
        val title = if (track.isYouTube) clean.title else track.title
        val added = if (track.isYouTube) playlists.addVideo(id, withKnownLength(track), clean) else playlists.add(id, listOf(track.id)) > 0
        return when {
            !added -> Done(true, "$title is already in $name")
            onTablet(track, clean) -> Done(true, "Added $title to $name. The tablet's own copy will play")
            else -> Done(true, "Added $title to $name")
        }
    }

    private suspend fun inEverything(track: Track, names: SavedVideos.Names): Done = withContext(Dispatchers.Default) {
        if (!track.isYouTube) return@withContext Done(true, "${track.title} is already in Everything")
        val video = withKnownLength(track)
        val named = video.copy(artist = names.artist, title = names.title)
        val title = names.title
        if (SavedVideos.entry(video, names)?.kind == PlaylistEntries.WHOLE_VIDEO) {
            return@withContext Done(false, "$title is over 15 minutes, so it can't come up by itself. Add it to a playlist instead")
        }
        val library = songs.value.orEmpty()
        val lists = playlists.playlists.value
        val today = PlaylistRules.dayOf(LocalDate.now())
        val keys = Everything.keys(named)
        // A song that still has to be looked for isn't there yet: this is its video.
        val there = Everything.build(library, lists, today, removedSongs.now).songs
            .any { !it.toFind && (it.id == named.id || Everything.keys(it).any(keys::contains)) }
        if (there) return@withContext Done(true, "$title is already in Everything")
        val added = playlists.addToEverything(video, names)
        val keptOutBy = lists.firstOrNull { Everything.keepsOut(library, listOf(it), today)?.invoke(named) == true }
        when {
            keptOutBy != null -> Done(true, "$title is saved, but it won't come up: \"${keptOutBy.name}\" keeps it out of Everything")
            added -> Done(true, "Added $title to Everything")
            else -> Done(true, "$title is already in Everything")
        }
    }

    fun isTaken(name: String): Boolean = playlists.playlists.value.any { !it.isSongList && it.name.equals(name.trim(), ignoreCase = true) }

    /** A pasted link doesn't say how long it is; it's known once the video has played. */
    private fun withKnownLength(track: Track): Track {
        if (track.durationSec > 0) return track
        return track.copy(durationSec = recent.recent.value.find { it.id == track.id }?.durationSec ?: 0)
    }

    private companion object {
        const val MAX_NAME = 200
    }
}
