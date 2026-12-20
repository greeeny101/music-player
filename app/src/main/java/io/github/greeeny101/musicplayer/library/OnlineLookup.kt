package io.github.greeeny101.musicplayer.library

import android.util.Log
import io.github.greeeny101.musicplayer.data.AppDatabase
import io.github.greeeny101.musicplayer.data.Http
import io.github.greeeny101.musicplayer.data.SongEntity
import io.github.greeeny101.musicplayer.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.time.Year

/**
 * Looks up the year of songs that nothing else gives a decade to (decided 2026-12-18), in MusicBrainz,
 * a free music database. Only the artist and title are sent. One request a little over a second apart,
 * as MusicBrainz asks; when it's busy or the tablet is offline, it waits and tries again later.
 * Years found are used straight away and listed in Fix song info to check.
 */
class OnlineLookup(
    private val db: AppDatabase,
    private val http: Http,
    private val scope: CoroutineScope,
    private val songs: StateFlow<List<Track>?>,
) {
    data class Status(
        /** Songs still to look up. */
        val waiting: Int = 0,
        val running: Boolean = false,
        /** Why it has stopped for now, e.g. no internet. */
        val paused: String? = null,
        val found: Int = 0,
        val notFound: Int = 0,
    )

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()

    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var pausedUntil = 0L
    /** How long the next wait is: short when the database is busy, longer when there's no internet. */
    private var busyWaitMs = FIRST_BUSY_WAIT_MS
    private var offlineWaitMs = FIRST_OFFLINE_WAIT_MS
    private var started = false

    fun start() {
        if (started) return
        started = true
        scope.launch(Dispatchers.IO) {
            for (signal in wake) runRound()
        }
        // New or changed songs may need a year.
        scope.launch { songs.collect { if (it != null) wake.trySend(Unit) } }
    }

    /** "Try again" in Fix song info, after an error. */
    fun retryNow() {
        pausedUntil = 0
        busyWaitMs = FIRST_BUSY_WAIT_MS
        offlineWaitMs = FIRST_OFFLINE_WAIT_MS
        _status.value = _status.value.copy(paused = null)
        wake.trySend(Unit)
    }

    private suspend fun runRound() {
        if (System.currentTimeMillis() < pausedUntil) return
        val todo = db.songs().all().filter(::due)
        _status.value = _status.value.copy(waiting = todo.size, running = todo.isNotEmpty())
        for ((i, song) in todo.withIndex()) {
            val year = try {
                lookUp(song.artist!!, song.title)
            } catch (e: IOException) {
                pause(e)
                return
            } catch (_: JSONException) {
                pause(IOException("Unreadable answer"))
                return
            }
            db.songs().setOnlineResult(
                id = song.id,
                year = year,
                status = if (year != null) SongEntity.ONLINE_FOUND else SongEntity.ONLINE_NOT_FOUND,
                at = System.currentTimeMillis(),
            )
            busyWaitMs = FIRST_BUSY_WAIT_MS
            offlineWaitMs = FIRST_OFFLINE_WAIT_MS
            _status.value = _status.value.let {
                it.copy(
                    waiting = todo.size - i - 1,
                    found = it.found + (if (year != null) 1 else 0),
                    notFound = it.notFound + (if (year == null) 1 else 0),
                    paused = null,
                )
            }
            delay(GAP_MS)
        }
        _status.value = _status.value.copy(running = false, waiting = 0)
    }

    private fun due(song: SongEntity): Boolean {
        if (!song.needsLookup || song.artist.isNullOrBlank() || song.missingSince != null) return false
        return when (song.onlineStatus) {
            null -> true
            SongEntity.ONLINE_NOT_FOUND -> System.currentTimeMillis() - (song.onlineCheckedAt ?: 0) > RETRY_NOT_FOUND_MS
            else -> false
        }
    }

    /**
     * MusicBrainz often answers "busy" for a few seconds at a time, so that's retried soon; no internet
     * waits longer. Each failure in a row doubles the wait, up to half an hour.
     */
    private fun pause(e: IOException) {
        Log.w(TAG, "Lookup paused: $e")
        val busy = e is Http.HttpError && (e.code == 503 || e.code == 429)
        val wait = if (busy) busyWaitMs else offlineWaitMs
        if (busy) busyWaitMs = (busyWaitMs * 2).coerceAtMost(MAX_WAIT_MS) else offlineWaitMs = (offlineWaitMs * 2).coerceAtMost(MAX_WAIT_MS)
        pausedUntil = System.currentTimeMillis() + wait
        val why = when {
            busy -> "the music database is busy"
            e is Http.HttpError -> "the music database said no (error ${e.code})"
            else -> "no internet"
        }
        val whenNext = if (wait < 60_000) "in a moment" else "in ${wait / 60_000} min"
        _status.value = _status.value.copy(running = false, paused = "$why, trying again $whenNext")
        scope.launch {
            delay(wait)
            wake.trySend(Unit)
        }
    }

    /** The earliest year the song came out, or null if MusicBrainz doesn't know it. */
    private fun lookUp(artist: String, title: String): Int? {
        val query = "recording:\"${escape(SongMatch.baseTitle(title))}\" AND artist:\"${escape(SongMatch.withoutFeaturing(artist))}\""
        val url = "https://musicbrainz.org/ws/2/recording?fmt=json&limit=25&query=" + URLEncoder.encode(query, "UTF-8")
        val json = JSONObject(http.getText(url))
        val recordings = json.optJSONArray("recordings") ?: return null
        val candidates = (0 until recordings.length()).map { i ->
            val r = recordings.getJSONObject(i)
            val credits = r.optJSONArray("artist-credit")
            val credit = buildString {
                if (credits != null) for (j in 0 until credits.length()) {
                    val c = credits.getJSONObject(j)
                    append(c.optString("name"))
                    append(c.optString("joinphrase"))
                }
            }
            SongMatch.Candidate(
                title = r.optString("title"),
                artist = credit,
                score = r.optInt("score"),
                firstYear = r.optString("first-release-date").take(4).toIntOrNull(),
            )
        }
        return SongMatch.earliestYear(artist, title, candidates, Year.now().value)
    }

    private fun escape(text: String) = text.replace("\\", "\\\\").replace("\"", "\\\"")

    private companion object {
        const val TAG = "OnlineLookup"
        const val GAP_MS = 1_100L
        const val FIRST_BUSY_WAIT_MS = 5_000L
        const val FIRST_OFFLINE_WAIT_MS = 60_000L
        const val MAX_WAIT_MS = 30 * 60_000L
        const val RETRY_NOT_FOUND_MS = 30L * 24 * 60 * 60 * 1000
    }
}
