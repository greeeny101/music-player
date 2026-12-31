package io.github.greeeny101.musicplayer.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * What became of a song copy downloaded over the internet (database version 14): [outcome] is one of
 * [io.github.greeeny101.musicplayer.downloads.SongDownloadPlan.Outcome]. The names and [listId] are the file's own, kept for
 * a song that was thrown away because it's removed for good, so it comes once it's put back.
 */
@Entity(tableName = "song_downloads")
data class SongDownloadEntity(
    @PrimaryKey val path: String,
    val sha256: String,
    val outcome: String,
    val at: Long,
    val artist: String? = null,
    val title: String? = null,
    val listId: String? = null,
)

/** The old copies on the To delete list. */
data class ToDelete(val count: Int, val bytes: Long)

@Dao
abstract class SongDownloadDao {
    @Query("SELECT * FROM song_downloads")
    abstract suspend fun all(): List<SongDownloadEntity>

    @Upsert
    abstract suspend fun save(row: SongDownloadEntity)

    @Query("SELECT id FROM songs WHERE replacedAt IS NOT NULL")
    abstract suspend fun toDeleteIds(): List<Long>

    @Query("SELECT COUNT(*) AS count, COALESCE(SUM(sizeBytes), 0) AS bytes FROM songs WHERE replacedAt IS NOT NULL AND missingSince IS NULL")
    abstract fun observeToDelete(): Flow<ToDelete>

    @Query("SELECT * FROM songs WHERE id = :id")
    abstract suspend fun song(id: Long): SongEntity?

    @Upsert
    abstract suspend fun saveSong(song: SongEntity)

    @Query("UPDATE songs SET replacedAt = NULL WHERE id IN (:ids)")
    abstract suspend fun restore(ids: List<Long>)

    @Query("UPDATE playlist_songs SET songId = :newId WHERE songId = :oldId")
    abstract suspend fun movePlaylistEntries(oldId: String, newId: String)

    /**
     * The song [new] takes the place of [old], another copy of it: in playlists, and with what was set for it in the app.
     * [old] is then on the To delete list, seen nowhere else. False when either isn't in the library yet.
     */
    @Transaction
    open suspend fun replace(old: Long, new: Long, at: Long): Boolean {
        val from = song(old) ?: return false
        val to = song(new)?.takeIf { it.missingSince == null } ?: return false
        saveSong(to.withSettingsOf(from).copy(replacedAt = null))
        saveSong(from.copy(replacedAt = at))
        movePlaylistEntries(old.toString(), new.toString())
        return true
    }
}

/** What staff set for [old] goes on for its new copy, unless they set something for that one already. */
fun SongEntity.withSettingsOf(old: SongEntity): SongEntity = copy(
    decadeOverride = decadeOverride ?: old.decadeOverride,
    genreOverride = genreOverride ?: old.genreOverride,
    hidden = hidden || old.hidden,
    playCount = playCount + old.playCount,
    lastPlayedAt = listOfNotNull(lastPlayedAt, old.lastPlayedAt).maxOrNull(),
    savedTrimDb = savedTrimDb ?: old.savedTrimDb,
    savedEq = if (savedTrimDb != null) savedEq else old.savedEq,
)
