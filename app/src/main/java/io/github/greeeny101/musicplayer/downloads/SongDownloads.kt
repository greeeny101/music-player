package io.github.greeeny101.musicplayer.downloads

import android.content.Context
import android.content.pm.ApplicationInfo
import android.media.MediaMetadataRetriever
import android.util.Log
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.greeeny101.musicplayer.companion.CompanionKey
import io.github.greeeny101.musicplayer.companion.InboxPlaylist
import io.github.greeeny101.musicplayer.data.AppDatabase
import io.github.greeeny101.musicplayer.data.Http
import io.github.greeeny101.musicplayer.data.SongDownloadEntity
import io.github.greeeny101.musicplayer.data.SongListEntry
import io.github.greeeny101.musicplayer.data.ToDelete
import io.github.greeeny101.musicplayer.downloads.SongDownloadPlan.Copy
import io.github.greeeny101.musicplayer.downloads.SongDownloadPlan.Outcome
import io.github.greeeny101.musicplayer.downloads.SongDownloadStatus.Problem
import io.github.greeeny101.musicplayer.library.FileTags
import io.github.greeeny101.musicplayer.library.LibraryRepository
import io.github.greeeny101.musicplayer.library.RemovedForGood
import io.github.greeeny101.musicplayer.library.SongList
import io.github.greeeny101.musicplayer.model.UNKNOWN_ARTIST
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.LocalDate

private val Context.songDownloadStore by preferencesDataStore(name = "song_downloads")

/**
 * New songs over the internet (decided 2026-12-30, docs/plan-songs-over-internet.md): about once a day, while the app is
 * open, the companion's copies that this tablet hasn't got are downloaded one at a time into `Music/Library`, the same
 * files under the same names as the cable sync's. The key for it comes through the private GitHub repository.
 *
 * Nothing here may hold up an update of the app or stop the music: whatever goes wrong is noted and tried again later.
 */
