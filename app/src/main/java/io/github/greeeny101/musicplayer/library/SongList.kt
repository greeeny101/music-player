package io.github.greeeny101.musicplayer.library

import android.util.JsonReader
import android.util.JsonToken
import io.github.greeeny101.musicplayer.data.SongListEntry
import io.github.greeeny101.musicplayer.data.TabletSongEntity
import io.github.greeeny101.musicplayer.model.YouTubeVideo
import io.github.greeeny101.musicplayer.playlists.PlaylistEntries
import java.io.Reader

/**
 * The owner's song list (decided 2026-12-18): a JSON file of songs with their years and cover pictures,
 * e.g. playlist.json: song info for the tablet's songs ([entries]), and from step 6b a playlist ([playlistEntries]).
 *
 * Accepted shapes: `{"songs": [ … ]}` or a plain `[ … ]`, each song with `artist`, `song` (or `title`),
 * and optionally `id` (the song's own, also written into its tablet copy: step 9b), `year`, `cover_art`, `youtube` and
 * `genre` (one of [Genres.LIST], set by the combiner from 2026-12-22). Anything else in the file is ignored.
 */
object SongList {

    data class Row(
        val artist: String?,
        val title: String?,
        val year: Int?,
        val coverUrl: String?,
        /** The list's YouTube video for the song; [videoEnd] is set for a part of a longer video (a mix segment). */
        val videoId: String? = null,
        val videoStart: Int? = null,
        val videoEnd: Int? = null,
        /** "video", "mix_segment" or "whole_video" (a long mix with no tracklist). */
        val kind: String? = null,
        /** One of [Genres.LIST], or null. */
        val genre: String? = null,
        /** The song's id in the list: "<video id>", "<video id>@<start second>", "amazon:…" or "tablet:…". */
        val id: String? = null,
        /** The ids ([FileId]) of files on a tablet that are this song. */
        val tabletFiles: List<String> = emptyList(),
    )

    /** A song list file as read. [version] goes up by one each time the companion publishes the list on GitHub (step 9c). */
    class Contents(
        val rows: List<Row>,
        val version: Int? = null,
        /** Files on a tablet whose song isn't in the list: only for their details, never songs of the list. */
        val tabletSongs: List<Row> = emptyList(),
    )

    /** Reads the file a song at a time, so a large list doesn't need much memory. */
    fun read(reader: Reader): Contents {
        val rows = mutableListOf<Row>()
        val tabletSongs = mutableListOf<Row>()
        var version: Int? = null
        JsonReader(reader).use { json ->
            json.isLenient = true
            when (json.peek()) {
                JsonToken.BEGIN_ARRAY -> readSongs(json, rows)
                JsonToken.BEGIN_OBJECT -> {
                    json.beginObject()
                    while (json.hasNext()) {
                        val name = json.nextName()
                        when {
                            name == "songs" && json.peek() == JsonToken.BEGIN_ARRAY -> readSongs(json, rows)
                            name == "tablet_songs" && json.peek() == JsonToken.BEGIN_ARRAY -> readSongs(json, tabletSongs)
                            name == "version" -> version = json.stringOrSkip()?.toIntOrNull()
                            else -> json.skipValue()
                        }
                    }
                    json.endObject()
                }
                else -> throw IllegalArgumentException("Not a song list")
            }
        }
        return Contents(rows, version, tabletSongs)
    }

    private fun readSongs(json: JsonReader, rows: MutableList<Row>) {
        json.beginArray()
        while (json.hasNext()) {
            if (json.peek() != JsonToken.BEGIN_OBJECT) {
                json.skipValue()
                continue
            }
            var artist: String? = null
            var title: String? = null
            var year: Int? = null
            var cover: String? = null
            var video: Triple<String?, Int?, Int?> = Triple(null, null, null)
            var kind: String? = null
            var genre: String? = null
            var id: String? = null
            var files: List<String> = emptyList()
            json.beginObject()
            while (json.hasNext()) {
                val name = json.nextName()
                if (json.peek() == JsonToken.NULL) {
                    json.nextNull()
                    continue
                }
                when (name) {
                    "artist" -> artist = json.stringOrSkip()
                    "song", "title" -> title = json.stringOrSkip() ?: title
                    "year" -> year = json.stringOrSkip()?.take(4)?.toIntOrNull()
                    "tablet_files" -> files = readTexts(json)
                    "file" -> files = listOfNotNull(json.stringOrSkip())
                    "cover_art", "cover" -> cover = json.stringOrSkip()
                    "youtube" -> video = readVideo(json)
                    "type" -> kind = json.stringOrSkip()
                    "genre" -> genre = json.stringOrSkip()
                    "id" -> id = json.stringOrSkip()
                    else -> json.skipValue()
                }
            }
            json.endObject()
            rows += Row(artist, title, year, cover, video.first, video.second, video.third, kind, genre, id, files)
        }
        json.endArray()
    }

