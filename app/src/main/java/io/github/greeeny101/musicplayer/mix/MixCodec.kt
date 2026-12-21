package io.github.greeeny101.musicplayer.mix

import io.github.greeeny101.musicplayer.model.Decade
import io.github.greeeny101.musicplayer.model.PlaySource
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.YouTubeVideo
import io.github.greeeny101.musicplayer.model.youTubeTrack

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

    /**
     * A song in the saved Up Next (or the song playing): a song on the tablet by its id, or a YouTube song
     * with what's needed to show and play it ([video]), since it isn't in the library.
     */
    data class SavedSong(val id: String, val request: Boolean, val video: Track? = null)

    /**
     * One per line: "R:" for a request, "M:" for a song from the mix, then the song id.
     * YouTube songs are "RY:" / "MY:" and then [videoToText].
     */
    fun queueToText(items: List<SavedSong>): String =
        items.joinToString("\n") { item ->
            val flag = if (item.request) "R" else "M"
            if (item.video != null) "${flag}Y:" + videoToText(item.video) else "$flag:" + item.id
        }

    fun queueFromText(text: String?): List<SavedSong> =
        text.orEmpty().split('\n').mapNotNull { line ->
            val flag = line.substringBefore(':', "")
            val rest = line.substringAfter(':', "")
            when (flag) {
                "R", "M" -> rest.takeIf { it.isNotEmpty() }?.let { SavedSong(it, flag == "R") }
                "RY", "MY" -> videoFromText(rest)?.let { SavedSong(it.id, flag == "RY", it) }
                else -> null
            }
        }

    /**
     * "videoId<tab>start<tab>end<tab>length<tab>title<tab>channel<tab>year" (tabs and line breaks in names become
     * spaces). The year (from a playlist, step 6b) may be empty, and texts saved before it have no year at all.
     */
    fun videoToText(track: Track): String {
        val video = track.video ?: return ""
        fun clean(s: String) = s.replace(Regex("[\t\r\n]"), " ")
        return listOf(
            video.id,
            video.startSec.toString(),
            video.endSec?.toString().orEmpty(),
            track.durationSec.toString(),
            clean(track.title),
            clean(track.artist),
            track.year?.toString().orEmpty(),
        ).joinToString("\t")
    }

    fun videoFromText(text: String?): Track? {
        val parts = text.orEmpty().split('\t')
        if (parts.size !in 6..7 || parts[0].length != 11) return null
        val video = YouTubeVideo(parts[0], parts[1].toIntOrNull() ?: 0, parts[2].toIntOrNull())
        return youTubeTrack(video, parts[4], parts[5], parts[3].toIntOrNull() ?: 0).copy(year = parts.getOrNull(6)?.toIntOrNull())
    }
}
