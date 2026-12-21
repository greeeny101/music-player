package io.github.greeeny101.musicplayer.playlists

import io.github.greeeny101.musicplayer.library.SongMatch
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.YouTubeVideo
import io.github.greeeny101.musicplayer.model.youTubeTrack

/**
 * Where each song of a playlist plays from (from step 6b), worked out again whenever the library changes:
 * 1. a song on the tablet, by its id, or by artist and title (so a song copied onto the tablet later plays
 *    from the tablet);
 * 2. otherwise its YouTube video.
 * Songs that are neither are left out for now (6c searches YouTube for them at their turn).
 */
object PlaylistEntries {

    /** One saved song of a playlist, as stored. Only [songId] is set for a plain tablet song. */
    data class Entry(
        /** A tablet song's id, a video's track id ("yt:…"), or "find:…" for a song still to be found. */
        val songId: String,
        val title: String? = null,
        val artist: String? = null,
        val year: Int? = null,
        val videoId: String? = null,
        val startSec: Int? = null,
        val endSec: Int? = null,
        /** The song list's "type": video, mix_segment or whole_video. */
        val kind: String? = null,
        /** Where the file was in an imported playlist file, for matching. */
        val path: String? = null,
    ) {
        val video: YouTubeVideo?
            get() = videoId?.let { YouTubeVideo(it, startSec ?: 0, endSec) }
    }

    data class Resolved(
        /** What plays, in order: tablet song ids and YouTube track ids, each once. */
        val trackIds: List<String>,
        /** The YouTube songs among [trackIds], since they aren't in the library. */
        val videos: Map<String, Track>,
        /** For songs shown under another id than the one saved (a tablet copy of a saved video): shown → saved. */
        val savedIds: Map<String, String>,
        /** Long mixes with no tracklist: they never come up at random, only when played by hand. */
        val byHandOnly: Set<String>,
    )

    const val WHOLE_VIDEO = "whole_video"

    /** The saved id of a video entry: the same as its YouTube track's id. */
    fun videoSongId(video: YouTubeVideo): String = youTubeTrack(video, "", "").id

    /**
     * @param library the songs on the tablet now, by id
     * @param tabletByKey a tablet song id for each [SongMatch] key (see [tabletIndex])
     */
    fun resolve(entries: List<Entry>, library: Map<String, Track>, tabletByKey: Map<String, String>): Resolved {
        val ids = LinkedHashSet<String>()
        val videos = HashMap<String, Track>()
        val saved = HashMap<String, String>()
        val byHand = HashSet<String>()
        for (entry in entries) {
            val tablet = entry.songId.takeIf { it in library }
                ?: SongMatch.keys(entry.artist, entry.title).firstNotNullOfOrNull(tabletByKey::get)
            val id = when {
                tablet != null -> tablet
                entry.video != null -> {
                    val track = videoTrack(entry)
                    videos[track.id] = track
                    track.id
                }
                else -> null
            } ?: continue
            if (!ids.add(id)) continue
            if (id != entry.songId) saved[id] = entry.songId
            if (entry.kind == WHOLE_VIDEO) byHand += id
        }
        return Resolved(ids.toList(), videos, saved, byHand)
    }

    /** A tablet song for each key; the first song wins when two share a key. */
    fun tabletIndex(library: Collection<Track>, keysOf: (Track) -> List<String> = { SongMatch.keys(it.artist, it.title) }): Map<String, String> {
        val index = HashMap<String, String>()
        for (track in library) {
            if (track.isYouTube) continue
            for (key in keysOf(track)) index.putIfAbsent(key, track.id)
        }
        return index
    }

    private fun videoTrack(entry: Entry): Track {
        val video = entry.video!!
        val length = entry.endSec?.let { it - (entry.startSec ?: 0) }?.takeIf { it > 0 } ?: 0
        return youTubeTrack(video, entry.title ?: "YouTube video", entry.artist.orEmpty(), length).copy(year = entry.year)
    }
}
