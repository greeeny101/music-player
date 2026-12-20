package io.github.greeeny101.musicplayer.library

import android.util.JsonReader
import android.util.JsonToken
import io.github.greeeny101.musicplayer.data.SongListEntry
import java.io.Reader

/**
 * The owner's song list (decided 2026-12-18): a JSON file of songs with their years and cover pictures,
 * e.g. playlist.json. Only artist, title, year and cover are used for now; phase 6 also plays it as a playlist.
 *
 * Accepted shapes: `{"songs": [ … ]}` or a plain `[ … ]`, each song with `artist`, `song` (or `title`),
 * and optionally `year` and `cover_art`. Anything else in the file is ignored.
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
    )

    /** Reads the file a song at a time, so a large list doesn't need much memory. */
    fun read(reader: Reader): List<Row> {
        val rows = mutableListOf<Row>()
        JsonReader(reader).use { json ->
            json.isLenient = true
            when (json.peek()) {
                JsonToken.BEGIN_ARRAY -> readSongs(json, rows)
                JsonToken.BEGIN_OBJECT -> {
                    json.beginObject()
                    while (json.hasNext()) {
                        if (json.nextName() == "songs" && json.peek() == JsonToken.BEGIN_ARRAY) readSongs(json, rows) else json.skipValue()
                    }
                    json.endObject()
                }
                else -> throw IllegalArgumentException("Not a song list")
            }
        }
        return rows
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
                    "cover_art" -> cover = json.stringOrSkip()
                    "youtube" -> video = readVideo(json)
                    else -> json.skipValue()
                }
            }
            json.endObject()
            rows += Row(artist, title, year, cover, video.first, video.second, video.third)
        }
        json.endArray()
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
     * (the later ones are usually re-releases), and its cover is used if it has one.
     */
    fun entries(rows: List<Row>, thisYear: Int): List<SongListEntry> {
        val best = HashMap<String, SongListEntry>()
        for (row in rows) {
            val year = row.year?.takeIf { it in 1900..thisYear }
            val cover = row.coverUrl?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
            if (year == null && cover == null && row.videoId == null) continue
            for (key in SongMatch.keys(row.artist, row.title)) {
                val old = best[key]
                val entry = when {
                    old == null -> SongListEntry(key, year, cover)
                    year != null && (old.year == null || year < old.year) -> old.copy(year = year, coverUrl = cover ?: old.coverUrl)
                    else -> old.copy(coverUrl = old.coverUrl ?: cover)
                }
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

    /** The list's entry for a song, by full artist first, then main artist. */
    fun find(index: Map<String, SongListEntry>, artist: String?, title: String?): SongListEntry? =
        SongMatch.keys(artist, title).firstNotNullOfOrNull(index::get)
}
