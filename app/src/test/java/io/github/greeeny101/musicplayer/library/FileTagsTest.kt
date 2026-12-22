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
}
