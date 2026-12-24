package io.github.greeeny101.musicplayer.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import io.github.greeeny101.musicplayer.library.RemovedForGood
import io.github.greeeny101.musicplayer.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A song removed for good (database 11, 2026-12-24), named as it was when it was removed. Matched by artist and
 * title, by [songId] ("123" for a tablet song, "yt:…" for a video), and by [listId], the owner's song list's id for it
 * (database 12): see [RemovedForGood].
 */
@Entity(tableName = "removed_songs")
data class RemovedSongEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val artist: String,
    val title: String,
    val removedAt: Long,
    val songId: String?,
    val listId: String? = null,
) {
    fun toEntry() = RemovedForGood.Entry(id, artist, title, removedAt, songId, listId)
}

@Dao
interface RemovedSongDao {
    @Query("SELECT * FROM removed_songs ORDER BY removedAt DESC, id DESC")
    fun observeAll(): Flow<List<RemovedSongEntity>>

    @Insert
    suspend fun insert(songs: List<RemovedSongEntity>): List<Long>

    @Query("DELETE FROM removed_songs WHERE id IN (:ids)")
    suspend fun delete(ids: List<Long>)

    @Query("UPDATE removed_songs SET listId = :listId WHERE id = :id")
    suspend fun setListId(id: Long, listId: String?)

    /** Several in one go, so the list never shows half a change. */
    @Transaction
    suspend fun setListIds(entries: List<RemovedForGood.Entry>) = entries.forEach { setListId(it.id, it.listId) }
}

/**
 * The Removed for good list, saved on this tablet only. Use it from the main thread: a change shows in [list]
 * as soon as [add] or [putBack] returns, so nothing can pick a song that has just been removed.
 *
 * [songList] is the owner's song list ([io.github.greeeny101.musicplayer.library.SongList.index]).
 */
class RemovedSongs(
    private val dao: RemovedSongDao,
    scope: CoroutineScope,
    private val songList: suspend () -> Map<String, SongListEntry>,
) {

    private val _list = MutableStateFlow<RemovedForGood?>(null)

    /** One change at a time, or a double tap would list a song twice. */
    private val changing = Mutex()

    /** Null until it has been read, so the first mix waits for it. Newest first. */
    val list: StateFlow<RemovedForGood?> = _list.asStateFlow()

    val now: RemovedForGood get() = _list.value ?: RemovedForGood()

    init {
        scope.launch {
            dao.observeAll().collect { rows ->
                val entries = rows.map { it.toEntry() }
                if (_list.value?.entries != entries) _list.value = RemovedForGood(entries)
            }
        }
    }

    /** Puts [tracks] on the list; returns the entries made (none for songs already on it). */
    suspend fun add(tracks: List<Track>): List<RemovedForGood.Entry> = changing.withLock {
        val at = System.currentTimeMillis()
        val new = now.notListed(tracks)
        if (new.isEmpty()) return@withLock emptyList()
        val list = songList()
        val rows = new.map { track ->
            val listId = RemovedForGood.Entry(0, track.artist, track.title, at, track.id, track.knownListId).matchedTo(list).listId
            RemovedSongEntity(artist = track.artist, title = track.title, removedAt = at, songId = track.id, listId = listId)
        }
        val ids = rows.chunked(MAX_ROWS).flatMap { dao.insert(it) }
        val added = rows.zip(ids) { row, id -> row.copy(id = id).toEntry() }.reversed()
        val known = now.entries
        _list.value = RemovedForGood(added.filterNot { it in known } + known)
        added
    }

    /** Takes [entries] off the list: their songs can play again. */
    suspend fun putBack(entries: Collection<RemovedForGood.Entry>) = changing.withLock {
        val ids = entries.mapTo(HashSet()) { it.id }
        _list.value = RemovedForGood(now.entries.filterNot { it.id in ids })
        ids.chunked(MAX_ROWS).forEach { dao.delete(it) }
    }

    /**
     * After a song list import: which of its songs the removed ones are, so one stays out even when its tablet copy
     * writes the names differently.
     */
    suspend fun matchToSongList() = changing.withLock {
        val list = songList()
        val entries = now.entries.map { it.matchedTo(list) }
        val changed = entries - now.entries.toSet()
        if (changed.isEmpty()) return@withLock
        _list.value = RemovedForGood(entries)
        dao.setListIds(changed)
    }

    private companion object {
        const val MAX_ROWS = 500
    }
}
