package io.github.greeeny101.musicplayer.playlists

import io.github.greeeny101.musicplayer.library.SongMatch
import io.github.greeeny101.musicplayer.model.YouTubeVideo
import io.github.greeeny101.musicplayer.youtube.YouTubeLinks
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Reading playlist files (step 6c), as chosen with "Import playlist file":
 * - VLC's **.m3u / .m3u8** (`#EXTINF` titles, `#EXTVLCOPT:start-time=` / `stop-time=` for part of a video) and
 *   **.xspf** (location, title, creator, `annotation` as the year, `vlc:option` times). Locations may be files
 *   (any style of path) or YouTube links, as the owner's playlist combiner writes them.
 * - **.csv** from Tune My Music (Amazon Music): `Track name, Artist name, Album, Playlist name, Type, …`, often
 *   the whole library in one file. Only real playlists are kept; Amazon's own "Library Songs / Albums /
 *   Artists" are left out (decided 2026-12-21).
 * - **.txt**: one song a line, "Artist - Title" (or the other way round: matching tries both).
 * The kind comes from the file's name, or from what's in it when the name doesn't say.
 */
object PlaylistFiles {

    /** One song as the file has it. */
    data class Song(
        val title: String,
        val artist: String? = null,
        /** Where the file was, as written (slashes either way, no "file://" or %20). */
        val path: String? = null,
        /** A YouTube link in the file, with the part to play. */
        val video: YouTubeVideo? = null,
        val year: Int? = null,
        /** From a text line: "A - B" may be artist - title or title - artist. */
        val eitherWay: Boolean = false,
    )

    data class Imported(val name: String, val songs: List<Song>)

    /**
     * [GUESSED_TEXT]: a file whose name doesn't say what it is, read as text only if it looks like a song list.
     * [SONG_LIST]: the owner's song list (JSON), which is imported in Fix song info, not here. [NOT_TEXT]: a picture,
     * a music file or similar, picked by mistake.
     */
    enum class Kind { M3U, XSPF, CSV, TEXT, GUESSED_TEXT, SONG_LIST, NOT_TEXT }

    /** A file that isn't a playlist; [message] says what it is, for staff. */
    class NotAPlaylist(message: String) : Exception(message)

    /**
     * The playlists in a file (several only for a CSV); empty if it has no songs.
     * @throws NotAPlaylist for the song list (JSON), files that aren't text, and unknown files that don't look like
     *   one song a line (the song list read as text made a playlist of 65,000 lines, found 2026-12-21).
     */
    fun read(fileName: String, text: String): List<Imported> {
        val clean = text.removePrefix("\uFEFF")
        val name = fileName.substringBeforeLast('.').ifBlank { fileName }.trim().ifEmpty { "Imported playlist" }
        val playlists = when (kindOf(fileName, clean)) {
            Kind.M3U -> listOf(readM3u(name, clean))
            Kind.XSPF -> listOf(readXspf(name, clean))
            Kind.CSV -> readCsv(name, clean)
            Kind.TEXT -> listOf(readText(name, clean))
            Kind.GUESSED_TEXT -> {
                if (!looksLikeSongs(clean)) throw NotAPlaylist("\"$fileName\" doesn't look like a playlist")
                listOf(readText(name, clean))
            }
            Kind.SONG_LIST -> throw NotAPlaylist(
                "\"$fileName\" is a song list, not a playlist. Import it on the tablet: Library › Fix song info › Import song info",
            )
            Kind.NOT_TEXT -> throw NotAPlaylist("\"$fileName\" isn't a playlist file")
        }
        return playlists.filter { it.songs.isNotEmpty() }
    }

    fun kindOf(fileName: String, text: String): Kind {
        val start = text.trimStart().take(200)
        val extension = fileName.substringAfterLast('.', "").lowercase()
        if (extension == "json" || start.startsWith("{") || start.startsWith("[")) return Kind.SONG_LIST
        if (isBinary(text)) return Kind.NOT_TEXT
        when (extension) {
            "m3u", "m3u8" -> return Kind.M3U
            "xspf", "xml" -> return Kind.XSPF
            "csv" -> return Kind.CSV
            "txt" -> return Kind.TEXT
        }
        val firstLine = start.lineSequence().firstOrNull().orEmpty()
        return when {
            start.startsWith("<?xml") || start.startsWith("<playlist") -> Kind.XSPF
            start.startsWith("#EXTM3U") -> Kind.M3U
            ',' in firstLine && firstLine.contains("artist", ignoreCase = true) -> Kind.CSV
            else -> Kind.GUESSED_TEXT
        }
    }

    /** A music file, picture or similar decoded as text: nul characters, or many characters that weren't text. */
    private fun isBinary(text: String): Boolean {
        val sample = text.take(4096)
        if (sample.isEmpty()) return false
        if ('\u0000' in sample) return true
        return sample.count { it == '\uFFFD' } * 20 > sample.length
    }

