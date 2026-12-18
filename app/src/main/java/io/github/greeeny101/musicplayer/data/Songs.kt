package io.github.greeeny101.musicplayer.data

import android.content.ContentUris
import android.provider.MediaStore
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import io.github.greeeny101.musicplayer.model.Decade
import io.github.greeeny101.musicplayer.model.Track
import kotlinx.coroutines.flow.Flow

/**
 * One song file on the tablet. The first group of fields is copied from Android's media list on every scan;
 * the rest is set in the app and kept between scans. The music file itself is never changed.
 */
@Entity(tableName = "songs")
data class SongEntity(
    /** Android's media-list id for the file. */
    @PrimaryKey val id: Long,
    val title: String,
    val artist: String?,
    val album: String?,
    val albumArtist: String?,
    /** e.g. "Music/VA - 80s Top Hits - (2025)/VA - 80s Top Hits 2025/" */
    val folder: String,
    val fileName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val dateModified: Long,
    /** The tags exactly as found, kept so the Fix song info screen can show them. */
    val yearTag: Int?,
    val genreTag: String?,

    // Worked out from the tags by SongInfoRules on every scan.
    val decade: String?,
    val decadeSource: String,
    val year: Int?,
    val genre: String?,

    // Set in the app.
    val decadeOverride: String? = null,
    val genreOverride: String? = null,
    val hidden: Boolean = false,
    val playCount: Int = 0,
    val lastPlayedAt: Long? = null,
)

fun SongEntity.toTrack() = Track(
    id = id.toString(),
    title = title,
    artist = artist ?: "Unknown artist",
    album = album,
    year = year,
    genre = genre,
    durationSec = (durationMs / 1000).toInt(),
    folder = "/" + folder.trimEnd('/'),
    decadeOverride = decadeOverride?.let(::decadeNamed),
    genreOverride = genreOverride,
    hidden = hidden,
    uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id).toString(),
    guessedDecade = decade?.let(::decadeNamed),
)

/** Tolerant of decades that no longer exist (the 50s were folded into the 60s). */
private fun decadeNamed(name: String): Decade? = Decade.entries.find { it.name == name }

@Dao
abstract class SongDao {
    @Query("SELECT * FROM songs ORDER BY title COLLATE NOCASE")
    abstract fun observeAll(): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs")
    abstract suspend fun all(): List<SongEntity>

    @Upsert
    abstract suspend fun upsert(songs: List<SongEntity>)

    @Query("DELETE FROM songs WHERE id IN (:ids)")
    abstract suspend fun delete(ids: List<Long>)

    @Query("UPDATE songs SET hidden = :hidden WHERE id IN (:ids)")
    abstract suspend fun setHidden(ids: List<Long>, hidden: Boolean)

    @Query("UPDATE songs SET decadeOverride = :decade WHERE id IN (:ids)")
    abstract suspend fun setDecadeOverride(ids: List<Long>, decade: String)

    @Query("UPDATE songs SET genreOverride = :genre WHERE id IN (:ids)")
    abstract suspend fun setGenreOverride(ids: List<Long>, genre: String)

    @Query("UPDATE songs SET playCount = playCount + 1, lastPlayedAt = :at WHERE id = :id")
    abstract suspend fun recordPlay(id: Long, at: Long)

    /** Applies a scan in one go, so the library never shows half a scan. */
    @Transaction
    open suspend fun applyScan(changed: List<SongEntity>, gone: List<Long>) {
        changed.chunked(500).forEach { upsert(it) }
        gone.chunked(500).forEach { delete(it) }
    }
}

@Database(entities = [SongEntity::class], version = 1, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun songs(): SongDao
}
