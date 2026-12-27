package io.github.greeeny101.musicplayer.library

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.PushbackInputStream

/**
 * Reads what Android's media list doesn't give from a music file's own tags: the year of a FLAC, Ogg Vorbis or Opus
 * file ([year]), and the song list's id in an MP3 ([songListId], step 9b). Plain Kotlin, so it can be tested.
 *
 * Android's media list only takes these files' year from a `YEAR` tag, but most taggers write `DATE`
 * (found 2026-12-22 for FLAC, the same evening for Ogg and Opus: `DATE`, a full date and `ORIGINALDATE`
 * all gave no year, even next to `YEAR`), so most of these songs would otherwise land in No year. All three
 * keep their tags as Vorbis comments near the start of the file; only those are read, not the music.
 * (Called FlacTags until it learnt Ogg and Opus.)
 */
object FileTags {

    /** File endings whose year Android may miss, so the scan asks [year]. */
    val EXTENSIONS = setOf("flac", "ogg", "oga", "opus")

    /** The tags that can hold a year. The earliest one wins, as everywhere else in the app. */
    private val YEAR_TAGS = setOf("DATE", "ORIGINALDATE", "ORIGINALYEAR", "YEAR")

    private val LEADING_YEAR = Regex("""^\s*(\d{4})""")

    /** A FLAC tag block bigger than this is skipped rather than read (real ones are a few KB). */
    private const val MAX_TAG_BLOCK = 1 shl 20

    /** A single tag longer than this (an embedded cover picture in an Ogg file) is skipped unread. */
    private const val MAX_TAG = 4096

    /** Reading an Ogg file's tags gives up after this many bytes (big embedded pictures included). */
    private const val MAX_OGG_TAG_BYTES = 16L shl 20

    private const val VORBIS_COMMENT = 4

    /** File endings that can hold a song list id: the companion's tablet copies are all MP3s. */
    val SONG_ID_EXTENSIONS = setOf("mp3")

    /** The ID3 "TXXX" frame in which the companion writes a song's id from the song list into its tablet copies. */
    private const val SONG_ID_FRAME = "MUSICPLAYER_SONG_ID"

    /** The earliest year in [input]'s tags, or null if it isn't one of these files or has no year. Never throws on bad files. */
    fun year(input: InputStream): Int? = try {
        tags(input)
            ?.filterKeys { it in YEAR_TAGS }
            ?.values?.flatten()
            ?.mapNotNull { LEADING_YEAR.find(it)?.groupValues?.get(1)?.toInt() }
            ?.filter { it in 1000..2999 }
            ?.minOrNull()
    } catch (_: Exception) {
        null
    }

    /** Every tag as upper-case name to values, or null if [input] isn't FLAC, Ogg Vorbis or Opus, or has no tags. */
    internal fun tags(input: InputStream): Map<String, List<String>>? {
        val stream = PushbackInputStream(input, 4)
        var head = readExactly(stream, 4) ?: return null
        // Some FLAC files start with an ID3 tag; skip it.
        if (head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte()) {
            val rest = readExactly(stream, 6) ?: return null
            val size = synchsafe(rest, 2)
            val footer = if (rest[1].toInt() and 0x10 != 0) 10 else 0
            if (!skipExactly(stream, (size + footer).toLong())) return null
            head = readExactly(stream, 4) ?: return null
        }
        return when (String(head, Charsets.ISO_8859_1)) {
            "fLaC" -> flacTags(stream)
            "OggS" -> {
                stream.unread(head)
                oggTags(stream)
            }
            else -> null
        }
    }

    /** FLAC: metadata blocks of (last flag + type, 3-byte length, data); the tags are block 4. */
    private fun flacTags(input: InputStream): Map<String, List<String>>? {
        while (true) {
            val header = readExactly(input, 4) ?: return null
            val last = header[0].toInt() and 0x80 != 0
            val type = header[0].toInt() and 0x7f
            val length = (header[1].toInt() and 0xff shl 16) or (header[2].toInt() and 0xff shl 8) or (header[3].toInt() and 0xff)
            if (type == VORBIS_COMMENT && length <= MAX_TAG_BLOCK) {
                return readComments(ByteArrayInputStream(readExactly(input, length) ?: return null))
            }
            if (last || !skipExactly(input, length.toLong())) return null
        }
    }

    /**
     * Ogg: the first packet says what's inside ("\u0001vorbis" or "OpusHead"), the second holds the tags
     * ("\u0003vorbis" or "OpusTags", then the same Vorbis comments as FLAC).
     */
    private fun oggTags(input: InputStream): Map<String, List<String>>? {
        val packets = OggPackets(input)
        val id = readExactly(packets, 8) ?: return null
        val tagsHeader = when {
            String(id, 0, 7, Charsets.ISO_8859_1) == "\u0001vorbis" -> "\u0003vorbis"
            String(id, Charsets.ISO_8859_1) == "OpusHead" -> "OpusTags"
            else -> return null // e.g. FLAC inside Ogg, which is rare
        }
        packets.nextPacket()
        val header = readExactly(packets, tagsHeader.length) ?: return null
        if (String(header, Charsets.ISO_8859_1) != tagsHeader) return null
        return readComments(packets)
    }

