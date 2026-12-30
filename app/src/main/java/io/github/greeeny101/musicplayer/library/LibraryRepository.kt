package io.github.greeeny101.musicplayer.library

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.room.withTransaction
import io.github.greeeny101.musicplayer.data.AppDatabase
import io.github.greeeny101.musicplayer.data.FileInfo
import io.github.greeeny101.musicplayer.data.TabletSongEntity
import io.github.greeeny101.musicplayer.data.LoudnessResult
import io.github.greeeny101.musicplayer.data.SongEntity
import io.github.greeeny101.musicplayer.data.encodeEq
import io.github.greeeny101.musicplayer.data.SongListEntry
import io.github.greeeny101.musicplayer.data.toTrack
import io.github.greeeny101.musicplayer.playlists.PlaylistEntries
import io.github.greeeny101.musicplayer.model.Decade
import io.github.greeeny101.musicplayer.model.InfoChange
import io.github.greeeny101.musicplayer.model.SavedSound
import io.github.greeeny101.musicplayer.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.time.Year

/**
 * The songs on this tablet. Android keeps a list of every audio file (its "media list"); this reads it,
 * works out decade and genre with [SongInfoRules], and saves the result with anything set in the app
 * (hidden, fixed decade or genre, play counts, remembered sound, loudness). It rescans by itself when
 * songs are added or removed. Songs that disappear are kept, hidden, for a while ([ScanPlan]).
 */