    private fun readTexts(json: JsonReader): List<String> {
        if (json.peek() != JsonToken.BEGIN_ARRAY) {
            json.skipValue()
            return emptyList()
        }
        val texts = mutableListOf<String>()
        json.beginArray()
        while (json.hasNext()) json.stringOrSkip()?.let { texts += it }
        json.endArray()
        return texts
    }

    /** {"video_id": "…", "start_seconds": 0, "stop_seconds": 229, …} -> id, start, stop. */
    private fun readVideo(json: JsonReader): Triple<String?, Int?, Int?> {
        if (json.peek() != JsonToken.BEGIN_OBJECT) {
            json.skipValue()
            return Triple(null, null, null)
        }
        var id: String? = null
        var start: Int? = null
        var stop: Int? = null
        json.beginObject()
        while (json.hasNext()) {
            val name = json.nextName()
            if (json.peek() == JsonToken.NULL) {
                json.nextNull()
                continue
            }
            when (name) {
                "video_id" -> id = json.stringOrSkip()
                "start_seconds" -> start = json.stringOrSkip()?.toDoubleOrNull()?.toInt()
                "stop_seconds" -> stop = json.stringOrSkip()?.toDoubleOrNull()?.toInt()
                else -> json.skipValue()
            }
        }
        json.endObject()
        return Triple(id?.takeIf { YOUTUBE_ID.matches(it) }, start, stop)
    }

    private val YOUTUBE_ID = Regex("[A-Za-z0-9_-]{11}")

    private fun JsonReader.stringOrSkip(): String? = when (peek()) {
        JsonToken.STRING, JsonToken.NUMBER -> nextString().trim().ifEmpty { null }
        else -> {
            skipValue()
            null
        }
    }

    /**
     * One entry per song key. When the list has a song more than once, the earliest year wins
     * (the later ones are usually re-releases), and its cover is used if it has one; the first genre given is kept,
     * and so is every id.
     */
    fun entries(rows: List<Row>, thisYear: Int): List<SongListEntry> {
        val best = HashMap<String, SongListEntry>()
        for (row in rows) {
            val year = row.year?.takeIf { it in 1900..thisYear }
            val cover = row.coverUrl?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
            val genre = row.genre?.trim()?.ifEmpty { null }
            val id = row.id?.takeIf { id -> id.isNotEmpty() && id.none { it.isWhitespace() } }
            if (year == null && cover == null && row.videoId == null && genre == null && id == null) continue
            for (key in SongMatch.keys(row.artist, row.title)) {
                val old = best[key]
                val entry = when {
                    old == null -> SongListEntry(key, year, cover, genre = genre)
                    year != null && (old.year == null || year < old.year) -> old.copy(year = year, coverUrl = cover ?: old.coverUrl)
                    else -> old.copy(coverUrl = old.coverUrl ?: cover)
                }.let { if (it.genre == null && genre != null) it.copy(genre = genre) else it }
                    .let { if (id != null) it.copy(listIds = listOfNotNull(it.listIds, id).joinToString(" ")) else it }
                best[key] = withVideo(entry, row)
            }
        }
        return best.values.toList()
    }

    /** Keeps the entry's video unless [row] has a better one: a whole video beats part of a mix. */
    private fun withVideo(entry: SongListEntry, row: Row): SongListEntry {
        val id = row.videoId ?: return entry
        val start = row.videoStart?.takeIf { it > 0 }
        val end = row.videoEnd?.takeIf { it > (start ?: 0) }
        val rowIsPart = start != null || end != null
        val entryIsPart = entry.videoStart != null || entry.videoEnd != null
        return if (entry.videoId == null || (entryIsPart && !rowIsPart)) entry.copy(videoId = id, videoStart = start, videoEnd = end) else entry
    }

