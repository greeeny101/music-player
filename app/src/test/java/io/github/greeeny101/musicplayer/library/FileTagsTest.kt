package io.github.greeeny101.musicplayer.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream

class FileTagsTest {

    // ---- building made-up FLAC files: "fLaC", then blocks of (last flag + type, 3-byte length, data)

    private fun block(type: Int, data: ByteArray, last: Boolean = false): ByteArray =
        byteArrayOf(
            ((if (last) 0x80 else 0) or type).toByte(),
            (data.size shr 16).toByte(), (data.size shr 8).toByte(), data.size.toByte(),
        ) + data

    private fun le32(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())

    private fun comments(vararg lines: String): ByteArray {
        val out = ByteArrayOutputStream()
        val vendor = "reference libFLAC 1.4.3".toByteArray()
        out.write(le32(vendor.size)); out.write(vendor)
        out.write(le32(lines.size))
        for (line in lines) {
            val b = line.toByteArray(Charsets.UTF_8)
            out.write(le32(b.size)); out.write(b)
        }
        return out.toByteArray()
    }

    private val streamInfo = block(0, ByteArray(34))
    private val picture = block(6, ByteArray(5000) { 7 })
    private val audio = ByteArray(2000) { 0x55 }

    private fun flac(vararg lines: String): ByteArray =
        "fLaC".toByteArray() + streamInfo + picture + block(4, comments(*lines), last = true) + audio

    private fun year(bytes: ByteArray) = FileTags.year(bytes.inputStream())

    @Test
    fun `DATE gives the year, which Android's media list misses`() {
        assertEquals(1986, year(flac("ARTIST=Format Test", "TITLE=FLAC Song", "DATE=1986")))
    }

    @Test
    fun `a full date and lower-case names work`() {
        assertEquals(1984, year(flac("date=1984-05-01")))
        assertEquals(1999, year(flac("Date=1999-12-31T00:00:00")))
    }

    @Test
    fun `the earliest of DATE, ORIGINALDATE, ORIGINALYEAR and YEAR wins`() {
        assertEquals(1982, year(flac("DATE=2008", "ORIGINALDATE=1982-11-30")))
        assertEquals(1975, year(flac("YEAR=1990", "ORIGINALYEAR=1975")))
    }

    @Test
    fun `no year, or nonsense in the year, gives null`() {
        assertNull(year(flac("ARTIST=Someone", "TITLE=Something")))
        assertNull(year(flac("DATE=unknown")))
        assertNull(year(flac("DATE=86")))
    }

    @Test
    fun `other tags that start with digits are ignored`() {
        assertNull(year(flac("TRACKNUMBER=1986", "BPM=1200")))
    }

    @Test
    fun `a file with no tag block gives null`() {
        assertNull(year("fLaC".toByteArray() + block(0, ByteArray(34), last = true) + audio))
    }

    @Test
    fun `a tag block after a big picture is still found`() {
        val bigPicture = block(6, ByteArray(300_000))
        val bytes = "fLaC".toByteArray() + streamInfo + bigPicture + block(4, comments("DATE=1979"), last = true) + audio
        assertEquals(1979, year(bytes))
    }

    @Test
    fun `a stream that skips less than asked still works`() {
        val bytes = flac("DATE=1988")
        val stingy = object : InputStream() {
            val inner = bytes.inputStream()
            override fun read() = inner.read()
            override fun read(b: ByteArray, off: Int, len: Int) = inner.read(b, off, minOf(len, 3))
            override fun skip(n: Long) = inner.skip(minOf(n, 10))
        }
        assertEquals(1988, FileTags.year(stingy))
    }