    /**
     * Vorbis comments: little-endian lengths, the encoder's name, a count, then "NAME=value" lines in UTF-8.
     * Lines longer than [MAX_TAG] (pictures) are skipped. Throws if [input] ends too soon.
     */
    private fun readComments(input: InputStream): Map<String, List<String>> {
        fun int(): Int {
            val b = readExactly(input, 4) ?: throw IOException("Short tags")
            return (b[0].toInt() and 0xff) or (b[1].toInt() and 0xff shl 8) or
                (b[2].toInt() and 0xff shl 16) or (b[3].toInt() and 0xff shl 24)
        }
        fun skipText() {
            val n = int()
            if (n < 0 || !skipExactly(input, n.toLong())) throw IOException("Short tags")
        }
        skipText() // the encoder's name
        val count = int()
        val tags = LinkedHashMap<String, MutableList<String>>()
        repeat(count.coerceIn(0, 10_000)) {
            val n = int()
            if (n < 0) throw IOException("Bad tag length")
            if (n > MAX_TAG) {
                if (!skipExactly(input, n.toLong())) throw IOException("Short tags")
                return@repeat
            }
            val line = String(readExactly(input, n) ?: throw IOException("Short tags"), Charsets.UTF_8)
            val eq = line.indexOf('=')
            if (eq > 0) tags.getOrPut(line.substring(0, eq).uppercase()) { mutableListOf() } += line.substring(eq + 1)
        }
        return tags
    }

    /**
     * The packets of an Ogg file's first stream, read one at a time as a stream of bytes; [read] gives -1 at
     * the end of the current packet. Pages are "OggS", 22 bytes of header, a segment count and table, then
     * the data; a segment shorter than 255 bytes ends a packet, which may carry on over several pages.
     */
    private class OggPackets(private val input: InputStream) : InputStream() {
        private var serial: Int? = null
        private var segments = IntArray(0)
        private var nextSegment = 0
        private var left = 0 // bytes left in the current segment
        private var lastSegment = false // the current segment ends the packet
        private var packetDone = false
        private var bytesRead = 0L

        /** Skips what's left of this packet; reading then gives the next one. */
        fun nextPacket() {
            // A stream that won't skip is read instead; one that ends part-way stops here.
            while (ready()) if (skip(left.toLong()) <= 0 && read() < 0) break
            packetDone = false
            lastSegment = false
        }

        /** True if the current packet has a byte to read, moving on to its next segment or page if needed. */
        private fun ready(): Boolean {
            while (left == 0) {
                if (packetDone || lastSegment) {
                    packetDone = true
                    return false
                }
                if (nextSegment >= segments.size && !readPage()) {
                    packetDone = true
                    return false
                }
                if (nextSegment < segments.size) {
                    left = segments[nextSegment++]
                    lastSegment = left < 255
                }
            }
            return true
        }

        /** Reads the next page header of this stream (other streams' pages are skipped); false at the end. */
        private fun readPage(): Boolean {
            while (true) {
                if (bytesRead > MAX_OGG_TAG_BYTES) return false
                val header = readExactly(input, 27) ?: return false
                if (String(header, 0, 4, Charsets.ISO_8859_1) != "OggS") return false
                val pageSerial = (header[14].toInt() and 0xff) or (header[15].toInt() and 0xff shl 8) or
                    (header[16].toInt() and 0xff shl 16) or (header[17].toInt() and 0xff shl 24)
                val table = readExactly(input, header[26].toInt() and 0xff) ?: return false
                val sizes = IntArray(table.size) { table[it].toInt() and 0xff }
                bytesRead += 27 + table.size + sizes.sum()
                if (serial == null) serial = pageSerial
                if (pageSerial != serial) {
                    if (!skipExactly(input, sizes.sum().toLong())) return false
                    continue
                }
                segments = sizes
                nextSegment = 0
                return true
            }
        }

        override fun read(): Int {
            if (!ready()) return -1
            val b = input.read()
            if (b < 0) {
                packetDone = true
                left = 0
                return -1
            }
            left--
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (!ready()) return -1
            val n = input.read(b, off, minOf(len, left))
            if (n < 0) {
                packetDone = true
                left = 0
                return -1
            }
            left -= n
            return n
        }

        override fun skip(n: Long): Long {
            if (n <= 0 || !ready()) return 0
            val s = input.skip(minOf(n, left.toLong()))
            if (s > 0) left -= s.toInt()
            return s
        }
    }

    /**
     * The song list's id of the song in an MP3 made by the companion ("djV11Xbc914", "vbK7SmzjK8g@229",
     * "amazon:B001KV8G2S", "tablet:0123456789"), or null if the file has none. Never throws on bad files.
     *
     * ID3v2.3 or 2.4: a 10-byte header, then frames of (name, size, flags, data) up to the tag's size or the zeros
     * that pad it. Only short "TXXX" frames are read; everything else (covers above all) is skipped unread.
     */
    fun songListId(input: InputStream): String? = try {
        id3UserText(input, SONG_ID_FRAME)?.trim()?.takeIf { id -> id.isNotEmpty() && id.none { it.isWhitespace() } }
    } catch (_: Exception) {
        null
    }

