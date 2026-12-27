package io.github.greeeny101.musicplayer.companion

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.greeeny101.musicplayer.companion.SongListStatus.Problem
import io.github.greeeny101.musicplayer.data.Http
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.Instant

private val Context.inboxDataStore by preferencesDataStore(name = "inbox")

/**
 * Sends the tablet's playlists to the companion app (step 9d), through the repository the song list comes from: one
 * file per playlist, replaced when the playlist has changed since. The companion adds their songs to the song list.
 * [SongListUpdates] says when, and with which key.
 */
class PlaylistInbox(
    private val context: Context,
    private val http: Http,
    /** Every playlist as it is now. */
    private val playlists: suspend () -> List<InboxPlaylist.Saved>,
    private val tabletName: suspend () -> String,
    scope: CoroutineScope,
) {
    /** Kept apart from the key: with a new key for the same repository, nothing needs sending again. */
    private val store = context.inboxDataStore

    /** When each playlist was last sent, by its id. */
    val sentAt: StateFlow<Map<String, Long>> = store.data
        .map { saved -> (saved.sent() - InboxPlaylist.LIBRARY_ID).entries.associate { (id, sent) -> id.toString() to sent.at } }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    /** The songs added by hand, as last sent; [songs] is null when 0.9.3 sent them, which didn't keep the number. */
    data class HandAddedSent(val at: Long, val songs: Int?)

    val handAddedSent: StateFlow<HandAddedSent?> = store.data
        .map { saved -> saved.sent()[InboxPlaylist.LIBRARY_ID]?.let { HandAddedSent(it.at, saved[HAND_ADDED]) } }
        .stateIn(scope, SharingStarted.Eagerly, null)

    /** [count]: playlists sent; [problem]: why the rest, or one of them, wasn't. */
    data class Result(val count: Int, val problem: Problem?)

    /** Sends the playlists that are new or have changed. */
    suspend fun send(key: CompanionKey): Result {
        val repo = "${key.api}/${key.repo}@${key.branch}"
        if (store.data.first()[REPO] != repo) {
            store.edit {
                it.clear()
                it[REPO] = repo
            }
        }
        val now = playlists()
        // A playlist deleted here leaves its file, and its songs stay in the song list (decided 2026-12-23).
        val ids = now.mapTo(HashSet()) { it.id }
        val known = store.data.first().sent()
        if (known.keys.any { it !in ids }) store.edit { saved -> known.keys.filter { it !in ids }.forEach { saved.remove(keyOf(it)) } }
        val tablet = tabletName()
        var count = 0
        var requests = 0
        var waiting = false
        var refused: Problem? = null
        for (saved in now) {
            val playlist = saved.playlist
            val path = saved.path(tablet)
            val last = known[saved.id]
            if (!saved.ready) {
                waiting = true
                continue
            }
            val signature = playlist.signature
            if (last?.path == path && last.signature == signature) continue
            if (last == null && playlist.songs.isEmpty()) continue
            // GitHub asks for a second between changes.
            if (requests++ > 0) delay(1_000)
            try {
                // The tablet has a new name, so its playlists move to another folder.
                if (last != null && last.path != path) {
                    delete(key, last)
                    store.edit { it.remove(keyOf(saved.id)) }
                }
                val at = System.currentTimeMillis()
                val content = playlist.toJson(Instant.ofEpochMilli(at)).toByteArray()
                val songs = if (playlist.songs.size == 1) "1 song" else "${playlist.songs.size} songs"
                put(key, path, content, "${if (playlist.kind == InboxPlaylist.Kind.LIBRARY) "Songs added by hand" else "Playlist"} from $tablet: ${playlist.name} ($songs)", last?.sha?.takeIf { last.path == path })
                store.edit {
                    it[keyOf(saved.id)] = Sent(at, signature, InboxPlaylist.gitSha(content), path).toText()
                    if (playlist.kind == InboxPlaylist.Kind.LIBRARY) it[HAND_ADDED] = playlist.songs.size
                }
                if (playlist.kind != InboxPlaylist.Kind.LIBRARY) count++
            } catch (e: Refused) {
                Log.i(TAG, "GitHub answered ${e.code} to playlist ${saved.id}")
                // Only this playlist's fault: the others may still go.
                if (e.problem != Problem.PLAYLIST_REFUSED) return finished(count, e.problem)
                refused = e.problem
            } catch (e: IOException) {
                Log.i(TAG, "GitHub couldn't be reached (${e.javaClass.simpleName})")
                return finished(count, Problem.OFFLINE)
            }
        }
        // Files still being read: tried again within the hour.
        return finished(count, refused ?: if (waiting) Problem.LATER else null)
    }

    private fun finished(count: Int, problem: Problem?): Result {
        Log.i(TAG, "Sent $count playlists" + if (problem == null) "" else " (${problem.name})")
        return Result(count, problem)
    }

    // ------------------------------------------------------------------ GitHub

    private class Refused(val code: Int, val problem: Problem) : Exception()

    /** Saves [content] at [path]; [sha]: the file as the tablet last sent it, null for a new one. */
    private suspend fun put(key: CompanionKey, path: String, content: ByteArray, message: String, sha: String?) {
        suspend fun ask(sha: String?): Http.Answer = send("PUT", key, path, InboxPlaylist.putBody(message, content, key.branch, sha))
        var answer = ask(sha)
        // Not as the tablet left it: another file is there (an answer that got lost), or it's gone.
        if (answer.code == 409 || answer.code == 422 || (answer.code == 404 && sha != null)) {
            val there = shaOf(key, path)
            if (there == InboxPlaylist.gitSha(content)) return
            delay(1_000)
            answer = ask(there)
        }
        if (answer.code !in 200..299) throw refusal(answer)
    }

    /** Deletes a file as the tablet last sent it. One that's gone, or that somebody has changed since, is left as it is. */
    private suspend fun delete(key: CompanionKey, sent: Sent) {
        val message = "The tablet has a new name, so its playlist moves"
        val answer = send("DELETE", key, sent.path, InboxPlaylist.deleteBody(message, key.branch, sent.sha))
        when (answer.code) {
            in 200..299 -> delay(1_000)
            404, 409, 422 -> Log.i(TAG, "The old file wasn't deleted (${answer.code})")
            else -> throw refusal(answer)
        }
    }

    /** Git's id for the file that's at [path] now; null when there's none. */
    private suspend fun shaOf(key: CompanionKey, path: String): String? = withContext(Dispatchers.IO) {
        val file = File(context.cacheDir, "inbox-file.json")
        try {
            // "object" gives the id of files too big for the usual answer as well.
            val answer = http.fetch(key.fileUrl(path), file, key.headers("application/vnd.github.object+json"), MAX_FILE_BYTES)
            when (answer.code) {
                200 -> JSONObject(file.readText()).getString("sha")
                404 -> null
                else -> throw refusal(answer)
            }
        } catch (e: JSONException) {
            throw IOException(e)
        } finally {
            file.delete()
        }
    }

    private suspend fun send(method: String, key: CompanionKey, path: String, body: ByteArray): Http.Answer =
        withContext(Dispatchers.IO) { http.send(method, key.saveUrl(path), body, key.headers("application/vnd.github+json")) }

    private fun refusal(answer: Http.Answer) = Refused(answer.code, SongListStatus.sendProblemFor(answer.code, answer.tooMany))

    // ------------------------------------------------------------------ what was sent

    /** [sha]: git's id for the file sent, which GitHub wants to see before it's replaced. */
    private data class Sent(val at: Long, val signature: String, val sha: String, val path: String) {
        fun toText() = "$at $signature $sha $path"

        companion object {
            fun fromText(text: String): Sent? {
                val parts = text.split(' ', limit = 4)
                return Sent(parts[0].toLongOrNull() ?: return null, parts.getOrNull(1) ?: return null, parts.getOrNull(2) ?: return null, parts.getOrNull(3) ?: return null)
            }
        }
    }

    private fun Preferences.sent(): Map<Long, Sent> = asMap().entries.mapNotNull { (key, value) ->
        val id = key.name.removePrefix(PLAYLIST).takeIf { key.name.startsWith(PLAYLIST) }?.toLongOrNull() ?: return@mapNotNull null
        Sent.fromText(value as? String ?: return@mapNotNull null)?.let { id to it }
    }.toMap()

    private fun keyOf(playlistId: Long) = stringPreferencesKey(PLAYLIST + playlistId)

    private companion object {
        const val TAG = "PlaylistInbox"
        const val PLAYLIST = "playlist_"
        val REPO = stringPreferencesKey("repo")
        val HAND_ADDED = intPreferencesKey("hand_added_songs")

        /** The companion reads files up to 10 MB; GitHub's answer has them in base64. */
        const val MAX_FILE_BYTES = 20L * 1024 * 1024
    }
}