class LibraryRepository(
    private val context: Context,
    private val db: AppDatabase,
    private val scope: CoroutineScope,
) {
    /** Null until the saved library has been read, so the screens can tell "loading" from "no songs". */
    val songs: StateFlow<List<Track>?> = db.songs().observeAll()
        .map { list -> list.map { it.toTrack() } }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.Eagerly, null)

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    /** How many songs the owner's song list has (0 until one is imported). */
    val songListSize: StateFlow<Int> = db.songList().observeCount().stateIn(scope, SharingStarted.Eagerly, 0)

    private val scanLock = Mutex()

    /** The owner's song list by song key and id ([SongList.index]), loaded on the first scan. */
    @Volatile
    private var listIndex: Map<String, SongListEntry>? = null

    /** What the song list says about files added by hand, by file id ([SongList.tabletSongs]). */
    @Volatile
    private var ownIndex: Map<String, TabletSongEntity>? = null
    private var pendingScan: Job? = null
    private var watching = false

    /** Files opened by the scan going on, for the log: every MP3 once, then only new and changed ones. */
    private var filesRead = 0

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = scheduleScan()
    }

    /** The permission Android needs before an app can see the music on the tablet. */
    val permission: String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

    fun hasPermission(): Boolean = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /** Scans now, then again whenever Android's media list changes. Call once the permission is granted. */
    fun start() {
        if (watching || !hasPermission()) return
        watching = true
        context.contentResolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer)
        scope.launch { scan() }
    }

    @Volatile
    private var scansHeld = false

    /**
     * While songs arrive from a phone, a scan after each one would keep the tablet busy: Uploads scans every few songs
     * itself. Anything else that changed meanwhile is found by the scan when it lets go.
     */
    fun holdScans(hold: Boolean) {
        scansHeld = hold
        if (!hold) scheduleScan()
    }

    /** Several changes often arrive together (a whole album copied), so wait for them to settle. */
    private fun scheduleScan(evenIfHeld: Boolean = false) {
        if (scansHeld && !evenIfHeld) return
        pendingScan?.cancel()
        pendingScan = scope.launch {
            delay(2_000)
            scan()
        }
    }

    /**
     * The Rescan button: first asks Android to look in the Music folder for files it hasn't listed yet
     * (copying over USB usually lists them straight away, but not always), then scans.
     */
    fun rescan() {
        val music = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        _scanning.value = true
        MediaScannerConnection.scanFile(context, arrayOf(music.absolutePath), null) { _, _ -> scheduleScan(evenIfHeld = true) }
    }

    suspend fun scan() = scanLock.withLock {
        if (!hasPermission()) return@withLock
        _scanning.value = true
        try {
            withContext(Dispatchers.IO) {
                val startedAt = System.currentTimeMillis()
                filesRead = 0
                val saved = db.songs().all().associateBy { it.id }
                val found = readMediaList(saved)
                val index = songListIndex()
                val own = ownSongs()
                val plan = ScanPlan.plan(found, saved, { SongList.find(index, it.fileListId, it.artist, it.title) }, System.currentTimeMillis(), own::get)
                if (plan.changed.isNotEmpty() || plan.gone.isNotEmpty()) db.songs().applyScan(plan.changed, plan.gone, plan.moved, copiesOf(plan, saved))
                Log.i(TAG, "Scanned ${found.size} songs in ${System.currentTimeMillis() - startedAt} ms: ${plan.changed.size} changed, $filesRead files read")
            }
        } finally {
            _scanning.value = false
        }
    }

    /**
     * For songs missing so long that they're forgotten: another copy of each on the tablet, by the song it was matched
     * to, since nothing will be known about it afterwards.
     */
    private fun copiesOf(plan: ScanPlan.Result, saved: Map<Long, SongEntity>): Map<String, String> {
        val forgotten = ScanPlan.forgotten(plan, saved)
        if (forgotten.isEmpty()) return emptyMap()
        val now = (saved + plan.changed.associateBy { it.id } - plan.gone.toSet()).values.filter { it.missingSince == null && it.replacedAt == null }
        val index = PlaylistEntries.tabletIndex(now.map { it.toTrack() })
        return forgotten.mapNotNull { song -> PlaylistEntries.copyOf(song.toTrack(), index)?.let { song.id.toString() to it } }.toMap()
    }

    /** [saved] is what the app knows already, so what's read from a file itself is read only once. */
    private fun readMediaList(saved: Map<Long, SongEntity>): List<SongEntity> {
        val columns = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.ALBUM)
            add(MediaStore.Audio.Media.ALBUM_ARTIST)
            add(MediaStore.Audio.Media.RELATIVE_PATH)
            add(MediaStore.Audio.Media.DISPLAY_NAME)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.SIZE)
            add(MediaStore.Audio.Media.DATE_MODIFIED)
            add(MediaStore.Audio.Media.DATE_ADDED)
            add(MediaStore.Audio.Media.YEAR)
            if (Build.VERSION.SDK_INT >= 30) add(MediaStore.Audio.Media.GENRE)
        }.toTypedArray()
        val thisYear = Year.now().value
        val rows = mutableListOf<SongEntity>()
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            columns,
            "${MediaStore.Audio.Media.IS_MUSIC} != 0",
            null,
            null,
        )?.use { c ->
            fun string(col: String) = c.getColumnIndex(col).takeIf { it >= 0 && !c.isNull(it) }?.let(c::getString)
                ?.takeUnless { it.isBlank() || it == MediaStore.UNKNOWN_STRING }
            fun long(col: String) = c.getColumnIndex(col).takeIf { it >= 0 && !c.isNull(it) }?.let(c::getLong)
            while (c.moveToNext()) {
                val id = long(MediaStore.Audio.Media._ID) ?: continue
                val fileName = string(MediaStore.Audio.Media.DISPLAY_NAME).orEmpty()
                val album = string(MediaStore.Audio.Media.ALBUM)
                val albumArtist = string(MediaStore.Audio.Media.ALBUM_ARTIST)
                val folder = string(MediaStore.Audio.Media.RELATIVE_PATH).orEmpty()
                val sizeBytes = long(MediaStore.Audio.Media.SIZE) ?: 0
                val dateModified = long(MediaStore.Audio.Media.DATE_MODIFIED) ?: 0
                val extension = fileName.substringAfterLast('.', "").lowercase()
                // What was read from this very file before; null if it's new or has changed.
                val before = saved[id]?.takeIf { it.sizeBytes == sizeBytes && it.dateModified == dateModified }
                val yearTag = long(MediaStore.Audio.Media.YEAR)?.toInt()?.takeIf { it > 0 }
                    ?: if (extension in FileTags.EXTENSIONS) before?.yearTag ?: readFile(id, FileTags::year) else null
                val fileListId = if (extension in FileTags.SONG_ID_EXTENSIONS) {
                    before?.fileListId ?: readFile(id) { FileTags.songListId(it) ?: "" }
                } else {
                    null
                }
                val genreTag = if (Build.VERSION.SDK_INT >= 30) string(MediaStore.Audio.Media.GENRE) else genreBefore30(id)
                val info = SongInfoRules.analyse(album, albumArtist, folder, yearTag, genreTag, thisYear)
                val titleTag = string(MediaStore.Audio.Media.TITLE) ?: fileName.substringBeforeLast('.')
                val (artist, title) = SongMatch.artistAndTitle(string(MediaStore.Audio.Media.ARTIST), titleTag)
                rows += SongEntity(
                    id = id,
                    title = title,
                    artist = artist,
                    album = album,
                    albumArtist = albumArtist,
                    folder = folder,
                    fileName = fileName,
                    durationMs = long(MediaStore.Audio.Media.DURATION) ?: 0,
                    sizeBytes = sizeBytes,
                    dateModified = dateModified,
                    dateAdded = long(MediaStore.Audio.Media.DATE_ADDED) ?: 0,
                    yearTag = yearTag,
                    genreTag = genreTag,
                    fileListId = fileListId,
                    decade = info.decade?.name,
                    decadeSource = info.source.name,
                    year = info.year,
                    genre = info.genre,
                )
            }
        }
        return rows
    }

    /**
     * Something Android's media list doesn't give, from the start of the file itself (see [FileTags]): a FLAC, Ogg or
     * Opus file's year (Android ignores the usual `DATE` tag), or an MP3's song list id. Null when the file can't be
     * opened, so it's tried again on the next scan. A file with no year is looked at again on each scan, but one with
     * no id is remembered (as ""): there can be thousands of those.
     */
    private fun <T> readFile(id: Long, read: (InputStream) -> T): T? {
        val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
        filesRead++
        return try {
            context.contentResolver.openInputStream(uri)?.buffered()?.use(read)
        } catch (_: Exception) {
            null
        }
    }

    /** Android 10 keeps genres in a separate list. */
    @Suppress("DEPRECATION")
    private fun genreBefore30(audioId: Long): String? =
        context.contentResolver.query(
            MediaStore.Audio.Genres.getContentUriForAudioId("external", audioId.toInt()),
            arrayOf(MediaStore.Audio.Genres.NAME),
            null,
            null,
            null,
        )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }

    // ------------------------------------------------------------------ changes made in the app

    suspend fun setHidden(ids: Collection<String>, hidden: Boolean) = db.songs().setHidden(ids.toLongs(), hidden)

    /** Null leaves that field as it is. */
    suspend fun setInfo(ids: Collection<String>, decade: InfoChange<Decade>?, genre: InfoChange<String>?) {
        if (decade != null) db.songs().setDecadeOverride(ids.toLongs(), decade.value?.name)
        if (genre != null) db.songs().setGenreOverride(ids.toLongs(), genre.value)
    }

    /** "Right" on a year found online: it stops being listed to check. */
    suspend fun confirmOnline(ids: Collection<String>) = db.songs().confirmOnline(ids.toLongs())

    // ------------------------------------------------------------------ the owner's song list

    /** [playlist] is the list as a playlist, for the built-in "Song list" (step 6b). */
    data class ImportResult(val listSongs: Int, val matched: Int, val decadeChanged: Int, val playlist: List<PlaylistEntries.Entry>)

    /** The owner's song list's entry for a song (year, cover and YouTube video), if the list has it. */
    suspend fun songListEntry(artist: String?, title: String?): SongListEntry? = SongList.find(songListIndex(), null, artist, title)

    /** The owner's song list, for [SongList.find]. */
    suspend fun songListIndex(): Map<String, SongListEntry> =
        listIndex ?: SongList.index(db.songList().all()).also { listIndex = it }

    /**
     * Replaces the saved song list with a new one (e.g. playlist.json) and applies it to the songs on the
     * tablet straight away. The list is kept, so songs added later get their year too. Only a part of importing a
     * list: see [SongListImporter].
     */
    suspend fun importSongList(list: SongList.Contents): ImportResult = scanLock.withLock {
        withContext(Dispatchers.IO) {
            val rows = list.rows
            val entries = SongList.entries(rows, Year.now().value)
            require(entries.isNotEmpty()) { "No songs with a year or cover were found in that file" }
            db.songList().replace(entries)
            val index = SongList.index(entries)
            listIndex = index
            val tabletSongs = SongList.tabletSongs(list, entries, Year.now().value)
            db.songs().replaceTabletSongs(tabletSongs)
            val own = tabletSongs.associateBy { it.fileId }
            ownIndex = own
            var matched = 0
            var decadeChanged = 0
            val updates = db.songs().all().mapNotNull { song ->
                val listed = SongList.find(index, song.fileListId, song.artist, song.title)
                val updated = song.withNewListInfo(song.fileId?.let(own::get), listed) { SongMatch.idKey(it) in index }
                if (listed != null || updated.listId != null) matched++
                if (updated == song) return@mapNotNull null
                if (song.decadeOverride == null && updated.songYear().decade != song.songYear().decade) decadeChanged++
                updated
            }
            db.songs().setListInfo(updates)
            ImportResult(
                listSongs = rows.size,
                matched = matched,
                decadeChanged = decadeChanged,
                playlist = SongList.playlistEntries(rows, Year.now().value),
            )
        }
    }

    private suspend fun ownSongs(): Map<String, TabletSongEntity> =
        ownIndex ?: db.songs().tabletSongs().associateBy { it.fileId }.also { ownIndex = it }

    // ------------------------------------------------------------------ files added by hand (see HandAddedFiles)

    /** The files on the tablet now whose id hasn't been worked out yet. */
    suspend fun filesWithoutId(): List<SongEntity> = db.songs().all().filter { it.missingSince == null && it.isHandAdded && it.fileId == null }

    /** Saves what was read from files, and what the song list says about each of them. */
    suspend fun saveFileInfo(read: List<FileInfo>) = scanLock.withLock {
        withContext(Dispatchers.IO) {
            val own = ownSongs()
            db.withTransaction {
                read.forEach { db.songs().setFileInfo(it.songId, it.sizeBytes, it.dateModified, it.fileId, it.codes.isrc, it.codes.deezerId, it.codes.mbRecordingId) }
                val known = read.filter { it.fileId in own }.associateBy { it.songId }
                if (known.isNotEmpty()) {
                    val songs = db.songs().all().filter { it.fileId != null && it.fileId == known[it.id]?.fileId }
                    db.songs().setListInfo(songs.map { it.withListInfo(own[it.fileId], null) })
                }
            }
        }
    }

    /** The ids of the files added by hand that are on the tablet now. */
    suspend fun ownFileIds(): List<String> =
        db.songs().all().filter { it.missingSince == null && it.isHandAdded }.mapNotNull { it.fileId?.ifEmpty { null } }.distinct().sorted()

    /** "Remember for this song"; null forgets it. */
    suspend fun setSavedSound(id: String, sound: SavedSound?) {
        val songId = id.toLongOrNull() ?: return
        db.songs().setSavedSound(songId, sound?.trimDb, sound?.eq?.let(::encodeEq))
    }

    suspend fun saveLoudness(results: List<LoudnessResult>) = db.songs().setLoudness(results)

    suspend fun recordPlay(id: String) {
        id.toLongOrNull()?.let { db.songs().recordPlay(it, System.currentTimeMillis()) }
    }

    /**
     * Android asks the user to confirm before an app deletes music files. This builds that request
     * (Android 11 and newer); null on older versions.
     */
    fun deleteRequest(ids: Collection<String>): IntentSender? {
        if (Build.VERSION.SDK_INT < 30) return null
        val uris = ids.toLongs().map { ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, it) }
        return MediaStore.createDeleteRequest(context.contentResolver, uris).intentSender
    }

    /** After Android has deleted the files: drop them straight away rather than waiting for the rescan. */
    suspend fun forgetDeleted(ids: Collection<String>) = db.songs().delete(ids.toLongs())

    private fun Collection<String>.toLongs(): List<Long> = mapNotNull { it.toLongOrNull() }

    private companion object {
        const val TAG = "LibraryRepository"
    }
}
