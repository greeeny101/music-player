package io.github.greeeny101.musicplayer.companion

import io.github.greeeny101.musicplayer.data.SongListEntry
import io.github.greeeny101.musicplayer.library.SongList
import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.UNKNOWN_ARTIST
import io.github.greeeny101.musicplayer.playlists.PlaylistEntries
import java.security.MessageDigest
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Base64

/**
 * One of the tablet's playlists as the companion app reads it (step 9d): a small JSON file in the inbox of the owner's
 * private GitHub repository, one per playlist, replaced each time it's sent. The companion adds its songs to the song
 * list. The file's shape is agreed with the companion (its HANDOFF.md, "For MusicPlayer").
 */
data class InboxPlaylist(
    val name: String,
    val kind: Kind,
    val youTubePlaylistId: String?,
    val keptOut: Boolean,
    /** Month × 100 + day. */
    val joinFrom: Int?,
    val joinTo: Int?,
    val songs: List<Song>,
) {
    /** One of the tablet's playlists as saved, with what its file in the inbox is named after. */
    class Saved(val id: Long, val createdAt: Long, val playlist: InboxPlaylist)

    enum class Kind(val text: String) { FILE("file"), YOUTUBE("youtube"), FOLDER("folder"), HAND_MADE("hand_made") }

    data class Song(
        val artist: String?,
        val title: String?,
        val year: Int? = null,
        val videoId: String? = null,
        val durationSec: Int? = null,
        /** Only for a song that is part of a longer video. */
        val startSec: Int? = null,
        val endSec: Int? = null,
        /** The song list's id, when the list has the song. */
        val id: String? = null,
    )

    /**
     * What makes it worth sending again: the playlist's own details, and which songs it has. Not their years, lengths
     * or ids, which change by themselves when a new song list comes in.
     */
    val signature: String
        get() = hex(
            "SHA-256",
            (listOf(name, kind.text, youTubePlaylistId, keptOut, joinFrom, joinTo) +
                songs.flatMap { listOf(it.artist, it.title, it.videoId, it.startSec, it.endSec) })
                .joinToString("\u0001") { it?.toString().orEmpty() }
                .toByteArray(),
        )

    /** The file, with a song on each line, so what changed is easy to see on GitHub. */
    fun toJson(sentAt: Instant): String = buildString {
        append("{\n")
        append("  \"format\": 1,\n")
        append("  \"name\": ${quote(name)},\n")
        append("  \"kind\": ${quote(kind.text)},\n")
        append("  \"youtube_playlist_id\": ${youTubePlaylistId?.let(::quote)},\n")
        append("  \"kept_out\": $keptOut,\n")
        append("  \"join_from\": $joinFrom,\n")
        append("  \"join_to\": $joinTo,\n")
        append("  \"sent_at\": ${quote(sentAt.truncatedTo(ChronoUnit.SECONDS).toString())},\n")
        append("  \"songs\": [")
        songs.joinTo(this, ",") { "\n    " + it.toJson() }
        append("\n  ]\n}\n")
    }

    private fun Song.toJson(): String = listOfNotNull(
        artist?.let { "\"artist\": ${quote(it)}" },
        title?.let { "\"title\": ${quote(it)}" },
        year?.let { "\"year\": $it" },
        videoId?.let { "\"video_id\": ${quote(it)}" },
        durationSec?.let { "\"duration\": $it" },
        startSec?.let { "\"start\": $it" },
        endSec?.let { "\"end\": $it" },
        id?.let { "\"id\": ${quote(it)}" },
    ).joinToString(", ", "{", "}")

    companion object {
        /**
         * The songs of a saved playlist. [tablet]: every song the tablet knows, missing ones too (a playlist mustn't
         * shrink while the SD card is out); [index]: the owner's song list ([SongList.index]).
         *
         * Long mixes are left out: they aren't songs, and in the song list one could come up at random. So are songs
         * nothing is known about, which the companion would skip.
         */
        fun songs(entries: List<PlaylistEntries.Entry>, tablet: Map<String, Track>, index: Map<String, SongListEntry>): List<Song> =
            entries.filter { it.kind != PlaylistEntries.WHOLE_VIDEO }.mapNotNull { entry ->
                val track = tablet[entry.songId]
                val artist = entry.artist.known() ?: track?.artist.known()
                val title = entry.title.known() ?: track?.title.known()
                val video = entry.video
                val start = entry.startSec?.takeIf { it > 0 }
                val id = track?.knownListId ?: SongList.find(index, video?.listId, artist, title)?.listId
                if ((artist == null || title == null) && video == null && id == null) return@mapNotNull null
                Song(
                    artist = artist,
                    title = title,
                    year = entry.year ?: track?.year,
                    videoId = video?.id,
                    // The tablet's file and the video can be different recordings.
                    durationSec = track?.durationSec?.takeIf { it > 0 && video == null },
                    startSec = if (video == null) null else start ?: entry.endSec?.let { 0 },
                    endSec = entry.endSec?.takeIf { video != null },
                    id = id,
                )
            }.distinctBy { listOf(it.artist, it.title, it.videoId, it.startSec) }

        /**
         * "30 of 40 songs now in it": how many of an opened playlist's songs the newest song list has, of those that
         * are sent (see [songs]). [library]: the tablet's songs by id.
         */
        fun inSongList(playlist: Playlist, library: Map<String, Track>): Pair<Int, Int> {
            val sent = playlist.trackIds.filterNot { it in playlist.byHandOnly }.mapNotNull { playlist.track(it, library) }
                .filter { it.inSongList || it.video != null || (it.artist.known() != null && it.title.known() != null) }
            return sent.count { it.inSongList } to sent.size
        }

        /** Where a playlist's songs came from. A playlist made in the app only holds plain tablet songs. */
        fun kindOf(folder: String?, youTubeListId: String?, entries: List<PlaylistEntries.Entry>): Kind = when {
            folder != null -> Kind.FOLDER
            youTubeListId != null -> Kind.YOUTUBE
            entries.any { it.title != null || it.path != null } -> Kind.FILE
            else -> Kind.HAND_MADE
        }

        /**
         * The playlist's file in the inbox. The time it was made is in the name because the ids start again at 1 when
         * the app's data is wiped, and another playlist's file mustn't be replaced.
         */
        fun path(tabletName: String, playlistId: Long, createdAt: Long): String =
            "inbox/${folderName(tabletName)}/$playlistId-${createdAt / 1000}.json"

        /** The tablet's name as a folder: no slashes, and nothing git refuses. */
        fun folderName(tabletName: String): String =
            tabletName.map { if (it == '/' || it == '\\' || it.isISOControl()) '-' else it }.joinToString("")
                .trim { it.isWhitespace() || it == '.' }
                .take(60).trimEnd { it.isWhitespace() || it == '.' }
                .ifEmpty { "Tablet" }

        /** What GitHub is asked to save: [content] at a path it has under [sha] now, or a new file when that's null. */
        fun putBody(message: String, content: ByteArray, branch: String, sha: String?): ByteArray = listOfNotNull(
            "\"message\": ${quote(message)}",
            "\"content\": \"${Base64.getEncoder().encodeToString(content)}\"",
            "\"branch\": ${quote(branch)}",
            sha?.let { "\"sha\": ${quote(it)}" },
        ).joinToString(", ", "{", "}").toByteArray()

        fun deleteBody(message: String, branch: String, sha: String): ByteArray =
            "{\"message\": ${quote(message)}, \"branch\": ${quote(branch)}, \"sha\": ${quote(sha)}}".toByteArray()

        /** Git's own id for a file with this content, which GitHub wants to see before it replaces the file. */
        fun gitSha(content: ByteArray): String = hex("SHA-1", "blob ${content.size}\u0000".toByteArray() + content)

        private fun hex(algorithm: String, bytes: ByteArray): String =
            MessageDigest.getInstance(algorithm).digest(bytes).joinToString("") { "%02x".format(it) }

        private fun String?.known(): String? = this?.trim()?.takeIf { it.isNotEmpty() && it != UNKNOWN_ARTIST }

        /** A JSON string. Android's own JSON classes can't run in the unit tests. */
        internal fun quote(text: String): String = buildString {
            append('"')
            for (c in text) when {
                c == '"' || c == '\\' -> append('\\').append(c)
                c < ' ' || c == '\u2028' || c == '\u2029' || c.isSurrogate() -> append("\\u%04x".format(c.code))
                else -> append(c)
            }
            append('"')
        }
    }
}
