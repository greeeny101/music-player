package io.github.greeeny101.musicplayer.mix

import io.github.greeeny101.musicplayer.model.Decade
import io.github.greeeny101.musicplayer.model.PlaySource

/**
 * Turns the mix, the source and Up Next into short text and back, for saving between restarts
 * and in presets. Anything it can't read is skipped rather than failing.
 */
object MixCodec {

    /** "FIFTIES=20;SIXTIES=70;SEVENTIES=90;…" */
    fun fadersToText(faders: Map<Decade, Int>): String =
        Decade.entries.joinToString(";") { "${it.name}=${faders[it] ?: 0}" }

    fun fadersFromText(text: String?): Map<Decade, Int>? {
        if (text.isNullOrBlank()) return null
        val read = text.split(';').mapNotNull { part ->
            val (name, value) = part.split('=', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
            val decade = Decade.entries.find { it.name == name.trim() } ?: return@mapNotNull null
            val percent = value.trim().toIntOrNull()?.coerceIn(0, 100) ?: return@mapNotNull null
            decade to percent
        }.toMap()
        if (read.isEmpty()) return null
        val fifties = read.values.distinct().singleOrNull() ?: FIFTIES_IN_OLD_MIXES
        return Decade.entries.associateWith { read[it] ?: if (it == Decade.FIFTIES) fifties else 0 }
    }

    /**
     * Mixes saved before the 50s fader came back (2026-12-19) have no 50s value. They get a little,
     * or the same as every other fader if they're all equal ("Everything equal").
     */
    const val FIFTIES_IN_OLD_MIXES = 20

    /** One genre per line (genre names can contain commas). */
    fun genresToText(genres: Set<String>): String = genres.sorted().joinToString("\n")

    fun genresFromText(text: String?): Set<String> =
        text.orEmpty().split('\n').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    /** "everything", or "playlists:shuffle:3,7" / "playlists:inorder:3". */
    fun sourceToText(source: PlaySource): String = when (source) {
        PlaySource.Everything -> "everything"
        is PlaySource.FromPlaylists ->
            "playlists:${if (source.shuffle) "shuffle" else "inorder"}:${source.playlistIds.joinToString(",")}"
    }

    fun sourceFromText(text: String?): PlaySource {
        val parts = text.orEmpty().split(':', limit = 3)
        if (parts.size != 3 || parts[0] != "playlists") return PlaySource.Everything
        val ids = parts[2].split(',').map { it.trim() }.filter { it.isNotEmpty() }
        return if (ids.isEmpty()) PlaySource.Everything else PlaySource.FromPlaylists(ids, shuffle = parts[1] != "inorder")
    }

    /** Up Next as song ids, one per line: "R:" for a request, "M:" for a song from the mix. */
    fun queueToText(items: List<Pair<String, Boolean>>): String =
        items.joinToString("\n") { (id, request) -> (if (request) "R:" else "M:") + id }

    fun queueFromText(text: String?): List<Pair<String, Boolean>> =
        text.orEmpty().split('\n').mapNotNull { line ->
            when {
                line.startsWith("R:") && line.length > 2 -> line.substring(2) to true
                line.startsWith("M:") && line.length > 2 -> line.substring(2) to false
                else -> null
            }
        }
}