    /** Codes that say which recording a file is, whatever its names say; only sent to the companion, which checks them. */
    data class Codes(val isrc: String? = null, val deezerId: String? = null, val mbRecordingId: String? = null)

    /** The [Codes] in an MP3's, FLAC's, Ogg's or Opus file's tags. Never throws on bad files. */
    fun codes(input: InputStream): Codes = try {
        val found = HashMap<String, String>()
        val stream = PushbackInputStream(input, 3)
        val head = readExactly(stream, 3)
        if (head != null) {
            stream.unread(head)
            if (String(head, Charsets.ISO_8859_1) == "ID3") {
                id3Texts(stream) { name, value ->
                    found.putIfAbsent(name.uppercase(), value)
                    false
                }
            } else {
                tags(stream)?.forEach { (name, values) -> found[name] = values.first() }
            }
        }
        fun text(vararg names: String) = names.firstNotNullOfOrNull { found[it]?.trim()?.ifEmpty { null } }?.take(100)
        Codes(text("TSRC", "ISRC"), text("DEEZER_TRACK_ID"), text("MUSICBRAINZ_RECORDING_ID"))
    } catch (_: Exception) {
        Codes()
    }

    private fun id3UserText(input: InputStream, name: String): String? {
        var found: String? = null
        id3Texts(input) { description, value ->
            if (description == name) found = value
            found != null
        }
        return found
    }

    /** Gives [each] short "TXXX" text by its description, and the recording code by its frame's name, until it says true. */
    private fun id3Texts(input: InputStream, each: (name: String, value: String) -> Boolean) {
        val head = readExactly(input, 10) ?: return
        val version = head[3].toInt()
        if (String(head, 0, 3, Charsets.ISO_8859_1) != "ID3" || version !in 3..4) return
        var left = synchsafe(head, 6)
        if (head[5].toInt() and 0x40 != 0) { // an extended header; 2.4 counts its own 4 size bytes, 2.3 doesn't
            val size = readExactly(input, 4) ?: return
            val more = if (version == 4) synchsafe(size, 0) - 4 else bigEndian(size, 0)
            if (more < 0 || !skipExactly(input, more.toLong())) return
            left -= 4 + more
        }
        while (left > 10) {
            val frame = readExactly(input, 10) ?: return
            if (frame[0].toInt() == 0) return // padding: no more frames
            val size = if (version == 4) synchsafe(frame, 4) else bigEndian(frame, 4)
            left -= 10
            if (size < 0 || size > left) return
            left -= size
            val frameName = String(frame, 0, 4, Charsets.ISO_8859_1)
            if (size in 1..MAX_TAG && (frameName == "TXXX" || frameName == "TSRC")) {
                val data = readExactly(input, size) ?: return
                // A plain text frame is an encoding and the text; a TXXX has a description before it.
                val (name, value) = if (frameName == "TXXX") userText(data) ?: continue else frameName to (texts(data)?.first() ?: continue)
                if (each(name, value)) return
            } else if (!skipExactly(input, size.toLong())) {
                return
            }
        }
    }

    /** A TXXX frame's data: one byte for the encoding, then the description and the value with a zero between them. */
    private fun userText(data: ByteArray): Pair<String, String>? = texts(data)?.takeIf { it.size >= 2 }?.let { it[0] to it[1] }

    private fun texts(data: ByteArray): List<String>? {
        val charset = when (data[0].toInt()) {
            0 -> Charsets.ISO_8859_1
            1 -> Charsets.UTF_16
            2 -> Charsets.UTF_16BE
            3 -> Charsets.UTF_8
            else -> return null
        }
        // In UTF-16 the value starts with a byte order mark of its own.
        return String(data, 1, data.size - 1, charset).split('\u0000').map { it.removePrefix("\uFEFF") }
    }

    /** ID3's sizes: 4 bytes of 7 bits each. */
    private fun synchsafe(b: ByteArray, at: Int): Int =
        (b[at].toInt() and 0x7f shl 21) or (b[at + 1].toInt() and 0x7f shl 14) or
            (b[at + 2].toInt() and 0x7f shl 7) or (b[at + 3].toInt() and 0x7f)

    private fun bigEndian(b: ByteArray, at: Int): Int =
        (b[at].toInt() and 0xff shl 24) or (b[at + 1].toInt() and 0xff shl 16) or
            (b[at + 2].toInt() and 0xff shl 8) or (b[at + 3].toInt() and 0xff)

    private fun readExactly(input: InputStream, n: Int): ByteArray? {
        val bytes = ByteArray(n)
        var got = 0
        while (got < n) {
            val r = input.read(bytes, got, n - got)
            if (r < 0) return null
            got += r
        }
        return bytes
    }

    private fun skipExactly(input: InputStream, n: Long): Boolean {
        var left = n
        while (left > 0) {
            val s = input.skip(left)
            if (s > 0) {
                left -= s
            } else {
                if (input.read() < 0) return false
                left--
            }
        }
        return true
    }
}
