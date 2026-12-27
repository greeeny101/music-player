package io.github.greeeny101.musicplayer.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.security.MessageDigest

class FileIdTest {
    private val music = ByteArray(5000) { (it * 7).toByte() }

    private fun id(name: String, bytes: ByteArray): String {
        val file = Files.createTempFile("file-id", null)
        try {
            Files.write(file, bytes)
            return FileChannel.open(file).use { FileId.of(it, name) }
        } finally {
            Files.delete(file)
        }
    }

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }.take(32)

    private fun id3v2(size: Int, footer: Boolean = false) =
        "ID3".toByteArray() + byteArrayOf(4, 0, if (footer) 0x10 else 0, 0, 0, (size shr 7).toByte(), (size and 0x7f).toByte()) +
            ByteArray(size) { 1 } + if (footer) ByteArray(10) { 2 } else ByteArray(0)

    private val id3v1 = "TAG".toByteArray() + ByteArray(125) { 3 }

    private fun ape(items: Int, header: Boolean): ByteArray {
        val length = items + 32
        val flags = byteArrayOf(0, 0, 0, if (header) 0x80.toByte() else 0)
        val end = "APETAGEX".toByteArray() + ByteArray(4) + byteArrayOf(length.toByte(), (length shr 8).toByte(), 0, 0) + ByteArray(4) + flags + ByteArray(8)
        return (if (header) ByteArray(32) { 4 } else ByteArray(0)) + ByteArray(items) { 5 } + end
    }

    @Test
    fun `an MP3's id is its music, whatever tags are round it`() {
        val plain = id("a.mp3", music)
        assertEquals(sha(music), plain)
        assertEquals(plain, id("07 - Renamed.MP3", id3v2(300) + music))
        assertEquals(plain, id("a.mp3", id3v2(300, footer = true) + music + id3v1))
        assertEquals(plain, id("a.mp3", music + ape(400, header = true) + id3v1))
        assertEquals(plain, id("a.mp3", id3v2(10) + music + ape(400, header = false)))
    }

    @Test
    fun `another encoding has another id`() {
        assertNotEquals(id("a.mp3", music), id("a.mp3", music.reversedArray()))
    }

    @Test
    fun `a FLAC's id is what follows its last metadata block`() {
        fun block(type: Int, size: Int) = byteArrayOf(type.toByte(), 0, (size shr 8).toByte(), size.toByte()) + ByteArray(size) { 9 }
        val one = "fLaC".toByteArray() + block(0, 34) + block(0x84, 100) + music
        val other = id3v2(50) + "fLaC".toByteArray() + block(0, 34) + block(4, 700) + block(0x86, 3000) + music
        assertEquals(sha(music), id("a.flac", one))
        assertEquals(sha(music), id("a.flac", other))
    }

    @Test
    fun `anything else, or a file that isn't what its name says, counts whole`() {
        assertEquals(sha(id3v2(20) + music), id("a.m4a", id3v2(20) + music))
        assertEquals(sha(music), id("a.flac", music))
        val onlyTag = id3v2(20)
        assertEquals(sha(onlyTag), id("a.mp3", onlyTag))
        assertEquals(sha(ByteArray(0)), id("a.mp3", ByteArray(0)))
    }
}
