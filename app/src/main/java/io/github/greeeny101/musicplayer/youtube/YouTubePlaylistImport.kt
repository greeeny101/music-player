package io.github.greeeny101.musicplayer.youtube

import android.util.Log
import io.github.greeeny101.musicplayer.data.AppDatabase
import io.github.greeeny101.musicplayer.data.PlaylistRepository
import io.github.greeeny101.musicplayer.library.SongList
import io.github.greeeny101.musicplayer.playlists.YouTubePlaylists
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * Importing YouTube playlists as tablet copies, updating them, and the daily check for changes (step 6d).
 * Everything here uses the key's 10,000 units a day, never the 100 searches.
 */
class YouTubePlaylistImport(
    private val api: YouTubeApi,
    private val playlists: PlaylistRepository,
    private val db: AppDatabase,
    private val scope: CoroutineScope,
    private val key: () -> String?,
) {
    sealed interface Read {
        /** Ready to save: [seen] is every video YouTube lists, left-out ones included. */
        data class Ready(val listId: String, val title: String, val converted: YouTubePlaylists.Converted, val seen: List<String>) : Read

        /** Can't be imported; [message] says why, for staff. */
        data class Failed(val message: String) : Read
    }

    /** Reads YouTube playlist [listId] and turns its videos into songs. */
    suspend fun read(listId: String): Read {
        YouTubeLinks.cannotImport(listId)?.let { return Read.Failed(it) }
        val k = key()
        if (k.isNullOrBlank()) return Read.Failed("Importing YouTube playlists needs the YouTube key. Add it in Settings")
        return when (val read = api.playlist(listId, k, details = true, country = country())) {
            is YouTubeApi.PlaylistRead.Found -> {
                if (read.items.isEmpty()) return Read.Failed("That playlist has no videos")
                val converted = convert(read.items)
                if (converted.entries.isEmpty()) return Read.Failed("None of that playlist's videos can play here (private, deleted or not allowed in other apps)")
                Read.Ready(listId, read.title.ifBlank { "YouTube playlist" }, converted, read.items.map { it.videoId })
            }
            else -> Read.Failed(problem(read))
        }
    }

    /** Saves [ready] as a new playlist called [name], or into [replaceId]. Returns the playlist's id. */
    suspend fun save(ready: Read.Ready, name: String, replaceId: String?): String =
        playlists.importYouTube(name, ready.listId, ready.converted.entries, ready.seen, replaceId)

    /** "Update from YouTube" for playlist [playlistId]: a message for staff. */
    suspend fun update(playlistId: String, listId: String): String {
        val k = key()
        if (k.isNullOrBlank()) return "Updating from YouTube needs the YouTube key. Add it in Settings"
        return when (val read = api.playlist(listId, k, details = true, country = country())) {
            is YouTubeApi.PlaylistRead.Found -> apply(playlistId, convert(read.items), read.items.map { it.videoId })
            YouTubeApi.PlaylistRead.NotFound -> {
                playlists.youTubePlaylists().find { it.id.toString() == playlistId }?.let { playlists.saveYouTubeCheck(it, null) }
                "That playlist is no longer on YouTube (deleted, or made Private). The tablet's copy stays"
            }
            else -> problem(read)
        }
    }

    /** The same playlist imported again: [ready] updates its tablet copy [playlistId] instead of making another. */
    suspend fun update(playlistId: String, ready: Read.Ready): String = apply(playlistId, ready.converted, ready.seen)

    private suspend fun apply(playlistId: String, converted: YouTubePlaylists.Converted, now: List<String>): String {
        val (added, removed) = playlists.applyYouTubeUpdate(playlistId, converted.entries, now)
            ?: return "That playlist is no longer on the tablet"
        return if (added == 0 && removed == 0) "Up to date with YouTube" else "Updated from YouTube: " + YouTubePlaylists.changeText(added, removed)
    }

    /** About once a day while the app is open and online, looks for changes to each imported YouTube playlist. */
    fun startDailyCheck() {
        scope.launch {
            delay(60_000)
            while (true) {
                checkDue()
                delay(60 * 60_000L)
            }
        }
    }

    private suspend fun checkDue() {
        val k = key()?.takeIf { it.isNotBlank() } ?: return
        val now = System.currentTimeMillis()
        for (p in playlists.youTubePlaylists()) {
            if (p.youTubeCheckedAt != null && now - p.youTubeCheckedAt < CHECK_EVERY_MS) continue
            when (val read = api.playlist(p.youTubeListId!!, k, details = false, country = null)) {
                is YouTubeApi.PlaylistRead.Found -> playlists.saveYouTubeCheck(p, read.items.map { it.videoId })
                YouTubeApi.PlaylistRead.NotFound -> playlists.saveYouTubeCheck(p, null)
                // No internet, or the key is refused: try again in an hour, quietly.
                else -> return
            }
            Log.i(TAG, "Checked YouTube playlist ${p.id}")
        }
    }

    private suspend fun convert(items: List<YouTubePlaylists.Item>): YouTubePlaylists.Converted {
        val index = db.songList().all().associateBy { it.key }
        return YouTubePlaylists.convert(items, Calendar.getInstance().get(Calendar.YEAR)) { artist, title ->
            SongList.find(index, artist, title)?.year
        }
    }

    private fun problem(read: YouTubeApi.PlaylistRead): String = when (read) {
        YouTubeApi.PlaylistRead.NotFound ->
            "That playlist couldn't be read: it's Private, deleted, or the link is wrong. On YouTube, set it to Unlisted or Public, then try again"
        YouTubeApi.PlaylistRead.Offline -> "No internet, so the playlist couldn't be read"
        is YouTubeApi.PlaylistRead.Refused -> when (read.problem) {
            YouTubeText.KeyProblem.USED_UP -> "YouTube's allowance for today is used up. Try again tomorrow"
            YouTubeText.KeyProblem.OTHER -> "YouTube refused to list the playlist. Try again later"
            else -> read.problem.text
        }
        is YouTubeApi.PlaylistRead.Found -> ""
    }

    /**
     * The tablet's country, for videos blocked there. From its time zone (Europe/London → GB), since the bar
     * tablet's language is set to US English.
     */
    private fun country(): String? =
        runCatching { android.icu.util.TimeZone.getRegion(java.util.TimeZone.getDefault().id) }.getOrNull()
            ?.takeIf { it.length == 2 && it != "001" }

    private companion object {
        const val TAG = "YouTubePlaylists"

        /** Checked again after this long (so "once a day" doesn't creep later each day). */
        const val CHECK_EVERY_MS = 20 * 60 * 60_000L
    }
}