    @Test
    fun `an ID3 tag in front of the FLAC data is skipped`() {
        val id3Body = ByteArray(200)
        // ID3v2.3 header: "ID3", version 3.0, no flags, size 200 as four 7-bit bytes.
        val id3 = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0, 0, 0, 1, 72) + id3Body
        assertEquals(1983, year(id3 + flac("DATE=1983")))
    }

    @Test
    fun `files that aren't FLAC, cut short, or broken give null without failing`() {
        assertNull(year("ID3 not really".toByteArray()))
        assertNull(year(ByteArray(0)))
        assertNull(year("OggS".toByteArray() + ByteArray(100)))
        val whole = flac("DATE=1986")
        assertNull(year(whole.copyOf(60))) // cut inside the picture
        // A tag block whose count says more lines than there are.
        val broken = "fLaC".toByteArray() + block(4, comments("DATE=1986").copyOf(30), last = true)
        assertNull(year(broken))
    }

    // ---- Ogg Vorbis and Opus (2026-12-22): pages of "OggS", header, segment table, data

    /** [packets] as Ogg pages of stream [serial], at most [perPage] segments a page. */
    private fun oggPages(packets: List<ByteArray>, perPage: Int = 255, serial: Int = 1): List<ByteArray> {
        val segments = mutableListOf<ByteArray>()
        for (packet in packets) {
            var at = 0
            while (packet.size - at >= 255) {
                segments += packet.copyOfRange(at, at + 255)
                at += 255
            }
            segments += packet.copyOfRange(at, packet.size) // shorter than 255 (maybe empty): ends the packet
        }
        return segments.chunked(perPage).mapIndexed { seq, chunk ->
            val out = ByteArrayOutputStream()
            out.write("OggS".toByteArray())
            out.write(byteArrayOf(0, 0)) // version, flags
            out.write(ByteArray(8)) // granule position
            out.write(le32(serial)); out.write(le32(seq)); out.write(ByteArray(4)) // serial, page number, checksum
            out.write(chunk.size)
            chunk.forEach { out.write(it.size) }
            chunk.forEach { out.write(it) }
            out.toByteArray()
        }
    }

    private val vorbisId = "\u0001vorbis".toByteArray(Charsets.ISO_8859_1) + ByteArray(23)
    private val opusId = "OpusHead".toByteArray() + ByteArray(11)
    private val oggAudio = ByteArray(3000) { 0x33 }

    private fun vorbisTags(vararg lines: String) = "\u0003vorbis".toByteArray(Charsets.ISO_8859_1) + comments(*lines) + byteArrayOf(1)
    private fun opusTags(vararg lines: String) = "OpusTags".toByteArray() + comments(*lines)

    private fun ogg(id: ByteArray, tags: ByteArray, perPage: Int = 255): ByteArray =
        oggPages(listOf(id, tags, oggAudio), perPage).reduce(ByteArray::plus)

    @Test
    fun `Ogg Vorbis DATE gives the year`() {
        assertEquals(1979, year(ogg(vorbisId, vorbisTags("ARTIST=Year Test", "TITLE=Ogg DATE", "date=1979"))))
    }

    @Test
    fun `Opus takes the earliest of DATE and ORIGINALDATE`() {
        assertEquals(1975, year(ogg(opusId, opusTags("DATE=2001", "ORIGINALDATE=1975-03-01"))))
        assertEquals(1981, year(ogg(opusId, opusTags("DATE=1981-05-04"))))
    }

    @Test
    fun `tags over several pages, after a big embedded picture, are found`() {
        val picture = "METADATA_BLOCK_PICTURE=" + "A".repeat(200_000)
        val bytes = ogg(opusId, opusTags("TITLE=Big Cover", picture, "DATE=1984"), perPage = 3)
        assertEquals(1984, year(bytes))
    }

    @Test
    fun `a first packet exactly 255 bytes long still ends where it should`() {
        val id = opusId + ByteArray(255 - opusId.size)
        assertEquals(1990, year(ogg(id, opusTags("DATE=1990"))))
    }

    @Test
    fun `another stream's pages in between are skipped`() {
        val mine = oggPages(listOf(vorbisId, vorbisTags("DATE=1977"), oggAudio))
        val other = oggPages(listOf("OpusHead".toByteArray() + ByteArray(11), opusTags("DATE=2020")), serial = 2)
        val bytes = (listOf(mine[0], other[0]) + mine.drop(1)).reduce(ByteArray::plus)
        assertEquals(1977, year(bytes))
    }

    @Test
    fun `Ogg files with no year, another codec, or cut short give null`() {
        assertNull(year(ogg(vorbisId, vorbisTags("TITLE=No Year"))))
        assertNull(year(ogg("\u007fFLAC".toByteArray(Charsets.ISO_8859_1) + ByteArray(20), vorbisTags("DATE=1980"))))
        val whole = ogg(opusId, opusTags("TITLE=Cut", "DATE=1986"))
        assertNull(year(whole.copyOf(70))) // cut inside the tags
        assertNull(year(ogg(opusId, "OpusTags".toByteArray() + comments("DATE=1986").copyOf(20))))
    }

    // ---- the song list's id in the companion's MP3s: made-up ID3 tags

    private fun synchsafe(n: Int) = byteArrayOf((n shr 21 and 0x7f).toByte(), (n shr 14 and 0x7f).toByte(), (n shr 7 and 0x7f).toByte(), (n and 0x7f).toByte())

    private fun be32(n: Int) = byteArrayOf((n shr 24).toByte(), (n shr 16).toByte(), (n shr 8).toByte(), n.toByte())

    private fun frame(name: String, data: ByteArray, version: Int = 3) =
        name.toByteArray() + (if (version == 4) synchsafe(data.size) else be32(data.size)) + ByteArray(2) + data

    private fun userText(name: String, value: String, version: Int = 3) =
        frame("TXXX", byteArrayOf(0) + "$name\u0000$value".toByteArray(Charsets.ISO_8859_1), version)

    private fun mp3(vararg frames: ByteArray, version: Int = 3, flags: Int = 0, padding: Int = 500): ByteArray {
        val body = frames.fold(ByteArray(0)) { all, f -> all + f } + ByteArray(padding)
        return "ID3".toByteArray() + byteArrayOf(version.toByte(), 0, flags.toByte()) + synchsafe(body.size) + body + audio
    }

    private fun listId(bytes: ByteArray) = FileTags.songListId(bytes.inputStream())

    private val id = "MUSICPLAYER_SONG_ID"
    private val title = frame("TIT2", byteArrayOf(0) + "Venus".toByteArray())
    private val cover = frame("APIC", ByteArray(60_000) { 9 })

    @Test
    fun `every kind of song list id is read`() {
        for (value in listOf("djV11Xbc914", "vbK7SmzjK8g@229", "amazon:B001KV8G2S", "tablet:0123456789", "-_aAbB12-_9")) {
            assertEquals(value, listId(mp3(title, userText(id, value))))
        }
    }

    @Test
    fun `the id is found after other TXXX frames and a cover picture`() {
        assertEquals("djV11Xbc914", listId(mp3(title, userText("DEEZER_TRACK_ID", "664107"), cover, userText(id, "djV11Xbc914"))))
    }

    @Test
    fun `ID3 2_4 counts sizes its own way`() {
        // 200 bytes: written differently in 2.3 and 2.4, so a mix-up would lose its place.
        val long = frame("COMM", ByteArray(200) { 1 }, version = 4)
        assertEquals("djV11Xbc914", listId(mp3(long, frame("APIC", ByteArray(60_000), 4), userText(id, "djV11Xbc914", 4), version = 4)))
    }

    @Test
    fun `an extended header is skipped, counted its own way in each version`() {
        val v3 = be32(6) + ByteArray(6)
        val v4 = synchsafe(6) + byteArrayOf(1, 0)
        assertEquals("djV11Xbc914", listId(mp3(v3, userText(id, "djV11Xbc914"), flags = 0x40)))
        assertEquals("djV11Xbc914", listId(mp3(v4, userText(id, "djV11Xbc914", 4), version = 4, flags = 0x40)))
    }

    @Test
    fun `UTF-16 and UTF-8 text are read too`() {
        fun le(s: String) = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + s.toByteArray(Charsets.UTF_16LE)
        val utf16 = byteArrayOf(1) + le(id) + ByteArray(2) + le("djV11Xbc914")
        assertEquals("djV11Xbc914", listId(mp3(frame("TXXX", utf16))))
        val utf8 = byteArrayOf(3) + "$id\u0000djV11Xbc914".toByteArray()
        assertEquals("djV11Xbc914", listId(mp3(frame("TXXX", utf8))))
    }

    @Test
    fun `files without an id, or not MP3s with a tag, give none`() {
        assertNull(listId(mp3(title, userText("DEEZER_TRACK_ID", "664107"), cover)))
        assertNull(listId(mp3(userText(id, ""))))
        assertNull(listId(mp3(userText(id, "two words"))))
        assertNull(listId(mp3(userText("OTHER", id))))
        assertNull(listId(audio))
        assertNull(listId(ByteArray(0)))
        assertNull(listId(flac("DATE=1986")))
    }

    @Test
    fun `cut-off and broken tags give none instead of failing`() {
        val whole = mp3(title, cover, userText(id, "djV11Xbc914"), padding = 0)
        for (size in 0..whole.size - audio.size step 97) listId(whole.copyOf(size))
        assertNull(listId(whole.copyOf(whole.size - audio.size - 5)))
        assertNull(listId(mp3("TIT2".toByteArray() + be32(-1) + ByteArray(2), userText(id, "djV11Xbc914"))))
        assertNull(listId(mp3("TIT2".toByteArray() + be32(Int.MAX_VALUE) + ByteArray(2), userText(id, "djV11Xbc914"))))
    }

    // ---- recording codes

    @Test
    fun `recording codes come from FLAC and MP3 tags`() {
        assertEquals(
            FileTags.Codes("GBBBN7500012", "664107", "0b5bd1a3-9b65-4a5f-9f6d-0e2f3f1f8a11"),
            FileTags.codes(flac("isrc=GBBBN7500012", "DEEZER_TRACK_ID=664107", "MUSICBRAINZ_RECORDING_ID=0b5bd1a3-9b65-4a5f-9f6d-0e2f3f1f8a11").inputStream()),
        )
        fun frame(name: String, text: String): ByteArray {
            val data = byteArrayOf(3) + text.toByteArray()
            return name.toByteArray() + byteArrayOf(0, 0, 0, data.size.toByte(), 0, 0) + data
        }
        val frames = frame("TIT2", "A title") + frame("TSRC", "GBBBN7500012") + frame("TXXX", "DEEZER_TRACK_ID\u0000664107")
        val mp3 = "ID3".toByteArray() + byteArrayOf(4, 0, 0, 0, 0, (frames.size shr 7).toByte(), (frames.size and 0x7f).toByte()) + frames + audio
        assertEquals(FileTags.Codes("GBBBN7500012", "664107"), FileTags.codes(mp3.inputStream()))
        assertEquals(FileTags.Codes(), FileTags.codes(audio.inputStream()))
        assertEquals(FileTags.Codes(), FileTags.codes(ByteArray(0).inputStream()))
    }
}
