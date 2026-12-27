package io.github.greeeny101.musicplayer.youtube

import android.util.Log
import io.github.greeeny101.musicplayer.data.AppDatabase
import io.github.greeeny101.musicplayer.data.PlaylistRepository
import io.github.greeeny101.musicplayer.library.SongList
import io.github.greeeny101.musicplayer.playlists.YouTubePlaylists
import io.github.greeeny101.musicplayer.youtube.YouTubeApi.Access
import io.github.greeeny101.musicplayer.youtube.YouTubeApi.Reply
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * Importing YouTube playlists as tablet copies, updating them, and the daily check for changes (step 6d).
 * Everything here uses the 10,000 units a day, never the 100 searches.
 *
 * Playlists are read with the signed-in Google account when there is one (step 6e), else with the owner's key. The
 * account can read its own Private playlists; everything else works as before without one.
 */
class YouTubePlaylistImport(
    private val api: YouTubeApi,
    private val playlists: PlaylistRepository,
    private val db: AppDatabase,
    private val scope: CoroutineScope,
    private val account: GoogleAccount,
    private val key: () -> String?,
) {
    sealed interface Read {
        /** Ready to save: [seen] is every video YouTube lists, left-out ones included. [isPrivate]: only the account can read it. */
        data class Ready(
            val listId: String,
            val title: String,
            val converted: YouTubePlaylists.Converted,
            val seen: List<String>,
            val isPrivate: Boolean,
        ) : Read

        /** Can't be imported; [message] says why, for staff. */
        data class Failed(val message: String) : Read
    }

    /**
     * Reads YouTube playlist [listId] and turns its videos into songs. [own]: chosen from the signed-in account's own
     * playlists, not from a link, so it may be its Liked videos.
     */
    suspend fun read(listId: String, own: Boolean = false): Read {
        if (!own) YouTubeLinks.cannotImport(listId)?.let { return Read.Failed(it) }
        return when (val reply = fetch(listId, details = true)) {
            is Reply.Ok -> {
                val (title, items, isPrivate) = reply.value
                if (items.isEmpty()) return Read.Failed("That playlist has no videos")
                val converted = convert(items)
                if (converted.entries.isEmpty()) return Read.Failed("None of that playlist's videos can play here (private, deleted or not allowed in other apps)")
                Read.Ready(listId, title.ifBlank { "YouTube playlist" }, converted, items.map { it.videoId }, isPrivate)
            }
            null -> Read.Failed("Importing YouTube playlists needs the YouTube key. Add it in Settings")
            else -> Read.Failed(problem(reply))
        }
    }

    /** Saves [ready] as a new playlist called [name], or into [replaceId]. Returns the playlist's id. */
    suspend fun save(ready: Read.Ready, name: String, replaceId: String?): String {
        account.setPrivate(ready.listId, ready.isPrivate)
        return playlists.importYouTube(name, ready.listId, ready.converted.entries, ready.seen, replaceId)
    }

    /** "Update from YouTube" for playlist [playlistId]: a message for staff. */
    suspend fun update(playlistId: String, listId: String): String {
        account.current().cannotRead(listId)?.let { return it }
        return when (val reply = fetch(listId, details = true)) {
            is Reply.Ok -> {
                account.setPrivate(listId, reply.value.isPrivate)
                apply(playlistId, convert(reply.value.items), reply.value.items.map { it.videoId })
            }
            Reply.NotFound -> {
                playlists.youTubePlaylists().find { it.id.toString() == playlistId }?.let { playlists.saveYouTubeCheck(it, null) }
                "That playlist is no longer on YouTube (deleted, or made Private). The tablet's copy stays"
            }
            null -> "Updating from YouTube needs the YouTube key. Add it in Settings"
            else -> problem(reply)
        }
    }

    /** The same playlist imported again: [ready] updates its tablet copy [playlistId] instead of making another. */
    suspend fun update(playlistId: String, ready: Read.Ready): String {
        account.setPrivate(ready.listId, ready.isPrivate)
        return apply(playlistId, ready.converted, ready.seen)
    }

    sealed interface Own {
        data class Found(val lists: List<YouTubeApi.OwnPlaylist>) : Own
        data class Failed(val message: String) : Own
    }

    /** The signed-in account's own playlists, to pick one from. */
    suspend fun own(): Own = when (val reply = account.ask { api.ownPlaylists(it) }) {
        is Reply.Ok -> Own.Found(reply.value)
        // An account with no YouTube channel has no playlists.
        Reply.NotFound -> Own.Found(emptyList())
        Reply.Offline -> Own.Failed("No internet, so the playlists can't be listed")
        null -> Own.Failed("Nobody is signed in to Google")
        else -> Own.Failed(problem(reply))
    }

    /**
     * Playlist [listId], read with the signed-in account, or with the key when nobody is signed in or the account can't
     * be used just now. Null when there's neither.
     */
    private suspend fun fetch(listId: String, details: Boolean): Reply<YouTubeApi.Playlist>? {
        val country = if (details) country() else null
        val withAccount = account.ask { api.playlist(listId, it, details, country) }
        if (withAccount is Reply.Ok || withAccount == Reply.NotFound) return withAccount
        val k = key()
        if (k.isNullOrBlank()) return withAccount
        val withKey = api.playlist(listId, Access.Key(k), details, country)
        // The key can't tell a Private playlist from a deleted one, so what the account said comes first.
        return if (withKey == Reply.NotFound && withAccount != null) withAccount else withKey
    }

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
        val now = System.currentTimeMillis()
        val due = playlists.youTubePlaylists().filter { it.youTubeCheckedAt == null || now - it.youTubeCheckedAt >= CHECK_EVERY_MS }
        if (due.isNotEmpty()) account.tryAgain()
        for (p in due) {
            val listId = p.youTubeListId ?: continue
            // A Private one waits for the owner to sign in again; the others are still checked.
            if (account.current().cannotRead(listId) != null) continue
            when (val reply = fetch(listId, details = false)) {
                is Reply.Ok -> playlists.saveYouTubeCheck(p, reply.value.items.map { it.videoId })
                Reply.NotFound -> playlists.saveYouTubeCheck(p, null)
                Reply.SignIn -> continue
                // No key, no internet, or the key is refused: try again in an hour, quietly.
                else -> return
            }
            Log.i(TAG, "Checked YouTube playlist ${p.id}")
        }
    }

    private suspend fun convert(items: List<YouTubePlaylists.Item>): YouTubePlaylists.Converted {
        val index = SongList.index(db.songList().all())
        return YouTubePlaylists.convert(items, Calendar.getInstance().get(Calendar.YEAR)) { artist, title ->
            SongList.find(index, null, artist, title)?.year
        }
    }

    private suspend fun problem(reply: Reply<*>): String = when (reply) {
        Reply.NotFound -> if (account.current().signedIn) {
            "That playlist couldn't be read: it's someone else's Private one, deleted, or the link is wrong"
        } else {
            "That playlist couldn't be read: it's Private, deleted, or the link is wrong. Set it to Unlisted or Public on YouTube, " +
                "or, if it's the owner's, sign in to Google in Settings"
        }
        Reply.SignIn -> YouTubeAccount.SIGN_IN_AGAIN
        Reply.Offline -> "No internet, so the playlist couldn't be read"
        is Reply.Refused -> when {
            reply.account -> reply.problem.accountText
            reply.problem == YouTubeText.KeyProblem.USED_UP -> "YouTube's allowance for today is used up. Try again tomorrow"
            reply.problem == YouTubeText.KeyProblem.OTHER -> "YouTube refused to list the playlist. Try again later"
            else -> reply.problem.text
        }
        is Reply.Ok -> ""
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
