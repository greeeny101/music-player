package io.github.greeeny101.musicplayer.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream

class FlacTagsTest {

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

    private fun year(bytes: ByteArray) = FlacTags.year(bytes.inputStream())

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
        assertEquals(1988, FlacTags.year(stingy))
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
}