class SongDownloads(
    private val context: Context,
    private val http: Http,
    private val db: AppDatabase,
    private val library: LibraryRepository,
    private val folder: SongFolder,
    private val gitHubKey: suspend () -> CompanionKey?,
    private val tabletName: suspend () -> String,
    private val removed: StateFlow<RemovedForGood?>,
    /** Android lets the app use the internet now (see UpdateRules.hasInternet). */
    private val mayUseInternet: () -> Boolean,
    /** A video is playing or a phone is sending songs: the Wi-Fi is theirs. */
    private val giveWay: () -> Boolean,
    /** Songs playing or in Up Next, whose files can't go now. */
    private val inUse: () -> Set<String>,
    private val scope: CoroutineScope,
) {
    private val store = context.songDownloadStore

    private object Keys {
        val URL = stringPreferencesKey("url")
        val KEY = stringPreferencesKey("key")

        /** When a round was last finished: everything there was, or as much as one day may bring. */
        val ROUND = longPreferencesKey("round_at")
        val CHECKED = longPreferencesKey("checked_at")
        val PROBLEM = stringPreferencesKey("problem")

        /** Days are counted since 1970. */
        val FIRST_DAY = longPreferencesKey("first_day")
        val DAY = longPreferencesKey("day")
        val DAY_COUNT = intPreferencesKey("day_count")
        val EVER = intPreferencesKey("ever")
        val ARRIVED = longPreferencesKey("arrived_at")
        val WAITING = intPreferencesKey("waiting")
        val FAILED = intPreferencesKey("failed")
        val CHANGED = intPreferencesKey("changed")
    }

    private val lock = Mutex()
    private val working = MutableStateFlow(false)
    private val debug = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    /** Unfinished downloads wait here, by the copy's checksum, and carry on after the app was closed. */
    private val parts = File(context.filesDir, "song-downloads")

    val status: StateFlow<SongDownloadStatus> = combine(store.data, working, db.songDownloads().observeToDelete()) { saved, working, old ->
        statusFrom(saved, working, old)
    }.stateIn(scope, SharingStarted.Eagerly, SongDownloadStatus())

    private fun statusFrom(saved: Preferences, working: Boolean, old: ToDelete) = SongDownloadStatus(
        connected = saved[Keys.KEY] != null,
        arrivedAt = saved[Keys.ARRIVED],
        arrivedThatDay = saved[Keys.DAY_COUNT] ?: 0,
        arrivedEver = saved[Keys.EVER] ?: 0,
        checkedAt = saved[Keys.CHECKED],
        waiting = saved[Keys.WAITING] ?: 0,
        failed = saved[Keys.FAILED] ?: 0,
        changed = saved[Keys.CHANGED] ?: 0,
        toDelete = old.count,
        toDeleteBytes = old.bytes,
        problem = Problem.entries.find { it.name == saved[Keys.PROBLEM] },
        working = working,
    )

    fun start() {
        scope.launch {
            // After the song list's own check, so what's new in it is known by then.
            delay(3 * 60_000L)
            while (true) {
                val last = store.data.first()[Keys.ROUND]
                if (last == null || System.currentTimeMillis() - last !in 0 until EVERY_MS) round()
                delay(20 * 60_000L)
            }
        }
    }

    /** Check now, in Settings: today's songs come straight away, also a key that was only just sent. */
    fun checkNow() {
        scope.launch { round() }
    }

    /** With Forget key. Songs that came stay. */
    suspend fun forgetKey() = lock.withLock {
        store.edit {
            it.remove(Keys.URL)
            it.remove(Keys.KEY)
            it.remove(Keys.PROBLEM)
            it.remove(Keys.WAITING)
        }
    }

    /** For the tablet's report to the private repository; null without a key. */
    fun forReport(): JSONObject? {
        val now = status.value
        if (!now.connected) return null
        return JSONObject()
            .put("arrived", now.arrivedEver)
            .put("waiting", now.waiting)
            .put("failed", now.failed)
            .put("changed", now.changed)
            .put("to_delete", now.toDelete)
            .putOpt("problem", now.problem?.name)
    }

    // ------------------------------------------------------------------ one round

    private suspend fun round() {
        if (!lock.tryLock()) return
        try {
            if (!mayUseInternet() || !library.hasPermission()) return
            readKey()
            val server = savedServer() ?: return finished()
            working.value = true
            withContext(Dispatchers.IO) { folder.clearUnfinished() }
            fetch(server)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            // Tried again at the next turn. The kind of error only: its text could hold an address.
            Log.w(TAG, "Stopped (${e.javaClass.simpleName})")
            if (e is IOException) runCatching { problem(Problem.OFFLINE) } else runCatching { finished() }
        } finally {
            working.value = false
            lock.unlock()
        }
    }

    private suspend fun fetch(server: SongServer) {
        val manifest = manifest(server) ?: return
        deleteOldOwn()
        val plan = settle(manifest)
        var waiting = plan.get.size
        var failed = 0
        var full = false
        store.edit {
            it[Keys.CHECKED] = System.currentTimeMillis()
            it[Keys.WAITING] = waiting
            it[Keys.CHANGED] = plan.changed
            it[Keys.FAILED] = 0
            it.remove(Keys.PROBLEM)
        }
        withContext(Dispatchers.IO) { forgetOldParts(plan.get) }
        Log.i(TAG, "${manifest.files.size} songs listed, ${plan.get.size} to download, ${plan.changed} changed, ${plan.replace.size} replaced")

        var sinceScan = 0
        try {
            for (copy in plan.get) {
                if (allowance() == 0 || failed >= MAX_FAILURES) break
                while (giveWay()) delay(15_000)
                // The next turn carries on, within the hour.
                if (!mayUseInternet()) return
                if (withContext(Dispatchers.IO) { !folder.hasRoomFor(copy.size) }) {
                    full = true
                    break
                }
                when (val got = get(server, copy)) {
                    Got.SAVED -> {
                        arrived()
                        waiting--
                        if (++sinceScan >= SCAN_EVERY) {
                            library.scan()
                            sinceScan = 0
                        }
                    }
                    Got.LEFT_OUT -> waiting--
                    Got.FAILED -> failed++
                    Got.KEY_REFUSED -> return finished(Problem.KEY_REFUSED)
                    Got.OFFLINE -> return problem(Problem.OFFLINE)
                }
                store.edit {
                    it[Keys.WAITING] = waiting
                    it[Keys.FAILED] = failed
                }
            }
            finished(if (full) Problem.FULL else null)
        } finally {
            if (sinceScan > 0 || plan.replace.isNotEmpty()) {
                library.scan()
                // Old copies go out of the way once their new one is in the library.
                settle(manifest)
            }
        }
    }

    /** What to download, with the To delete list brought up to date on the way. */
    private suspend fun settle(manifest: SongDownloadPlan.Manifest): SongDownloadPlan.Result {
        val dao = db.songDownloads()
        val old = dao.toDeleteIds().toSet()
        val known = dao.all()
        val byPath = known.associateBy { SongDownloadPlan.key(it.path) }
        val songList = library.songListIndex()
        val removedNow = removed.first { it != null }!!
        val own = library.ownFileIds().toSet()
        val plan = withContext(Dispatchers.IO) {
            val tablet = folder.list().map { it.copy(toDelete = it.id in old) }
            val plan = SongDownloadPlan.plan(
                manifest,
                tablet,
                known.map { row -> SongDownloadPlan.Known(row.path, row.sha256, Outcome.entries.find { it.name == row.outcome } ?: Outcome.SAVED) },
                own,
            ) { copy -> isRemoved(copy, byPath[SongDownloadPlan.key(copy.path)], songList, removedNow) }
            plan.copy(get = plan.get.filterNot { it.path !in tablet.map { file -> file.path } && folder.hasFile(it.path) })
        }
        if (plan.restore.isNotEmpty()) dao.restore(plan.restore.map { it.id })
        val now = System.currentTimeMillis()
        // One that's playing or in Up Next keeps its place until a later round: leaving the library would cut it off.
        val playing = inUse()
        for ((from, to) in plan.replace) if (from.id.toString() !in playing && dao.replace(from.id, to.id, now)) Log.i(TAG, "An old copy made way for its new one")
        return plan
    }

    /** By what its file said when it was here before, else by its path and the song list. */
    private fun isRemoved(copy: Copy, before: SongDownloadEntity?, songList: Map<String, SongListEntry>, removed: RemovedForGood): Boolean {
        if (removed.isEmpty) return false
        if (before?.outcome == Outcome.REMOVED.name) {
            return removed.matches(SongDownloadPlan.trackOf(before.artist ?: UNKNOWN_ARTIST, before.title.orEmpty(), before.listId, before.listId != null))
        }
        val (artist, title) = SongDownloadPlan.namesFrom(copy.path)
        val listId = SongList.find(songList, null, artist, title)?.listId
        return removed.matches(SongDownloadPlan.trackOf(artist, title, listId, false))
    }

    /** MusicPlayer's own files on the To delete list since an earlier round. Files that came by cable stay until April. */
    private suspend fun deleteOldOwn() {
        val old = db.songDownloads().toDeleteIds().toSet()
        if (old.isEmpty()) return
        val playing = inUse()
        val gone = withContext(Dispatchers.IO) {
            folder.list().filter { it.mine && it.id in old && it.id.toString() !in playing && folder.delete(it.id) }
        }
        if (gone.isNotEmpty()) library.forgetDeleted(gone.map { it.id.toString() })
    }

    // ------------------------------------------------------------------ one song

    private enum class Got { SAVED, LEFT_OUT, FAILED, KEY_REFUSED, OFFLINE }

    private suspend fun get(server: SongServer, copy: Copy): Got {
        val part = File(parts, "${copy.sha256.ifEmpty { "copy-${copy.id}-${copy.updated}" }}.part")
        // A cut-off download carries on; a damaged one starts again.
        var cut = 0
        var damaged = 0
        while (true) {
            val answer = try {
                withContext(Dispatchers.IO) {
                    parts.mkdirs()
                    if (part.length() == copy.size) null else server.download(http, copy, part)
                }
            } catch (e: IOException) {
                Log.i(TAG, "Cut off (${e.javaClass.simpleName})")
                if (++cut >= TRIES || !mayUseInternet()) return Got.OFFLINE
                delay(5_000L * cut)
                continue
            }
            when (answer?.code) {
                null, 200, 206 -> Unit
                401, 403 -> return Got.KEY_REFUSED
                404, 416 -> return Got.FAILED.also { withContext(Dispatchers.IO) { part.delete() } }
                else -> return Got.OFFLINE
            }
            val good = withContext(Dispatchers.IO) { part.length() == copy.size && (copy.sha256.isEmpty() || sha256(part) == copy.sha256) }
            if (good) break
            Log.w(TAG, "A song arrived damaged")
            withContext(Dispatchers.IO) { part.delete() }
            if (++damaged >= 2) return Got.FAILED
        }
        return withContext(Dispatchers.IO) { keep(copy, part) }
    }

    private suspend fun keep(copy: Copy, part: File): Got {
        val listId = part.inputStream().buffered().use { FileTags.songListId(it) }
        val (artist, title) = names(part)
        val row = SongDownloadEntity(copy.path, copy.sha256, Outcome.SAVED.name, System.currentTimeMillis(), artist, title, listId)
        try {
            // The file itself knows best which song it is.
            if (removed.value?.matches(SongDownloadPlan.trackOf(artist ?: UNKNOWN_ARTIST, title.orEmpty(), listId, listId != null)) == true) {
                db.songDownloads().save(row.copy(outcome = Outcome.REMOVED.name))
                return Got.LEFT_OUT
            }
            // An older version MusicPlayer made itself; the scan gives the new file its settings and places in playlists.
            val old = folder.list().find { SongDownloadPlan.key(it.path) == SongDownloadPlan.key(copy.path) }
            if (old != null && (!old.mine || old.id.toString() in inUse() || !folder.delete(old.id))) return Got.FAILED
            val id = folder.save(part, copy.path, copy.updated)
            db.songDownloads().save(if (id == null) row.copy(outcome = Outcome.REFUSED.name) else row)
            return if (id == null) Got.FAILED else Got.SAVED
        } finally {
            part.delete()
        }
    }

    private fun names(file: File): Pair<String?, String?> {
        val tags = MediaMetadataRetriever()
        return try {
            tags.setDataSource(file.path)
            tags.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST) to tags.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
        } catch (_: RuntimeException) {
            null to null
        } finally {
            tags.release()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Only halves of songs still wanted are worth their room. */
    private fun forgetOldParts(wanted: List<Copy>) {
        val names = wanted.mapTo(HashSet()) { "${it.sha256}.part" }
        parts.listFiles()?.filterNot { it.name in names }?.forEach { it.delete() }
    }

    // ------------------------------------------------------------------ the key and the list

    /**
     * The key the companion put in the private repository for this tablet. One that isn't there (or GitHub not answering)
     * leaves the saved one; a file without a key in it takes it away.
     */
    private suspend fun readKey() {
        val gitHub = gitHubKey() ?: return
        val name = InboxPlaylist.folderName(tabletName())
        val file = File(context.cacheDir, "songs-key.json")
        val text = try {
            withContext(Dispatchers.IO) {
                val answer = http.fetch(gitHub.fileUrl("keys/$name.json"), file, gitHub.headers("application/vnd.github.raw+json"), 16 * 1024L)
                if (answer.code == 200) file.readText() else null
            }
        } catch (e: IOException) {
            null
        } finally {
            withContext(Dispatchers.IO) { file.delete() }
        } ?: return
        val server = SongServer.read(text, debug)
        val saved = savedServer()
        if (server?.url == saved?.url && server?.key == saved?.key) return
        store.edit {
            if (server == null) {
                it.remove(Keys.URL)
                it.remove(Keys.KEY)
            } else {
                it[Keys.URL] = server.url
                it[Keys.KEY] = server.key
            }
            it.remove(Keys.PROBLEM)
        }
        Log.i(TAG, if (server == null) "No key for songs any more" else "New key for songs")
    }

    private suspend fun savedServer(): SongServer? {
        val saved = store.data.first()
        return SongServer.of(saved[Keys.URL] ?: return null, saved[Keys.KEY] ?: return null, debug)
    }

    private suspend fun manifest(server: SongServer): SongDownloadPlan.Manifest? {
        val file = File(context.cacheDir, "songs-list.json")
        try {
            val answer = withContext(Dispatchers.IO) { server.manifest(http, file) }
            if (answer.code != 200) {
                Log.i(TAG, "The companion answered ${answer.code}")
                when {
                    answer.code == 401 || answer.code == 403 -> finished(Problem.KEY_REFUSED)
                    answer.code == 429 || answer.code >= 500 -> problem(Problem.OFFLINE)
                    else -> finished(Problem.NO_LIST)
                }
                return null
            }
            return try {
                withContext(Dispatchers.IO) { SongServer.readManifest(file.readText()) }
            } catch (e: IOException) {
                finished(Problem.NO_LIST)
                null
            }
        } finally {
            withContext(Dispatchers.IO) { file.delete() }
        }
    }

    // ------------------------------------------------------------------ keeping count

    private suspend fun allowance(): Int {
        val saved = store.data.first()
        return SongDownloadPlan.allowance(today(), saved[Keys.FIRST_DAY], saved[Keys.DAY], saved[Keys.DAY_COUNT] ?: 0)
    }

    private suspend fun arrived() {
        val today = today()
        store.edit {
            it[Keys.DAY_COUNT] = 1 + if (it[Keys.DAY] == today) it[Keys.DAY_COUNT] ?: 0 else 0
            it[Keys.DAY] = today
            if (it[Keys.FIRST_DAY] == null) it[Keys.FIRST_DAY] = today
            it[Keys.EVER] = 1 + (it[Keys.EVER] ?: 0)
            it[Keys.ARRIVED] = System.currentTimeMillis()
        }
    }

    /** Done until tomorrow. */
    private suspend fun finished(problem: Problem? = null) {
        store.edit {
            it[Keys.ROUND] = System.currentTimeMillis()
            if (problem != null) it[Keys.PROBLEM] = problem.name else it.remove(Keys.PROBLEM)
        }
    }

    /** It passes by itself, so the next turn tries again. */
    private suspend fun problem(problem: Problem) {
        store.edit {
            it[Keys.PROBLEM] = problem.name
            it.remove(Keys.ROUND)
        }
    }

    private fun today(): Long = LocalDate.now().toEpochDay()

    private companion object {
        const val TAG = "SongDownloads"

        /** So "once a day" doesn't creep later each day. */
        const val EVERY_MS = 20 * 60 * 60_000L
        const val TRIES = 3
        const val MAX_FAILURES = 5
        const val SCAN_EVERY = 10
    }
}