    /** At least half the lines (other than blank lines and # notes) are "Artist - Title". */
    private fun looksLikeSongs(text: String): Boolean {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toList()
        if (lines.isEmpty()) return true
        return lines.count { splitDash(it) != null } * 2 >= lines.size
    }

    // ------------------------------------------------------------------ VLC .m3u / .m3u8

    private fun readM3u(defaultName: String, text: String): Imported {
        var name = defaultName
        val songs = mutableListOf<Song>()
        var info: String? = null
        var start: Int? = null
        var stop: Int? = null
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.isEmpty() -> continue
                line.startsWith("#PLAYLIST:", ignoreCase = true) -> line.substringAfter(':').trim().takeIf { it.isNotEmpty() }?.let { name = it }
                line.startsWith("#EXTINF:", ignoreCase = true) -> info = line.substringAfter(',', "").trim()
                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val option = line.substringAfter(':')
                    vlcTime(option, "start-time")?.let { start = it }
                    vlcTime(option, "stop-time")?.let { stop = it }
                }
                line.startsWith("#") -> continue
                else -> {
                    song(line, info, null, null, start, stop)?.let(songs::add)
                    info = null
                    start = null
                    stop = null
                }
            }
        }
        return Imported(name, songs)
    }

    // ------------------------------------------------------------------ VLC .xspf

    private fun readXspf(defaultName: String, text: String): Imported {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isExpandEntityReferences = false
            // No outside files or entity tricks: a playlist never needs them.
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        }
        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(text)))
        val root = doc.documentElement
        val name = root.childElements().firstOrNull { it.local == "title" }?.textContent?.trim()?.takeIf { it.isNotEmpty() } ?: defaultName
        val tracks = root.childElements().firstOrNull { it.local == "trackList" }?.childElements()?.filter { it.local == "track" }?.toList().orEmpty()
        val songs = tracks.mapNotNull { track ->
            val fields = track.childElements().toList()
            fun field(tag: String) = fields.firstOrNull { it.local == tag }?.textContent?.trim()?.takeIf { it.isNotEmpty() }
            val options = track.getElementsByTagName("*").let { nodes ->
                (0 until nodes.length).map { nodes.item(it) as Element }.filter { it.local == "option" }.map { it.textContent.trim() }
            }
            val location = field("location") ?: return@mapNotNull null
            val year = field("annotation")?.let { Regex("""^\d{4}$""").find(it)?.value?.toInt() }
            song(
                location = location,
                info = field("title"),
                creator = field("creator"),
                year = year,
                start = options.firstNotNullOfOrNull { vlcTime(it, "start-time") },
                stop = options.firstNotNullOfOrNull { vlcTime(it, "stop-time") },
            )
        }
        return Imported(name, songs)
    }

    private val Element.local: String get() = tagName.substringAfter(':')

    private fun Element.childElements(): Sequence<Element> =
        (0 until childNodes.length).asSequence().map { childNodes.item(it) }.filterIsInstance<Element>()

    // ------------------------------------------------------------------ one song from a location and its title

    /**
     * @param info the title as written: "Artist - Title (1984)" in M3U, "Artist - Title" or "Title" in XSPF
     * @param creator the artist, when the file names one (XSPF)
     */
    private fun song(location: String, info: String?, creator: String?, year: Int?, start: Int?, stop: Int?): Song? {
        val video = YouTubeLinks.video(location)?.let { v ->
            val from = start ?: v.startSec
            YouTubeVideo(v.id, from, stop?.takeIf { it > from })
        }
        if (video == null && Regex("""^[a-z][a-z0-9+.-]*://""", RegexOption.IGNORE_CASE).containsMatchIn(location) &&
            !location.startsWith("file:", ignoreCase = true)
        ) {
            return null // a radio stream or a web page: nothing to play
        }
        val path = if (video == null) cleanPath(location) else null

        var text = info?.trim().orEmpty()
        var foundYear = year
        Regex("""\s*\((\d{4})\)$""").find(text)?.let { m ->
            if (foundYear == null) foundYear = m.groupValues[1].toInt().takeIf { it in 1900..2100 }
            text = text.removeRange(m.range).trim()
        }
        var artist: String? = creator
        var title = text
        if (creator != null) {
            // "a-ha - Take on Me" with creator "a-ha".
            for (dash in listOf(" - ", " – ")) {
                if (title.startsWith(creator + dash, ignoreCase = true)) title = title.substring(creator.length + dash.length)
            }
        } else {
            val split = splitDash(text)
            if (split != null) {
                artist = split.first
                title = split.second
            }
        }
        if (title.isBlank() && path != null) {
            val file = path.substringAfterLast('/').substringBeforeLast('.')
            val split = SongMatch.fromName(file)
            artist = artist ?: split?.first
            title = split?.second ?: file
        }
        if (title.isBlank()) title = video?.let { "YouTube video" } ?: return null
        return Song(title.trim(), artist?.trim()?.takeIf { it.isNotEmpty() }, path, video, foundYear)
    }

    /** "911 - Bodyshakin'" -> ("911", "Bodyshakin'"); no track numbers are taken off (unlike file names). */
    private fun splitDash(text: String): Pair<String, String>? {
        val parts = text.split(" - ", " – ", " — ", limit = 2).map { it.trim() }
        return if (parts.size == 2 && parts.all { it.isNotEmpty() }) parts[0] to parts[1] else null
    }

    /** "start-time=229" in an `#EXTVLCOPT` or `vlc:option`; whole seconds. */
    private fun vlcTime(option: String, name: String): Int? {
        val (key, value) = option.split('=', limit = 2).takeIf { it.size == 2 } ?: return null
        if (!key.trim().equals(name, ignoreCase = true)) return null
        return value.trim().toDoubleOrNull()?.toInt()?.takeIf { it >= 0 }
    }

    /** "file:///sdcard/Music/A%20B.mp3" -> "/sdcard/Music/A B.mp3"; "C:\Music\x.mp3" -> "C:/Music/x.mp3". */
    internal fun cleanPath(location: String): String {
        var p = location.trim()
        if (p.startsWith("file:", ignoreCase = true)) {
            p = p.substring(5).replace(Regex("""^/{2,}"""), "/")
            p = percentDecode(p)
        } else if (Regex("""%[0-9A-Fa-f]{2}""").containsMatchIn(p) && !p.contains(' ')) {
            p = percentDecode(p)
        }
        return p.replace('\\', '/')
    }

    /** Percent-decoding as UTF-8, leaving "+" alone (it's a real plus in file names). */
    private fun percentDecode(text: String): String {
        val out = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '%' && i + 3 <= text.length && text.substring(i + 1, i + 3).toIntOrNull(16) != null) {
                out.write(text.substring(i + 1, i + 3).toInt(16))
                i += 3
            } else {
                out.write(c.toString().toByteArray(Charsets.UTF_8))
                i++
            }
        }
        return out.toString("UTF-8")
    }

    // ------------------------------------------------------------------ CSV (Tune My Music)

    private val libraryLists = setOf("library songs", "library albums", "library artists")
    private val notSongs = setOf("album", "artist", "favorite", "favourite")

    private fun readCsv(defaultName: String, text: String): List<Imported> {
        val rows = csvRows(text)
        val header = rows.firstOrNull()?.map { it.trim().lowercase() } ?: return emptyList()
        fun column(vararg names: String) = names.firstNotNullOfOrNull { n -> header.indexOf(n).takeIf { it >= 0 } }
        val titleAt = column("track name", "title", "song", "track", "song name", "name") ?: return emptyList()
        val artistAt = column("artist name", "artist", "artists", "creator")
        val playlistAt = column("playlist name", "playlist")
        val typeAt = column("type")
        val byList = LinkedHashMap<String, MutableList<Song>>()
        for (row in rows.drop(1)) {
            fun cell(at: Int?) = at?.let { row.getOrNull(it) }?.trim().orEmpty()
            val title = cell(titleAt).takeIf { it.isNotEmpty() } ?: continue
            val list = cell(playlistAt).ifEmpty { defaultName }
            if (list.lowercase() in libraryLists || cell(typeAt).lowercase() in notSongs) continue
            byList.getOrPut(list) { mutableListOf() } += Song(title, cell(artistAt).takeIf { it.isNotEmpty() })
        }
        return byList.map { (name, songs) -> Imported(name, songs) }
    }

    /** Rows of a CSV file: quoted fields may hold commas, line breaks and doubled quotes. */
    internal fun csvRows(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        fun endField() {
            row += field.toString()
            field.clear()
        }
        fun endRow() {
            endField()
            if (row.any { it.isNotBlank() }) rows += row
            row = mutableListOf()
        }
        while (i < text.length) {
            val c = text[i]
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        field.append('"')
                        i++
                    } else {
                        quoted = false
                    }
                } else {
                    field.append(c)
                }
            } else {
                when (c) {
                    '"' -> quoted = true
                    ',' -> endField()
                    '\r' -> {}
                    '\n' -> endRow()
                    else -> field.append(c)
                }
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) endRow()
        return rows
    }

    // ------------------------------------------------------------------ plain text

    private fun readText(name: String, text: String): Imported {
        val songs = text.lineSequence()
            .map { it.trim().replace(Regex("""^\d{1,4}\s*[.)]\s+"""), "") }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { line ->
                splitDash(line)?.let { (artist, title) -> Song(title = title, artist = artist, eitherWay = true) } ?: Song(title = line)
            }
            .toList()
        return Imported(name, songs)
    }
}
