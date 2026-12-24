package io.github.greeeny101.musicplayer.playlists

import io.github.greeeny101.musicplayer.library.SongMatch
import io.github.greeeny101.musicplayer.mix.Everything
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.YouTubeVideo

/**
 * Where each song of an imported playlist file plays from (step 6c), in this order:
 * 1. a song on the tablet: by where the file was (the end of its path), then by file name (if only one song
 *    has it), then by the song list's id for it (step 9b), then by artist and title;
 * 2. a YouTube link in the file itself;
 * 3. the owner's song list's video for that song;
 * 4. otherwise it's kept as a song to find on YouTube ("find:"), searched for at its turn.
 * Matching artist and title ignores version words, so a live or remastered version finds the normal song
 * (decided 2026-12-21). A song that appears twice is kept once, at its first place.
 */
class PlaylistMatcher(library: List<Track>, private val songList: Map<String, ListSong>) {

    /**
     * What the owner's song list knows about a song, by [SongMatch] key or id key: its video plays that title, not
     * "(Live …)". [listId] is its id in the list, which its tablet copy carries.
     */
    data class ListSong(
        val year: Int?,
        val video: YouTubeVideo?,
        val title: String? = null,
        val artist: String? = null,
        val listId: String? = null,
    )

    data class Result(
        val entries: List<PlaylistEntries.Entry>,
        val onTablet: Int,
        /** Songs that play from a YouTube link in the file. */
        val fromFile: Int,
        /** Songs that play from the song list's video. */
        val fromSongList: Int,
        val toFind: Int,
        /** Songs left out because they were in the file already. */
        val repeats: Int,
    )

    private val songs = library.filter { !it.isYouTube }

    /** Tablet songs by file name, lower case. */
    private val byFileName: Map<String, List<Track>> = songs.filter { it.fileName.isNotEmpty() }.groupBy { it.fileName.lowercase() }

    /** Tablet songs by the song list's id, and by artist and title; songs shown win, then the companion's copies. */
    private val byKey: Map<String, Track> = buildMap {
        songs.sortedWith(compareBy({ it.hidden }, { !it.hasIdInFile })).forEach { t -> Everything.keys(t).forEach { putIfAbsent(it, t) } }
    }

    fun match(imported: List<PlaylistFiles.Song>): Result {
        val seen = HashSet<String>()
        val entries = mutableListOf<PlaylistEntries.Entry>()
        var onTablet = 0
        var fromFile = 0
        var fromList = 0
        var toFind = 0
        var repeats = 0
        for (song in imported) {
            val (entry, where) = place(song)
            if (!seen.add(entry.songId)) {
                repeats++
                continue
            }
            entries += entry
            when (where) {
                Where.TABLET -> onTablet++
                Where.FILE -> fromFile++
                Where.SONG_LIST -> fromList++
                Where.FIND -> toFind++
            }
        }
        return Result(entries, onTablet, fromFile, fromList, toFind, repeats)
    }

    private enum class Where { TABLET, FILE, SONG_LIST, FIND }

    private fun place(song: PlaylistFiles.Song): Pair<PlaylistEntries.Entry, Where> {
        val ways = buildList {
            add(song.artist to song.title)
            if (song.eitherWay && song.artist != null) add(song.title to song.artist)
        }
        val listSong = song.video?.let { songList[SongMatch.idKey(it.listId)] }
            ?: ways.firstNotNullOfOrNull { (a, t) -> SongMatch.keys(a, t).firstNotNullOfOrNull(songList::get) }
        val year = song.year ?: listSong?.year

        val tablet = song.path?.let(::byPath)
            ?: listSong?.listId?.let { byKey[SongMatch.idKey(it)] }
            ?: ways.firstNotNullOfOrNull { (a, t) -> SongMatch.keys(a, t).firstNotNullOfOrNull(byKey::get) }
        if (tablet != null) {
            // The tablet's own artist and title, so a copy put back later is found by them.
            val entry = PlaylistEntries.Entry(tablet.id, tablet.title, tablet.artist, year, path = song.path)
            return entry to Where.TABLET
        }
        val (artist, title) = ways.firstOrNull { (a, t) -> SongMatch.keys(a, t).any(songList::containsKey) } ?: ways.first()
        song.video?.let { video ->
            return videoEntry(video, title, artist, year, song.path) to Where.FILE
        }
        listSong?.video?.let { video ->
            return videoEntry(video, listSong.title ?: title, listSong.artist ?: artist, year, song.path) to Where.SONG_LIST
        }
        return PlaylistEntries.Entry(findId(artist, title), title, artist, year, path = song.path) to Where.FIND
    }

    private fun videoEntry(video: YouTubeVideo, title: String, artist: String?, year: Int?, path: String?) = PlaylistEntries.Entry(
        songId = PlaylistEntries.videoSongId(video),
        title = title,
        artist = artist,
        year = year,
        videoId = video.id,
        startSec = video.startSec.takeIf { it > 0 },
        endSec = video.endSec,
        path = path,
    )

    /**
     * The tablet song a path points to: the one whose folder and file name the path ends with (most folders
     * in common wins), or the only song with that file name.
     */
    private fun byPath(path: String): Track? {
        val parts = path.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." && it != ".." }.map { it.lowercase() }
        val name = parts.lastOrNull() ?: return null
        val candidates = byFileName[name] ?: return null
        if (candidates.size == 1) return candidates.first()
        // Folders in common, counted from the file upwards.
        fun common(track: Track): Int {
            val folders = track.folder.split('/').filter { it.isNotEmpty() }.map { it.lowercase() }.reversed()
            val wanted = parts.dropLast(1).reversed()
            return folders.zip(wanted).takeWhile { (a, b) -> a == b }.size
        }
        val best = candidates.map { it to common(it) }.sortedByDescending { it.second }
        return best.first().takeIf { it.second > 0 && (best.size < 2 || best[1].second < it.second) }?.first
    }

    companion object {
        /** A song still to find: "find:artist|title" (the same form the song list uses). */
        fun findId(artist: String?, title: String): String =
            "find:" + (SongMatch.keys(artist, title).firstOrNull() ?: "|" + SongMatch.norm(SongMatch.baseTitle(title)))
    }
}
