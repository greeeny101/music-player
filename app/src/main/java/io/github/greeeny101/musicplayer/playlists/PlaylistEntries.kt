package io.github.greeeny101.musicplayer.playlists

import io.github.greeeny101.musicplayer.data.SongListEntry
import io.github.greeeny101.musicplayer.library.SongList
import io.github.greeeny101.musicplayer.library.SongMatch
import io.github.greeeny101.musicplayer.mix.Everything
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.TrackSource
import io.github.greeeny101.musicplayer.model.YouTubeVideo
import io.github.greeeny101.musicplayer.model.youTubeTrack

/**
 * Where each song of a playlist plays from (from step 6b), worked out again whenever the library changes:
 * 1. a song on the tablet, by its id, then by the song list's id (step 9b), then by artist and title (so a song
 *    copied onto the tablet later plays from the tablet). A file that's gone from the tablet is looked for the same
 *    way, as the song it was matched to: its own names may be wrong (2026-12-29);
 * 2. otherwise its YouTube video;
 * 3. otherwise ("find:") a YouTube song with no video yet, searched for at its turn (step 6c), or, once searched
 *    for and not found, listed as "Not on YouTube" and never played.
 * A song still to come from a phone ("upload:") is only counted.
 */
object PlaylistEntries {

    /** One saved song of a playlist, as stored. Only [songId] is set for a plain tablet song. */
    data class Entry(
        /** A tablet song's id, a video's track id ("yt:…"), "find:…" for a song still to be found, or "upload:…" for one to come. */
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
        /** Searched for and not found on YouTube: shown in the playlist, never played. */
        val notOnYouTube: Set<String> = emptySet(),
        /** How many are still to find on YouTube (a YouTube song with no video yet, see [Track.toFind]). */
        val toFind: Int = 0,
        /** How many are still to come from a phone ([UPLOAD]). */
        val arriving: Int = 0,
    )

    const val WHOLE_VIDEO = "whole_video"

    /** The [Entry.kind] of a song searched for on YouTube and not found (step 6c). */
    const val NOT_ON_YOUTUBE = "not_on_youtube"

    /** The saved id of a video entry: the same as its YouTube track's id. */
    fun videoSongId(video: YouTubeVideo): String = youTubeTrack(video, "", "").id

    /**
     * @param library the songs on the tablet now, by id
     * @param tabletByKey a tablet song id for each key (see [tabletIndex])
     * @param songList the owner's song list (see [SongList.index]): which of its songs an entry is, and for songs that
     *   play from YouTube the list's genre (decided 2026-12-22); a tablet copy has its own genre
     * @param missing songs that were on the tablet and aren't now, by id: another copy of one plays in its place
     */
    fun resolve(
        entries: List<Entry>,
        library: Map<String, Track>,
        tabletByKey: Map<String, String>,
        songList: Map<String, SongListEntry> = emptyMap(),
        missing: Map<String, Track> = emptyMap(),
    ): Resolved {
        val ids = LinkedHashSet<String>()
        val videos = HashMap<String, Track>()
        val saved = HashMap<String, String>()
        val byHand = HashSet<String>()
        val notFound = HashSet<String>()
        var toFind = 0
        var arriving = 0
        for (entry in entries) {
            // Not by its names: the tablet may have another version of it, and this one is on its way.
            if (entry.songId.startsWith(UPLOAD)) {
                arriving++
                continue
            }
            val videoId = entry.video?.listId
            val names by lazy { SongMatch.keys(entry.artist, entry.title) }
            val listed by lazy { videoId?.let { songList[SongMatch.idKey(it)] } ?: names.firstNotNullOfOrNull(songList::get) }
            fun tabletById(listId: String?) = listId?.let { tabletByKey[SongMatch.idKey(it)] }
            val tablet = entry.songId.takeIf { it in library }
                ?: missing[entry.songId]?.let { copyOf(it, tabletByKey) }
                ?: tabletById(videoId)
                ?: tabletById(listed?.listId)
                ?: names.firstNotNullOfOrNull(tabletByKey::get)
            val online = when {
                tablet != null -> null
                entry.video != null -> videoTrack(entry)
                // Still to find, or not on YouTube (step 6c): a YouTube song with no video yet.
                entry.songId.startsWith(FIND) && !entry.title.isNullOrBlank() -> findTrack(entry)
                else -> null
            }
            val id = tablet ?: online?.id ?: continue
            if (online != null) {
                videos[id] = online.copy(genre = listed?.genre, listId = listed?.listId ?: online.listId, inSongList = listed?.listId != null)
            }
            if (!ids.add(id)) continue
            if (id != entry.songId) saved[id] = entry.songId
            if (entry.kind == WHOLE_VIDEO) byHand += id
            if (tablet == null && entry.video == null) {
                if (entry.kind == NOT_ON_YOUTUBE) notFound += id else toFind++
            }
        }
        return Resolved(ids.toList(), videos, saved, byHand, notFound, toFind, arriving)
    }

    /**
     * A tablet song for each of its keys ([Everything.keys]: the song list's id, then artist and title). When two share
     * a key, one with the list's id in its file wins (the companion's copy), then the first.
     */
    fun tabletIndex(library: Collection<Track>): Map<String, String> {
        val index = HashMap<String, String>()
        for (track in library.sortedBy { !it.hasIdInFile }) {
            if (track.isYouTube) continue
            for (key in Everything.keys(track)) index.putIfAbsent(key, track.id)
        }
        return index
    }

    /** The tablet song that's the same song as [gone], a file no longer there: by the song list's id, then by its names. */
    fun copyOf(gone: Track, tabletByKey: Map<String, String>): String? = Everything.keys(gone).firstNotNullOfOrNull(tabletByKey::get)

    const val FIND = "find:"

    /** The saved id of a song still to come from a phone (phase 7, see UploadPlaylist.mark). */
    const val UPLOAD = "upload:"

    private fun findTrack(entry: Entry): Track = Track(
        id = entry.songId,
        title = entry.title.orEmpty(),
        artist = entry.artist.orEmpty(),
        year = entry.year,
        durationSec = 0,
        source = TrackSource.YOUTUBE,
    )

        private fun videoTrack(entry: Entry): Track {
        val video = entry.video!!
        val length = entry.endSec?.let { it - (entry.startSec ?: 0) }?.takeIf { it > 0 } ?: 0
        return youTubeTrack(video, entry.title ?: "YouTube video", entry.artist.orEmpty(), length).copy(year = entry.year)
    }
}
