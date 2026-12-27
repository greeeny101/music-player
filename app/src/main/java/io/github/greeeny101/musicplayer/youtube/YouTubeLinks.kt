package io.github.greeeny101.musicplayer.youtube

import io.github.greeeny101.musicplayer.model.YouTubeVideo

/**
 * Reads YouTube and YouTube Music links, as copied from their Share buttons or a browser:
 * youtube.com/watch?v=…, youtu.be/…, music.youtube.com/watch?v=…, /shorts/…, /live/…, /embed/….
 * A start time in the link (`t=1m30s`, `t=90`, `start=90`) is kept, so "Share at 1:30" starts there.
 */
object YouTubeLinks {

    private val VIDEO = Regex(
        """(?:youtube(?:-nocookie)?\.com/(?:watch\?(?:\S*?&)?v=|shorts/|live/|embed/|v/)|youtu\.be/)([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])""",
        RegexOption.IGNORE_CASE,
    )
    private val START = Regex("""[?&#](?:t|start)=([0-9hms]+)""")
    private val PLAYLIST = Regex("""(?:youtube\.com|youtu\.be)/\S*[?&]list=([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE)

    /** The video in [text] (which may have other words around the link), or null. */
    fun video(text: String): YouTubeVideo? {
        val match = VIDEO.find(text) ?: return null
        val rest = text.substring(match.range.first).substringBefore(' ')
        val start = START.find(rest)?.groupValues?.get(1)?.let(::seconds) ?: 0
        return YouTubeVideo(match.groupValues[1], startSec = start)
    }

    /** True if [text] has a YouTube playlist link in it (imported in step 6d). */
    fun isPlaylist(text: String): Boolean = PLAYLIST.containsMatchIn(text)

    /**
     * The playlist in [text]: a playlist link (youtube.com/playlist?list=…, music.youtube.com too), or a video
     * playing inside a playlist (watch?v=…&list=…), or null.
     */
    fun playlistId(text: String): String? = PLAYLIST.find(text)?.groupValues?.get(1)

    /**
     * Why the playlist [listId] can't be imported, or null if it can: YouTube's own Mixes and radio ("RD…") are
     * made up afresh for each person, and a link to Liked videos or Watch later means whoever opens it. (The signed-in
     * owner's own Liked videos are imported from the list in Import YouTube link instead, step 6e.)
     */
    fun cannotImport(listId: String): String? = when {
        listId.startsWith("RD") ->
            "That's one of YouTube's own Mixes, which it makes up for each person. Only playlists someone made can be imported"
        listId in LIKED || listId == "WL" ->
            "A link to Liked videos or Watch later only works for the person it belongs to. Save the songs to a playlist set to Unlisted instead"
        else -> null
    }

    /** Liked videos, on YouTube and YouTube Music. */
    val LIKED = setOf("LL", "LM")

    /** "90", "90s", "1m30s", "1h2m3s" -> seconds; null if it isn't a time. */
    internal fun seconds(text: String): Int? {
        text.toIntOrNull()?.let { return it }
        val parts = Regex("""(\d+)([hms])""").findAll(text).toList()
        if (parts.isEmpty() || parts.sumOf { it.value.length } != text.length) return null
        return parts.sumOf { part ->
            val n = part.groupValues[1].toInt()
            when (part.groupValues[2]) {
                "h" -> n * 3600
                "m" -> n * 60
                else -> n
            }
        }
    }
}
