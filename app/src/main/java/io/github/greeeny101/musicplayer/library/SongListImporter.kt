package io.github.greeeny101.musicplayer.library

import android.util.Log
import io.github.greeeny101.musicplayer.data.PlaylistRepository
import io.github.greeeny101.musicplayer.data.RemovedSongs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Importing the owner's song list, the same whether it came from GitHub (step 9c) or was picked by hand: the songs'
 * years, genres and covers, the list Everything plays, years for saved playlists, and which songs removed for good
 * are in it. Remembers what the last import changed ([last]).
 */
class SongListImporter(
    private val library: LibraryRepository,
    private val playlists: PlaylistRepository,
    private val removedSongs: RemovedSongs,
    private val file: File,
    scope: CoroutineScope,
) {
    /** [matched]: songs on the tablet that are in the list; [yearsFilled]: songs in saved playlists that got a year. */
    data class Result(val update: SongListUpdate, val matched: Int, val decadeChanged: Int, val yearsFilled: Int)

    /** One import at a time. */
    private val lock = Mutex()

    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing.asStateFlow()

    private val _last = MutableStateFlow<SongListUpdate?>(null)

    /** The last import; null when there hasn't been one (or it was before step 9c). */
    val last: StateFlow<SongListUpdate?> = _last.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            lock.withLock {
                _last.value = runCatching { if (file.exists()) SongListUpdate.fromText(file.readText()) else null }.getOrNull()
            }
        }
    }

    /** Throws when [list] has no songs in it; the list on the tablet then stays as it is. */
    suspend fun import(list: SongList.Contents, source: SongListUpdate.Source): Result = lock.withLock {
        _importing.value = true
        try {
            // Off the main thread: it can happen by itself while staff are using the tablet.
            val result = withContext(Dispatchers.Default) {
                val before = listed()
                val imported = library.importSongList(list.rows)
                playlists.replaceSongList(imported.playlist)
                val filled = playlists.fillYearsFromSongList()
                val changes = if (before.isEmpty()) null else SongListChanges.between(before, listed())
                val update = SongListUpdate(System.currentTimeMillis(), source, imported.listSongs, changes)
                Result(update, imported.matched, imported.decadeChanged, filled)
            }
            withContext(Dispatchers.Main) { removedSongs.matchToSongList() }
            withContext(Dispatchers.IO) { save(result.update) }
            _last.value = result.update
            result
        } finally {
            _importing.value = false
        }
    }

    /** How many songs the tablet's list has now. */
    suspend fun songsNow(): Int = playlists.songListEntries().size

    private suspend fun listed(): List<SongListChanges.Listed> {
        val index = library.songListIndex()
        return playlists.songListEntries().map { entry ->
            val videoId = entry.video?.listId
            val row = SongList.find(index, videoId, entry.artist, entry.title)
            SongListChanges.Listed(
                song = SongListChanges.Song(entry.artist, entry.title ?: "A video with no title"),
                year = entry.year,
                genre = row?.genre,
                ids = (listOfNotNull(videoId) + row?.listIds?.split(' ').orEmpty()).distinct(),
                names = SongMatch.keys(entry.artist, entry.title),
            )
        }
    }

    /** Only a note for staff, so an import still counts when it can't be saved. */
    private fun save(update: SongListUpdate) {
        try {
            file.parentFile?.mkdirs()
            val temp = File(file.path + ".new")
            temp.writeText(update.toText())
            if (!temp.renameTo(file)) throw IOException("Couldn't rename")
        } catch (e: IOException) {
            Log.w(TAG, "Couldn't save what the song list import changed (${e.message})")
        }
    }

    private companion object {
        const val TAG = "SongListImporter"
    }
}
