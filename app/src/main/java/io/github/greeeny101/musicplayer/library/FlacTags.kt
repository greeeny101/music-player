package io.github.greeeny101.musicplayer.library

import java.io.InputStream

/**
 * Reads the year straight from a FLAC file's own tags. Plain Kotlin, so it can be tested.
 *
 * Android's media list only takes a FLAC's year from a `YEAR` tag, but most taggers write `DATE`
 * (found 2026-12-22: `DATE`, a full date and `ORIGINALDATE` all gave no year, even next to `YEAR`),
 * so most FLAC songs would otherwise land in No year. Only the tag blocks at the start of the file are
 * read; the music isn't.
 */
object FlacTags {

    /** The tags that can hold a year. The earliest one wins, as everywhere else in the app. */
    private val YEAR_TAGS = setOf("DATE", "ORIGINALDATE", "ORIGINALYEAR", "YEAR")

    private val LEADING_YEAR = Regex("""^\s*(\d{4})""")

    /** A tag block bigger than this is skipped rather than read (real ones are a few KB). */
    private const val MAX_TAG_BLOCK = 1 shl 20

    private const val VORBIS_COMMENT = 4

    /** The earliest year in [input]'s tags, or null if it isn't a FLAC file or has no year. Never throws on bad files. */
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

    /** Every tag as upper-case name to values, or null if [input] isn't a FLAC file or has no tag block. */
    internal fun tags(input: InputStream): Map<String, List<String>>? {
        var head = readExactly(input, 4) ?: return null
        // Some FLAC files start with an ID3 tag; skip it.
        if (head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte()) {
            val rest = readExactly(input, 6) ?: return null
            val size = (rest[2].toInt() and 0x7f shl 21) or (rest[3].toInt() and 0x7f shl 14) or
                (rest[4].toInt() and 0x7f shl 7) or (rest[5].toInt() and 0x7f)
            val footer = if (rest[1].toInt() and 0x10 != 0) 10 else 0
            if (!skipExactly(input, (size + footer).toLong())) return null
            head = readExactly(input, 4) ?: return null
        }
        if (String(head, Charsets.ISO_8859_1) != "fLaC") return null
        while (true) {
            val header = readExactly(input, 4) ?: return null
            val last = header[0].toInt() and 0x80 != 0
            val type = header[0].toInt() and 0x7f
            val length = (header[1].toInt() and 0xff shl 16) or (header[2].toInt() and 0xff shl 8) or (header[3].toInt() and 0xff)
            if (type == VORBIS_COMMENT && length <= MAX_TAG_BLOCK) {
                return parseComments(readExactly(input, length) ?: return null)
            }
            if (last || !skipExactly(input, length.toLong())) return null
        }
    }

    /** A Vorbis comment block: little-endian lengths, then "NAME=value" lines in UTF-8. */
    private fun parseComments(block: ByteArray): Map<String, List<String>> {
        var at = 0
        fun int(): Int {
            if (at + 4 > block.size) throw IllegalArgumentException("Short tag block")
            val v = (block[at].toInt() and 0xff) or (block[at + 1].toInt() and 0xff shl 8) or
                (block[at + 2].toInt() and 0xff shl 16) or (block[at + 3].toInt() and 0xff shl 24)
            at += 4
            return v
        }
        fun text(): String {
            val n = int()
            if (n < 0 || at + n > block.size) throw IllegalArgumentException("Short tag block")
            return String(block, at, n, Charsets.UTF_8).also { at += n }
        }
        text() // the encoder's name
        val count = int()
        val tags = LinkedHashMap<String, MutableList<String>>()
        repeat(count.coerceIn(0, 10_000)) {
            val line = text()
            val eq = line.indexOf('=')
            if (eq > 0) tags.getOrPut(line.substring(0, eq).uppercase()) { mutableListOf() } += line.substring(eq + 1)
        }
        return tags
    }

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
