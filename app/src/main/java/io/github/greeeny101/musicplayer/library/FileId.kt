package io.github.greeeny101.musicplayer.library

import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel
import java.security.MessageDigest

/**
 * The id of a music file added to the tablet by hand, agreed with the companion (its PLAN_TABLET_FILES.md): the first
 * 32 hex digits of the SHA-256 of its music without its tags, so a rename or a tag edit doesn't change it.
 *
 * - MP3: without the ID3v2 tag at the start, and ID3v1 and APEv2 at the end.
 * - FLAC: only what follows the last metadata block.
 * - Everything else: the whole file.
 *
 * Plain Kotlin, so it can be tested. **Never change what it gives**: the companion's matches hang on it.
 */
object FileId {

    /** [pause] is called after each part read, so a long file can be read gently. */
    fun of(file: SeekableByteChannel, fileName: String, pause: () -> Unit = {}): String {
        val size = file.size()
        val (start, end) = when (fileName.substringAfterLast('.', "").lowercase()) {
            "mp3" -> afterId3v2(file, 0) to beforeEndTags(file, size)
            "flac" -> (afterFlacBlocks(file) ?: 0L) to size
            else -> 0L to size
        }.takeIf { (start, end) -> start in 0 until end } ?: (0L to size)
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteBuffer.allocate(PART)
        file.position(start)
        var left = end - start
        while (left > 0) {
            buffer.clear().limit(minOf(left, PART.toLong()).toInt())
            val n = file.read(buffer)
            if (n <= 0) break
            digest.update(buffer.array(), 0, n)
            left -= n
            pause()
        }
        return digest.digest().take(16).joinToString("") { "%02x".format(it) }
    }

    /** Where an ID3v2 tag at [at] ends, its footer included; [at] itself when there's none. */
    private fun afterId3v2(file: SeekableByteChannel, at: Long): Long {
        val head = bytes(file, at, 10) ?: return at
        if (text(head, 0, 3) != "ID3") return at
        val size = (0..3).fold(0L) { sum, i -> (sum shl 7) or (head[6 + i].toLong() and 0x7f) }
        return at + 10 + size + if (head[5].toInt() and 0x10 != 0) 10 else 0
    }

    /** ID3v1 is the last 128 bytes; an APE tag ends just before it, or at the end of the file. */
    private fun beforeEndTags(file: SeekableByteChannel, size: Long): Long {
        var end = size
        if (bytes(file, end - 128, 3)?.let { text(it, 0, 3) } == "TAG") end -= 128
        val foot = bytes(file, end - 32, 32) ?: return end
        if (text(foot, 0, 8) != "APETAGEX") return end
        val length = littleEndian(foot, 12) // the items and this footer, not the header
        val header = if (littleEndian(foot, 20) and 0x80000000L != 0L) 32 else 0
        return (end - length - header).takeIf { length >= 32 && it >= 0 } ?: end
    }

    /** Null when it isn't really a FLAC file. */
    private fun afterFlacBlocks(file: SeekableByteChannel): Long? {
        var at = afterId3v2(file, 0)
        if (bytes(file, at, 4)?.let { text(it, 0, 4) } != "fLaC") return null
        at += 4
        while (true) {
            val head = bytes(file, at, 4) ?: return null
            at += 4 + ((head[1].toLong() and 0xff shl 16) or (head[2].toLong() and 0xff shl 8) or (head[3].toLong() and 0xff))
            if (head[0].toInt() and 0x80 != 0) return at
        }
    }

    private fun bytes(file: SeekableByteChannel, at: Long, count: Int): ByteArray? {
        if (at < 0 || at + count > file.size()) return null
        val buffer = ByteBuffer.allocate(count)
        file.position(at)
        while (buffer.hasRemaining()) if (file.read(buffer) <= 0) return null
        return buffer.array()
    }

    private fun text(b: ByteArray, at: Int, count: Int) = String(b, at, count, Charsets.ISO_8859_1)

    private fun littleEndian(b: ByteArray, at: Int): Long = (3 downTo 0).fold(0L) { sum, i -> (sum shl 8) or (b[at + i].toLong() and 0xff) }

    private const val PART = 1 shl 20
}
