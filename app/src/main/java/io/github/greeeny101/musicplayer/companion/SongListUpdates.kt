package io.github.greeeny101.musicplayer.companion

import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.greeeny101.musicplayer.companion.SongListStatus.Problem
import io.github.greeeny101.musicplayer.data.Http
import io.github.greeeny101.musicplayer.library.SongList
import io.github.greeeny101.musicplayer.library.SongListImporter
import io.github.greeeny101.musicplayer.library.SongListUpdate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

private val Context.companionDataStore by preferencesDataStore(name = "companion")

/**
 * The song list from GitHub (step 9c): the companion app publishes it to the owner's private repository, and the
 * tablet fetches it about once a day while it's open, only when it has changed (GitHub answers "304 Not Modified" to
 * the last `ETag`), and imports it by itself. After each check the tablet's own playlists are sent back the same way,
 * those that changed ([PlaylistInbox], step 9d). Without a key nothing here happens, and the list is imported by hand.
 */
class SongListUpdates(
    private val context: Context,
    private val http: Http,
    private val importer: SongListImporter,
    private val inbox: PlaylistInbox,
    private val report: TabletReport,
    private val scope: CoroutineScope,
) {
    private val store = context.companionDataStore

    private object Keys {
        val REPO = stringPreferencesKey("repo")
        val BRANCH = stringPreferencesKey("branch")
        val TOKEN = stringPreferencesKey("token")
        val API = stringPreferencesKey("api")
        val EXPIRES = longPreferencesKey("expires_at")
        val CHECKED = longPreferencesKey("checked_at")
        val PROBLEM = stringPreferencesKey("problem")

        /** When the tablet's playlists were last gone through, and what went wrong if it won't put itself right. */
        val SENT = longPreferencesKey("playlists_sent_at")
        val SEND_PROBLEM = stringPreferencesKey("playlists_problem")

        /** When the report on this tablet was last sent. */
        val REPORTED = longPreferencesKey("reported_at")

        /** Which list was imported last: GitHub's ETag for it, its version, and the [LIST_READER] that read it. */
        val ETAG = stringPreferencesKey("list_etag")
        val VERSION = intPreferencesKey("list_version")
        val READER = intPreferencesKey("list_reader")
    }

    /** One check, new key or forgotten key at a time. */
    private val lock = Mutex()

    /** What passes by itself (no internet) isn't saved. */
    private val passing = MutableStateFlow<Problem?>(null)
    private val checking = MutableStateFlow(false)

    val status: StateFlow<SongListStatus> = combine(store.data, passing, checking) { saved, passing, checking ->
        SongListStatus(
            connected = saved[Keys.TOKEN] != null,
            checkedAt = saved[Keys.CHECKED],
            expiresAt = saved[Keys.EXPIRES],
            problem = Problem.entries.find { it.name == saved[Keys.PROBLEM] } ?: passing,
            sendProblem = Problem.entries.find { it.name == saved[Keys.SEND_PROBLEM] },
            checking = checking,
        )
    }.stateIn(scope, SharingStarted.Eagerly, SongListStatus())

    /** Looks for a key put on by cable, then checks GitHub, and sends playlists, about once a day while the app is open. */
    fun start() {
        scope.launch {
            pickUpKey()
            delay(60_000)
            while (true) {
                val saved = store.data.first()
                // First, in case one of the others is what crashes the app.
                if (isDue(saved[Keys.REPORTED]) || report.hasNews()) sendReport()
                if (isDue(saved[Keys.CHECKED]) || passing.value != null) check(byHand = false)
                // After the check, so they go with the newest list's ids. On its own when only the sending didn't work.
                if (isDue(saved[Keys.SENT])) sendPlaylists()
                delay(60 * 60_000L)
            }
        }
    }

    /** Never in the future, or a clock put right would stop the checks. */
    private fun isDue(last: Long?): Boolean = last == null || System.currentTimeMillis() - last !in 0 until CHECK_EVERY_MS

    /** The app came on screen: the key may just have been put on, and then the list is fetched straight away. */
    fun onScreen() {
        scope.launch { pickUpKey() }
    }

    /** Check now, which also sends the playlists that changed: returns what to tell staff. */
    suspend fun checkNow(): String {
        val checked = check(byHand = true)
        val list = when (checked) {
            is Checked.Updated -> "Song list updated from GitHub: ${checked.update.summary()}"
            Checked.UpToDate -> "The song list is up to date"
            Checked.NoKey -> "There's no GitHub key on this tablet"
            is Checked.Failed -> status.value.problemText(checked.problem)
        }
        // GitHub didn't answer, or not to this key: once is enough to say so.
        if (checked is Checked.Failed && checked.problem in setOf(Problem.OFFLINE, Problem.LATER, Problem.KEY_REFUSED)) return list
        if (report.hasNews()) sendReport()
        val sent = sendPlaylists() ?: return list
        return listOfNotNull(
            list,
            when (sent.count) {
                0 -> null
                1 -> "1 playlist sent"
                else -> "${sent.count} playlists sent"
            },
            sent.problem?.let {
                if (it.lasting) status.value.problemText(it) else "Not all playlists could be sent just now. The tablet tries again within the hour"
            },
        ).joinToString(". ")
    }

    /** The song list stays; from then on it's imported by hand, and playlists stay on the tablet. */
    suspend fun forgetKey() = lock.withLock {
        store.edit { it.clear() }
        passing.value = null
        Log.i(TAG, "GitHub key forgotten")
    }

    // ------------------------------------------------------------------ the key, by cable

    /**
     * Takes the key from the file the Mac wrote into the app's folder, and deletes the file. The app can read what adb
     * put there, even when adb made the folder: Android hands it to the app when the app starts (tried 2026-12-25).
     */
    private suspend fun pickUpKey() {
        val found = lock.withLock {
            val text = withContext(Dispatchers.IO) { takeKeyFile() } ?: return@withLock false
            val key = CompanionKey.read(text, debug = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
            store.edit { saved ->
                if (key == null) {
                    saved[Keys.PROBLEM] = Problem.KEY_FILE.name
                } else {
                    if (saved[Keys.REPO] != key.repo || saved[Keys.BRANCH] != key.branch) saved.forgetList()
                    saved[Keys.REPO] = key.repo
                    saved[Keys.BRANCH] = key.branch
                    saved[Keys.TOKEN] = key.token
                    if (key.api == CompanionKey.GITHUB) saved.remove(Keys.API) else saved[Keys.API] = key.api
                    saved.remove(Keys.EXPIRES)
                    saved.remove(Keys.PROBLEM)
                    saved.remove(Keys.SEND_PROBLEM)
                }
            }
            Log.i(TAG, if (key == null) "The key file couldn't be read" else "New GitHub key for ${key.repo}")
            key != null
        }
        if (found) {
            check(byHand = false)
            sendPlaylists()
        }
    }

    private fun takeKeyFile(): String? {
        val file = File(context.getExternalFilesDir(null) ?: return null, KEY_FILE)
        if (!file.exists()) return null
        return try {
            val text = if (file.length() <= MAX_KEY_FILE_BYTES) file.readText() else ""
            // Emptied when it can't be deleted, so the key isn't left lying there or read again after Forget key.
            if (!file.delete()) file.writeText("")
            text.ifBlank { null }
        } catch (e: IOException) {
            Log.w(TAG, "Couldn't read the key file (${e.javaClass.simpleName})")
            null
        }
    }

    // ------------------------------------------------------------------ checking GitHub

    private sealed interface Checked {
        data class Updated(val update: SongListUpdate) : Checked
        data object UpToDate : Checked
        data object NoKey : Checked
        data class Failed(val problem: Problem) : Checked
    }

    /** [byHand]: staff asked, so GitHub's list replaces one imported by hand since. */
    private suspend fun check(byHand: Boolean): Checked = lock.withLock {
        val saved = store.data.first()
        val key = keyFrom(saved) ?: return@withLock Checked.NoKey
        checking.value = true
        val file = File(context.cacheDir, "song-list.json")
        try {
            // Fetched again when this version of the app reads more from the list than the one that imported it.
            val known = saved[Keys.READER] == LIST_READER && !(byHand && importer.last.value?.source == SongListUpdate.Source.BY_HAND)
            val result = fetch(key, saved[Keys.ETAG].takeIf { known }, saved[Keys.VERSION].takeIf { known }, file)
            Log.i(TAG, "Checked GitHub for the song list: ${describe(result)}")
            result
        } finally {
            withContext(Dispatchers.IO) { file.delete() }
            checking.value = false
        }
    }

    /** Sends the tablet's playlists that are new or have changed (step 9d); null when there's no key that works. */
    private suspend fun sendPlaylists(): PlaylistInbox.Result? = lock.withLock {
        val saved = store.data.first()
        val key = keyFrom(saved) ?: return@withLock null
        if (saved[Keys.PROBLEM] == Problem.KEY_REFUSED.name) return@withLock null
        checking.value = true
        try {
            val result = inbox.send(key)
            store.edit {
                if (result.problem?.lasting == false) {
                    // It passes by itself, so it's tried again within the hour, also when an earlier round today worked.
                    it.remove(Keys.SENT)
                } else {
                    it[Keys.SENT] = System.currentTimeMillis()
                    if (result.problem != null) it[Keys.SEND_PROBLEM] = result.problem.name else it.remove(Keys.SEND_PROBLEM)
                }
            }
            result
        } finally {
            checking.value = false
        }
    }

    /** How this tablet is doing. Tried again within the hour if it doesn't arrive; nothing is said to staff. */
    private suspend fun sendReport() = lock.withLock {
        val saved = store.data.first()
        val key = keyFrom(saved) ?: return@withLock
        if (saved[Keys.PROBLEM] == Problem.KEY_REFUSED.name) return@withLock
        if (report.send(key)) store.edit { it[Keys.REPORTED] = System.currentTimeMillis() }
    }

    private suspend fun fetch(key: CompanionKey, etag: String?, version: Int?, file: File): Checked {
        val answer = try {
            withContext(Dispatchers.IO) { http.fetch(key.fileUrl(LIST_FILE), file, headers(key, etag), MAX_LIST_BYTES) }
        } catch (e: IOException) {
            Log.i(TAG, "GitHub couldn't be reached (${e.javaClass.simpleName})")
            return failed(Problem.OFFLINE)
        }
        CompanionKey.expiry(answer.header("github-authentication-token-expiration"))?.let { at ->
            store.edit { it[Keys.EXPIRES] = at.toEpochMilli() }
        }
        if (answer.code == 304) return upToDate(etag, version)
        if (answer.code != 200) {
            Log.i(TAG, "GitHub answered ${answer.code}")
            return failed(SongListStatus.problemFor(answer.code, answer.tooMany))
        }
        val newTag = answer.header("etag")
        val list = try {
            withContext(Dispatchers.IO) { file.bufferedReader().use { SongList.read(it) } }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "GitHub's song list couldn't be read (${e.javaClass.simpleName})")
            return failed(Problem.UNREADABLE)
        }
        // The same list with another ETag (GitHub gives each key its own).
        if (list.version != null && list.version == version) return upToDate(newTag, version)
        if (list.rows.size * 2 < importer.songsNow()) return failed(Problem.TOO_SHORT)
        return try {
            val startedAt = System.currentTimeMillis()
            val result = importer.import(list, SongListUpdate.Source.GITHUB)
            upToDate(newTag, list.version)
            Log.i(
                TAG,
                "Imported version ${list.version} in ${System.currentTimeMillis() - startedAt} ms: ${result.update.songs} songs, " +
                    "${result.update.summary()}; ${result.matched} on this tablet are in it",
            )
            Checked.Updated(result.update)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "GitHub's song list couldn't be imported (${e.javaClass.simpleName})")
            failed(Problem.UNREADABLE)
        }
    }

    /** Raw, since the list is over the 1 MB GitHub puts in a JSON answer. */
    private fun headers(key: CompanionKey, etag: String?): Map<String, String> =
        key.headers("application/vnd.github.raw+json") + (if (etag != null) mapOf("If-None-Match" to etag) else emptyMap())

    private suspend fun upToDate(etag: String?, version: Int?): Checked {
        store.edit {
            it[Keys.CHECKED] = System.currentTimeMillis()
            it.remove(Keys.PROBLEM)
            if (etag != null) it[Keys.ETAG] = etag else it.remove(Keys.ETAG)
            if (version != null) it[Keys.VERSION] = version else it.remove(Keys.VERSION)
            it[Keys.READER] = LIST_READER
        }
        passing.value = null
        return Checked.UpToDate
    }

    /** A lasting problem counts as checked, so it's tried again tomorrow (or with Check now), not every hour. */
    private suspend fun failed(problem: Problem): Checked {
        passing.value = problem.takeUnless { it.lasting }
        if (problem.lasting) {
            store.edit {
                it[Keys.CHECKED] = System.currentTimeMillis()
                it[Keys.PROBLEM] = problem.name
            }
        }
        return Checked.Failed(problem)
    }

    private fun MutablePreferences.forgetList() {
        remove(Keys.ETAG)
        remove(Keys.VERSION)
        remove(Keys.CHECKED)
        remove(Keys.SENT)
        remove(Keys.REPORTED)
    }

    private fun describe(result: Checked): String = when (result) {
        is Checked.Updated -> "a new one"
        Checked.UpToDate -> "no change"
        Checked.NoKey -> "no key"
        is Checked.Failed -> result.problem.name
    }

    companion object {
        /** The key on this tablet, for the rescue screen, where nothing else of the app runs. */
        suspend fun savedKey(context: Context): CompanionKey? = keyFrom(context.companionDataStore.data.first())

        private fun keyFrom(saved: Preferences): CompanionKey? = CompanionKey(
            repo = saved[Keys.REPO] ?: return null,
            branch = saved[Keys.BRANCH] ?: return null,
            token = saved[Keys.TOKEN] ?: return null,
            api = saved[Keys.API] ?: CompanionKey.GITHUB,
        )

        private const val TAG = "SongListUpdates"

        /** What the companion's `tools/tablet_key.py` writes. */
        private const val KEY_FILE = "companion.json"
        private const val MAX_KEY_FILE_BYTES = 16 * 1024L

        private const val LIST_FILE = "song-list.json"

        /** The list is about 5 MB. */
        private const val MAX_LIST_BYTES = 50L * 1024 * 1024

        /** Checked again after this long (so "once a day" doesn't creep later each day). */
        private const val CHECK_EVERY_MS = 20 * 60 * 60_000L

        /** Put this up by one when the app reads something new from the list, so every tablet fetches it again. */
        private const val LIST_READER = 2
    }
}
