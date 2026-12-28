package io.github.greeeny101.musicplayer.playlists

import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.youtube.TabletMatch

/**
 * YouTube songs staff keep in a playlist (0.9.7, decided 2026-12-28), so the right video doesn't have to be searched for
 * again. Plain Kotlin, so it can be tested; [AddToPlaylist] does the saving.
 */
object SavedVideos {

    /** What a saved song is called; staff can correct the first guess before it's saved. */
    data class Names(val artist: String, val title: String)

    /** A YouTube song of a playlist, and the (first) playlist it's in. */
    data class Saved(val track: Track, val playlist: String)

    /**
     * The first guess at [video]'s names: the ones it already has in a playlist (or the song list), else what its title and
     * channel say.
     */
    fun names(video: Track, playlists: List<Playlist>): Names {
        // A song list or an import may only have the video's own title, "… (Official Music Video)": that's guessed again.
        val known = playlists.firstNotNullOfOrNull { p -> p.videos[video.id]?.takeIf { it.title.isNotBlank() && it.artist.isNotBlank() && !TabletMatch.hasTags(it.title) } }
        if (known != null) return Names(known.artist, known.title)
        val (artist, title) = TabletMatch.names(video.title, video.artist)
        return Names(artist, title)
    }

    /** [video] as a playlist saves it, or null if it isn't a video. Over 15 minutes it only plays by hand, as in imports. */
    fun entry(video: Track, names: Names, year: Int? = null): PlaylistEntries.Entry? {
        val v = video.video ?: return null
        val whole = v.startSec == 0 && v.endSec == null
        return PlaylistEntries.Entry(
            songId = PlaylistEntries.videoSongId(v),
            title = names.title,
            artist = names.artist,
            year = year,
            videoId = v.id,
            startSec = v.startSec.takeIf { it > 0 },
            endSec = v.endSec,
            kind = if (whole && video.durationSec > YouTubePlaylists.LONG_SECONDS) PlaylistEntries.WHOLE_VIDEO else null,
        )
    }

    /**
     * [rows] with [entry] at the end; null when the playlist has it already: this very video, or the tablet's copy that would
     * play instead of it. Another video of a song it has is added, as it may be the version staff looked for. A song the
     * playlist was still waiting to find on YouTube, or that wasn't found, gets this video.
     * @param playing what plays for these rows ([PlaylistEntries.resolve])
     */
    fun add(
        rows: List<PlaylistEntries.Entry>,
        entry: PlaylistEntries.Entry,
        playing: (List<PlaylistEntries.Entry>) -> List<String>,
    ): List<PlaylistEntries.Entry>? {
        if (playing(listOf(entry)).any(playing(rows).toSet()::contains)) return null
        val findId = PlaylistMatcher.findId(entry.artist, entry.title.orEmpty())
        val waiting = rows.indexOfFirst { it.songId == findId && it.videoId == null }
        if (waiting < 0) return rows + entry
        return rows.mapIndexed { i, row ->
            if (i == waiting) row.copy(videoId = entry.videoId, startSec = entry.startSec, endSec = entry.endSec, kind = entry.kind) else row
        }
    }

    /** The YouTube songs of the playlists staff see, each once: under a tidy name, if it has one in any of them. */
    fun all(playlists: List<Playlist>): List<Saved> = playlists.filterNot { it.isSongList }
        .flatMap { p -> p.trackIds.mapNotNull { id -> p.videos[id]?.takeIf { it.video != null && id !in p.notOnYouTube }?.let { Saved(it, p.name) } } }
        .groupBy { it.track.id }.values
        .map { same -> same.singleOrNull() ?: same.firstOrNull { !TabletMatch.hasTags(it.track.title) } ?: same.first() }

    /** Those of [saved] that match what's typed, as the tablet's songs are matched: no search is used. */
    fun matching(saved: List<Saved>, typed: String): List<Saved> {
        val byId = saved.associateBy { it.track.id }
        return TabletMatch.songsMatching(saved.map { it.track }, typed).mapNotNull { byId[it.id] }
    }
}
