package io.github.greeeny101.musicplayer.upload

import android.util.Log
import io.github.greeeny101.musicplayer.data.PlaylistRepository
import io.github.greeeny101.musicplayer.data.RemovedSongs
import io.github.greeeny101.musicplayer.library.LibraryRepository
import io.github.greeeny101.musicplayer.model.Playlist as TabletPlaylist
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.UNKNOWN_ARTIST
import io.github.greeeny101.musicplayer.playlists.Imports.Companion.count
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.security.SecureRandom

/**
 * Upload songs (phase 7, decided 2026-12-26): songs from a staff phone, or the old tablet, through the phone page.
 * The page sends the list of its songs first ([check]) and is told which ones the tablet needs; staff choose; [start]
 * makes the playlist, which has every song from then on; then the songs come one at a time ([song]) and join it.
 *
 * One phone sends at a time. If it goes quiet for [QUIET_MS] another may start; what arrived stays, and the playlist
 * remembers what didn't ([UploadPlaylist]), so picking the same folder again sends the rest, even days later.
 */
class Uploads(
    private val store: UploadStore,
    private val playlists: PlaylistRepository,
    private val library: LibraryRepository,
    private val removed: RemovedSongs,
    private val scope: CoroutineScope,
) {
    /** What's arriving now, for the tablet's Playlists screen. [playlistId]: null when the songs only go in the Library. */
    data class Status(val playlistId: String?, val sent: Int, val of: Int)

    /** The answer to a phone's list of songs. [token] names this upload from then on. */
    class Checked(
        val token: String,
        val answers: List<UploadMatch.Answer>,
        /** Songs removed for good here, and when ("23 Dec"): they never play by themselves, so they start unticked. */
        val removed: Map<Int, String>,
        val unticked: Set<Int>,
        /** The playlist an earlier upload of these songs didn't finish. */
        val unfinished: Playlist?,
        val room: Long,
        /** Playlists songs can be added to. */
        val playlists: List<Playlist>,
    )

    /** A playlist's name, how many songs it has, and whether it's kept out of Everything. */
    data class Playlist(val id: String, val name: String, val songs: Int, val keptOut: Boolean)

    sealed interface Target {
        data object Library : Target

        /**
         * A new playlist, [keptOut] of Everything if staff say so (decided 2026-12-26). One that's already on the tablet
         * keeps its own setting, because changing that needs the owner PIN.
         */
        data class Named(val name: String, val keptOut: Boolean) : Target
        data class Existing(val id: String) : Target

        /** Carry on with a playlist whose upload stopped; a new one called [name] if it was deleted meanwhile. */
        data class Resume(val id: String, val name: String, val keptOut: Boolean) : Target
    }

    /** What to do when the playlist's name is taken. */
    enum class Taken { ADD, REPLACE, KEEP_BOTH }

    sealed interface Started {
        /** Go ahead: the playlist ([name]) is ready, if there is one. */
        data class Ready(val playlistId: String?, val name: String?) : Started

        /** The name is taken: [songs] are in that playlist, [new] of the phone's [offered] aren't in it. [keptOut]: its setting. */
        data class Clash(val name: String, val songs: Int, val offered: Int, val new: Int, val keptOut: Boolean) : Started
        data class Busy(val text: String) : Started

        /** The tablet doesn't know this upload any more (MusicPlayer was closed): the phone checks its songs again. */
        data object Gone : Started
    }

    sealed interface Received {
        data object Ok : Received

        /** This song can't be kept; the others go on. */
        data class Refused(val text: String) : Received
        data object Full : Received

        /** The rest didn't come: the phone sends it again. */
        data object Cut : Received
        data class Busy(val text: String) : Received
        data object Gone : Received
    }

    /** What the tablet has so far. [busy]: another phone took over while this one was away. */
    data class State(val arrived: Set<Int>, val busy: String?)

    /** How it ended. [songs]: how many the playlist has now; null when there's no playlist (or it was deleted). */
    data class Finished(val name: String?, val songs: Int?, val here: Int, val sent: Int, val toSend: Int, val keptOut: Boolean)

    private class Session(val token: String, val songs: List<UploadMatch.Song>, val answers: List<UploadMatch.Answer>) {
        @Volatile var usedAt = System.currentTimeMillis()
        var started: Started.Ready? = null
        var here = 0
        var toSend: Set<Int> = emptySet()
        val arrived = LinkedHashMap<Int, Long>()

        /** Those of [arrived] whose ids are in the playlist. */
        val linked = HashSet<Int>()
        val refused = HashSet<Int>()
        var receiving: Job? = null
        var finished: Finished? = null
        val label: String get() = started?.name?.let { "\"$it\"" } ?: "songs"
    }

    private val _status = MutableStateFlow<Status?>(null)
    val status: StateFlow<Status?> = _status.asStateFlow()

    private val _news = MutableSharedFlow<String>(extraBufferCapacity = 8)

    /** "A phone is sending "Friday Disco": 42 new songs", for whoever is at the tablet. */
    val news: SharedFlow<String> = _news.asSharedFlow()

    /** Guards everything below. Never held while a song arrives or the library is scanned. */
    private val lock = Mutex()
    private val sessions = LinkedHashMap<String, Session>()

    /** The upload that's sending: one at a time. */
    private var active: Session? = null
    private var watching: Job? = null
    private val linking = Mutex()
    private val random = SecureRandom()

    // ------------------------------------------------------------------ checking and starting

    suspend fun check(songs: List<UploadMatch.Song>): Checked = withContext(Dispatchers.Default) {
        val tablet = library.songs.filterNotNull().first()
        val answers = UploadMatch(tablet, library.songListIndex()).check(songs)
        val gone = removed.now
        val removedOn = if (gone.isEmpty) emptyMap() else buildMap {
            val byId = tablet.associateBy { it.id }
            answers.forEachIndexed { i, a ->
                val track = a.tabletId?.let(byId::get) ?: Track("", a.title, a.artist ?: UNKNOWN_ARTIST, durationSec = 0, listId = songs[i].listId)
                gone.entriesFor(track).firstOrNull()?.let { put(i, it.day()) }
            }
        }
        val unfinished = playlists.unfinishedUpload(songs.mapTo(HashSet(), UploadPlaylist::mark))
        val leftOut = unfinished?.let { (playlist, rows) -> UploadPlaylist.leftOut(songs, answers, rows, playlist.trackIds) }.orEmpty()

        val token = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        lock.withLock {
            while (sessions.size >= SESSIONS_KEPT) {
                val oldest = sessions.values.filter { it !== active }.minByOrNull { it.usedAt } ?: break
                sessions.remove(oldest.token)
            }
            sessions[token] = Session(token, songs, answers)
        }
        Log.i(TAG, "A phone offers ${songs.size} songs: " + answers.groupingBy { it.kind }.eachCount())
        Checked(
            token = token,
            answers = answers,
            removed = removedOn,
            unticked = leftOut + removedOn.keys,
            unfinished = unfinished?.first?.let(::describe),
            room = store.room(),
            playlists = playlists.playlists.value.filter { it.takesSongs }.map(::describe),
        )
    }

    /** Makes the playlist (or adds to one) with the songs of [ticked], and lets the phone send. Safe to ask twice. */
    suspend fun start(token: String, ticked: Set<Int>, target: Target, taken: Taken?): Started = lock.withLock {
        val session = sessions[token] ?: return Started.Gone
        session.usedAt = System.currentTimeMillis()
        session.started?.let { return it }
        val entries = UploadPlaylist.entries(session.songs, session.answers, ticked)
        val toSend = ticked.filterTo(HashSet()) { session.answers.getOrNull(it)?.kind?.toSend == true }
        if (toSend.isNotEmpty()) busyFor(session)?.let { return Started.Busy(it) }

        val now = playlists.upToDate()
        var resumed = false
        suspend fun named(wanted: String, keptOut: Boolean): Started.Ready {
            val name = playlists.freeName(wanted)
            return Started.Ready(playlists.import(name, entries, null, keptOut).first, name)
        }
        fun find(id: String) = now.find { it.id == id && it.takesSongs }
        val started: Started.Ready = when (target) {
            Target.Library -> Started.Ready(null, null)
            is Target.Existing -> {
                val existing = find(target.id) ?: return Started.Gone
                playlists.addUploaded(existing.id, entries)
                Started.Ready(existing.id, existing.name)
            }
            is Target.Resume -> find(target.id)?.let {
                resumed = true
                playlists.resumeUpload(it.id, entries)
                Started.Ready(it.id, it.name)
            } ?: named(target.name, target.keptOut)
            is Target.Named -> {
                val name = target.name.trim().take(MAX_PLAYLIST_NAME).ifEmpty { "From a phone" }
                val existing = now.find { it.takesSongs && it.name.equals(name, ignoreCase = true) }
                when {
                    existing == null || taken == Taken.KEEP_BOTH -> named(name, target.keptOut)
                    taken == null -> {
                        val new = playlists.uploadedNotIn(existing.id, entries).size
                        val (has, toCome) = playlists.uploadCounts(existing.id) ?: (0 to 0)
                        return Started.Clash(existing.name, has + toCome, entries.size, new, existing.keptOut)
                    }
                    else -> {
                        if (taken == Taken.ADD) playlists.addUploaded(existing.id, entries) else playlists.import(existing.name, entries, existing.id)
                        Started.Ready(existing.id, existing.name)
                    }
                }
            }
        }
        session.started = started
        session.toSend = toSend
        session.here = entries.size - toSend.size
        if (toSend.isNotEmpty()) {
            takeTurn(session)
            _news.tryEmit(
                when {
                    started.name == null -> "A phone is sending ${count(toSend.size)} to the Library"
                    resumed -> "A phone is sending the rest of \"${started.name}\": ${count(toSend.size)}"
                    else -> "A phone is sending \"${started.name}\": ${if (toSend.size == 1) "1 new song" else "${toSend.size} new songs"}"
                },
            )
        } else if (started.name != null) {
            _news.tryEmit("A phone saved \"${started.name}\" (${count(entries.size)}). It's in Playlists")
        }
        Log.i(TAG, "Upload started: ${toSend.size} to send, ${session.here} here already")
        started
    }

    // ------------------------------------------------------------------ the songs, one at a time

    suspend fun song(token: String, index: Int, size: Long, read: suspend (ByteArray) -> Int): Received {
        val session = lock.withLock {
            val s = sessions[token]?.takeIf { it.started != null } ?: return Received.Gone
            s.usedAt = System.currentTimeMillis()
            if (index !in s.toSend) return Received.Refused("That song wasn't chosen")
            busyFor(s)?.let { return Received.Busy(it) }
            takeTurn(s)
            s
        }
        // Sent again, because its answer was lost on the way.
        if (lock.withLock { index in session.arrived }) return Received.Ok
        val song = session.songs[index]
        val extension = song.fileName.substringAfterLast('.', "").lowercase()
        if (size != song.sizeBytes || extension !in UploadStore.EXTENSIONS) return refuse(session, index, "The tablet can't play it")

        // The phone lost its connection and is back: what's left of its last try makes way.
        lock.withLock { session.receiving }?.let { old ->
            old.cancel()
            withTimeoutOrNull(3_000) { old.join() }
        }
        val saved = try {
            coroutineScope {
                val job = coroutineContext.job
                lock.withLock { session.receiving = job }
                store.save(song.path, size) { buffer ->
                    session.usedAt = System.currentTimeMillis()
                    read(buffer)
                }
            }
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            UploadStore.Saved.Cut
        }
        session.usedAt = System.currentTimeMillis()
        return when (saved) {
            is UploadStore.Saved.Song -> lock.withLock {
                session.arrived[index] = saved.id
                if (session === active) showStatus(session)
                Received.Ok
            }
            UploadStore.Saved.Unplayable -> refuse(session, index, "The tablet can't play it")
            UploadStore.Saved.Cut -> Received.Cut
            UploadStore.Saved.Full -> Received.Full
        }
    }

    private suspend fun refuse(session: Session, index: Int, text: String): Received {
        lock.withLock { session.refused += index }
        return Received.Refused(text)
    }

    /** What has arrived, for a phone that lost its connection; null when the tablet doesn't know the upload any more. */
    suspend fun state(token: String): State? = lock.withLock {
        val session = sessions[token]?.takeIf { it.started != null } ?: return null
        session.usedAt = System.currentTimeMillis()
        State(session.arrived.keys.toSet(), busyFor(session))
    }

    // ------------------------------------------------------------------ the end

    /**
     * All sent, or [stopped] by staff. After a stop the playlist keeps waiting for the rest; otherwise the songs that
     * couldn't be sent leave it. Null when the tablet doesn't know the upload any more.
     */
    suspend fun finish(token: String, stopped: Boolean): Finished? {
        val session = lock.withLock { sessions[token]?.takeIf { it.started != null } } ?: return null
        session.finished?.let { return it }
        session.receiving?.let { old ->
            old.cancel()
            withTimeoutOrNull(3_000) { old.join() }
        }
        link(session)
        val playlistId = session.started?.playlistId
        if (playlistId != null) {
            val notComing = if (stopped) session.refused else session.toSend - session.arrived.keys
            if (notComing.isNotEmpty()) playlists.forgetArriving(playlistId, notComing.mapTo(HashSet()) { UploadPlaylist.mark(session.songs[it]) })
        }
        val songs = playlistId?.let { playlists.uploadCounts(it) }?.first
        lock.withLock {
            if (session === active) endTurn()
            if (!stopped && session.arrived.isNotEmpty()) {
                val name = session.started?.name
                _news.tryEmit(if (name != null) "\"$name\" has arrived from a phone" else "${count(session.arrived.size)} arrived from a phone")
            }
        }
        Log.i(TAG, "Upload ${if (stopped) "stopped" else "finished"}: ${session.arrived.size} of ${session.toSend.size} arrived")
        val keptOut = playlistId != null && playlists.upToDate().find { it.id == playlistId }?.keptOut == true
        return Finished(session.started?.name, songs, session.here, session.arrived.size, session.toSend.size, keptOut).also { session.finished = it }
    }

    /**
     * At start-up: if MusicPlayer was closed while songs arrived, the last few are on the tablet without their playlist
     * knowing. It gets them now, or songs meant to be kept out of Everything would come up in it.
     */
    suspend fun catchUp() {
        if (!playlists.isWaitingForPhone()) return
        library.scan()
        val found = playlists.linkUnnoticed()
        if (found > 0) Log.i(TAG, "$found songs had arrived before MusicPlayer was closed")
    }

    /** "Leave it as it is": playlist [id] stops waiting for songs that haven't come. */
    suspend fun leave(id: String) = playlists.forgetArriving(id)

    /** Playlist [id]'s name, songs, and how many are still to come; null when it isn't waiting for any. */
    suspend fun unfinished(id: String): Pair<Playlist, Int>? {
        val (songs, toCome) = playlists.uploadCounts(id) ?: return null
        val playlist = playlists.playlists.value.find { it.id == id } ?: return null
        return if (toCome == 0) null else describe(playlist).copy(songs = songs) to toCome
    }

    private fun describe(p: TabletPlaylist) = Playlist(p.id, p.name, p.trackIds.size, p.keptOut)

    // ------------------------------------------------------------------ one phone at a time

    /** Why [session] has to wait, if another phone is sending. Call with [lock] held. */
    private fun busyFor(session: Session): String? {
        val other = active?.takeIf { it !== session } ?: return null
        if (System.currentTimeMillis() - other.usedAt > QUIET_MS) return null
        return "Another phone is sending ${other.label} (${other.arrived.size} of ${other.toSend.size} so far)."
    }

    private fun takeTurn(session: Session) {
        val before = active
        active = session
        showStatus(session)
        if (before === session) return
        library.holdScans(true)
        if (before != null) scope.launch { link(before) }
        if (watching?.isActive != true) watching = scope.launch { watch() }
    }

    private fun endTurn() {
        active = null
        _status.value = null
        library.holdScans(false)
    }

    private fun showStatus(session: Session) {
        _status.value = Status(session.started?.playlistId, session.arrived.size, session.toSend.size)
    }

    /**
     * While songs arrive: every [LINK_EVERY_MS] the ones that came join the library and the playlist (not after each
     * song, because both are worked out again every time), and a phone that went quiet loses its turn.
     */
    private suspend fun watch() {
        var linkedAt = System.currentTimeMillis()
        while (true) {
            delay(2_000)
            val session = lock.withLock { active } ?: return
            val now = System.currentTimeMillis()
            if (now - session.usedAt > QUIET_MS) {
                link(session)
                lock.withLock { if (session === active) endTurn() }
                Log.i(TAG, "The phone went quiet: ${session.arrived.size} of ${session.toSend.size} arrived")
                return
            }
            if (now - linkedAt >= LINK_EVERY_MS) {
                link(session)
                linkedAt = System.currentTimeMillis()
            }
        }
    }

    /** Songs that have arrived join the library, then the playlist (which looks its songs up in the library). */
    private suspend fun link(session: Session) = linking.withLock {
        val new = lock.withLock { session.arrived.filterKeys { it !in session.linked } }
        if (new.isEmpty()) return@withLock
        library.scan()
        if (session.started?.playlistId != null) {
            playlists.uploadArrived(new.entries.associate { (i, id) -> UploadPlaylist.mark(session.songs[i]) to id.toString() })
        }
        lock.withLock { session.linked += new.keys }
    }

    private companion object {
        const val TAG = "Uploads"

        /** A phone that hasn't been heard from for this long (asleep, or gone) loses its turn to the next one. */
        const val QUIET_MS = 2 * 60_000L
        const val LINK_EVERY_MS = 15_000L

        /** Uploads remembered, so one that was stopped can carry on. */
        const val SESSIONS_KEPT = 6
        const val MAX_PLAYLIST_NAME = 100
    }
}