    /**
     * The song list as a playlist, in the file's order, each song once (by artist and title, or by video for
     * mixes with no artist). A song listed twice keeps its first place, its earliest year and the best video
     * (a whole video beats part of a mix). Songs with no video are kept as "find:" entries: they play from the
     * tablet if a copy is there.
     */
    fun playlistEntries(rows: List<Row>, thisYear: Int): List<PlaylistEntries.Entry> {
        val byKey = LinkedHashMap<String, PlaylistEntries.Entry>()
        for (row in rows) {
            val video = row.videoId?.let { id ->
                val start = row.videoStart?.takeIf { it > 0 } ?: 0
                YouTubeVideo(id, start, row.videoEnd?.takeIf { it > start })
            }
            val songKey = SongMatch.keys(row.artist, row.title).firstOrNull()
            val key = songKey ?: video?.let { "video:${it.id}@${it.startSec}" } ?: continue
            val year = row.year?.takeIf { it in 1900..thisYear }
            val old = byKey[key]
            if (old == null) {
                byKey[key] = PlaylistEntries.Entry(
                    songId = video?.let(PlaylistEntries::videoSongId) ?: "find:$songKey",
                    title = row.title,
                    artist = row.artist,
                    year = year,
                    videoId = video?.id,
                    startSec = video?.startSec?.takeIf { it > 0 },
                    endSec = video?.endSec,
                    kind = row.kind,
                )
                continue
            }
            var better = old
            if (year != null && (old.year == null || year < old.year)) better = better.copy(year = year)
            val oldIsPart = old.startSec != null || old.endSec != null
            val rowIsPart = video != null && (video.startSec > 0 || video.endSec != null)
            if (video != null && (old.videoId == null || (oldIsPart && !rowIsPart))) {
                better = better.copy(
                    songId = PlaylistEntries.videoSongId(video),
                    videoId = video.id,
                    startSec = video.startSec.takeIf { it > 0 },
                    endSec = video.endSec,
                    kind = row.kind,
                )
            }
            byKey[key] = better
        }
        return byKey.values.toList()
    }

    /**
     * What the list says about files added to a tablet by hand, for its songs and for those that aren't in it. A song's
     * year, genre and cover are as in [entries] (the earliest year wins), and so is its id.
     */
    fun tabletSongs(list: Contents, entries: List<SongListEntry>, thisYear: Int): List<TabletSongEntity> {
        val index = index(entries)
        val songs = list.rows.filter { it.tabletFiles.isNotEmpty() }.flatMap { row ->
            val entry = find(index, row.id, row.artist, row.title)
            row.tabletFiles.map { TabletSongEntity(it, entry?.listId ?: row.id, row.artist, row.title, entry?.year, entry?.genre, entry?.coverUrl) }
        }
        val apart = list.tabletSongs.flatMap { row ->
            val year = row.year?.takeIf { it in 1900..thisYear }
            val cover = row.coverUrl?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
            row.tabletFiles.map { TabletSongEntity(it, null, row.artist, row.title, year, row.genre, cover) }
        }
        return (songs + apart).filter { it.artist != null && it.title != null }.distinctBy { it.fileId }
    }

    /** The saved list for looking songs up in with [find]: by artist and title, and by each id. */
    fun index(entries: List<SongListEntry>): Map<String, SongListEntry> {
        val index = HashMap<String, SongListEntry>()
        for (entry in entries) index[entry.key] = entry
        // First as the id a song is known by, then as another id of a song listed twice.
        for (entry in entries) entry.listId?.let { index.putIfAbsent(SongMatch.idKey(it), entry) }
        for (entry in entries) entry.listIds?.split(' ')?.forEach { index.putIfAbsent(SongMatch.idKey(it), entry) }
        return index
    }

    /** The list's entry for a song: by [listId] (a tablet copy's, or a video's), then by full artist, then main artist. */
    fun find(index: Map<String, SongListEntry>, listId: String?, artist: String?, title: String?): SongListEntry? =
        listId?.let { index[SongMatch.idKey(it)] } ?: SongMatch.keys(artist, title).firstNotNullOfOrNull(index::get)
}
