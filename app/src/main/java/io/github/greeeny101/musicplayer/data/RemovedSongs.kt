package io.github.greeeny101.musicplayer.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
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
 * title, and by [songId] ("123" for a tablet song, "yt:…" for a video): see [RemovedForGood]. The song id the
 * companion writes into its copies is added with step 9b.
 */
@Entity(tableName = "removed_songs")
data class RemovedSongEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val artist: String,
    val title: String,
    val removedAt: Long,
    val songId: String?,
)

@Dao
interface RemovedSongDao {
    @Query("SELECT * FROM removed_songs ORDER BY removedAt DESC, id DESC")
    fun observeAll(): Flow<List<RemovedSongEntity>>

    @Insert
    suspend fun insert(songs: List<RemovedSongEntity>): List<Long>

    @Query("DELETE FROM removed_songs WHERE id IN (:ids)")
    suspend fun delete(ids: List<Long>)
}

/**
 * The Removed for good list, saved on this tablet only. Use it from the main thread: a change shows in [list]
 * as soon as [add] or [putBack] returns, so nothing can pick a song that has just been removed.
 */
class RemovedSongs(private val dao: RemovedSongDao, scope: CoroutineScope) {

    private val _list = MutableStateFlow<RemovedForGood?>(null)

    /** One change at a time, or a double tap would list a song twice. */
    private val changing = Mutex()

    /** Null until it has been read, so the first mix waits for it. Newest first. */
    val list: StateFlow<RemovedForGood?> = _list.asStateFlow()

    val now: RemovedForGood get() = _list.value ?: RemovedForGood()

    init {
        scope.launch {
            dao.observeAll().collect { rows ->
                val entries = rows.map { RemovedForGood.Entry(it.id, it.artist, it.title, it.removedAt, it.songId) }
                if (_list.value?.entries != entries) _list.value = RemovedForGood(entries)
            }
        }
    }

    /** Puts [tracks] on the list; returns the entries made (none for songs already on it). */
    suspend fun add(tracks: List<Track>): List<RemovedForGood.Entry> = changing.withLock {
        val at = System.currentTimeMillis()
        val rows = now.notListed(tracks).map { RemovedSongEntity(artist = it.artist, title = it.title, removedAt = at, songId = it.id) }
        if (rows.isEmpty()) return@withLock emptyList()
        val ids = rows.chunked(MAX_ROWS).flatMap { dao.insert(it) }
        val added = rows.zip(ids) { row, id -> RemovedForGood.Entry(id, row.artist, row.title, row.removedAt, row.songId) }.reversed()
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

    private companion object {
        const val MAX_ROWS = 500
    }
}
