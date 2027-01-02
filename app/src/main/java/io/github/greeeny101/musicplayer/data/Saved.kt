package io.github.greeeny101.musicplayer.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import io.github.greeeny101.musicplayer.playlists.PlaylistEntries
import kotlinx.coroutines.flow.Flow

// ---------------------------------------------------------------------------------------------- playlists

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
    /** Never used: for sending playlists between tablets, dropped on 2026-12-26 for Upload songs. */
    val receivedFrom: String? = null,
    val receivedAt: Long? = null,
    /** Keep its songs out of Everything (database 7), except from [joinFrom] to [joinTo] (month × 100 + day). */
    @ColumnInfo(defaultValue = "0") val keptOut: Boolean = false,
    val joinFrom: Int? = null,
    val joinTo: Int? = null,
    /** For a playlist made from a folder in Music/Playlists: the folder's name, compared without case. */
    val folder: String? = null,
    /**
     * A folder playlist that was deleted: kept, unseen, so the folder isn't made into a playlist again.
     * Other playlists are really deleted.
     */
    @ColumnInfo(defaultValue = "0") val removed: Boolean = false,
    /**
     * A playlist the app makes itself (database 8): [SONG_LIST] is the owner's song list, read-only; [ADDED] is the YouTube
     * songs staff added to Everything (2027-01-02).
     */
    val builtIn: String? = null,
    /** Imported from YouTube (database 9, step 6d): the YouTube playlist's id. */
    val youTubeListId: String? = null,
    /** The videos YouTube listed at the last import, update or check, comma-separated. */
    val youTubeSeen: String? = null,
    /** A change found by the daily check and not applied yet: video ids new on YouTube, and removed from it. */
    val youTubeNew: String? = null,
    val youTubeRemoved: String? = null,
    val youTubeCheckedAt: Long? = null,
    /** The playlist is no longer on YouTube (deleted, or made Private); the tablet copy stays. */
    @ColumnInfo(defaultValue = "0") val youTubeGone: Boolean = false,
) {
    companion object {
        const val SONG_LIST = "song_list"
        const val ADDED = "added"
    }
}

/**
 * One song in a playlist, in order. [songId] is a tablet song's id, a video's track id ("yt:…"), "find:…", or "upload:…"
 * for a song still to come from a phone (phase 7).
 * For songs that aren't (or may not stay) on the tablet, the rest says what the song is and where its video is
 * (database 8), so it can play from YouTube, or from a tablet copy found later.
 */
@Entity(
    tableName = "playlist_songs",
    primaryKeys = ["playlistId", "position"],
    indices = [Index("songId")],
)
data class PlaylistSongEntity(
    val playlistId: Long,
    val position: Int,
    val songId: String,
    val title: String? = null,
    val artist: String? = null,
    val year: Int? = null,
    val videoId: String? = null,
    val startSec: Int? = null,
    val endSec: Int? = null,
    /** The song list's "type": video, mix_segment or whole_video. */
    val kind: String? = null,
    /** Where the file was in an imported playlist file (VLC) or in a folder on a phone (phase 7), for matching. */
    val path: String? = null,
) {
    fun toEntry() = PlaylistEntries.Entry(songId, title, artist, year, videoId, startSec, endSec, kind, path)

    companion object {
        fun of(entry: PlaylistEntries.Entry, playlistId: Long, position: Int) = PlaylistSongEntity(
            playlistId, position, entry.songId, entry.title, entry.artist, entry.year, entry.videoId, entry.startSec, entry.endSec, entry.kind,
            entry.path,
        )
    }
}

@Dao
abstract class PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY name COLLATE NOCASE")
    abstract fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlist_songs ORDER BY playlistId, position")
    abstract fun observeEntries(): Flow<List<PlaylistSongEntity>>

    @Insert
    abstract suspend fun insert(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    abstract suspend fun rename(id: Long, name: String)

    @Query("DELETE FROM playlists WHERE id = :id")
    abstract suspend fun deletePlaylist(id: Long)

    @Query("SELECT * FROM playlists")
    abstract suspend fun allPlaylists(): List<PlaylistEntity>

    @Query("UPDATE playlists SET keptOut = :keptOut, joinFrom = :joinFrom, joinTo = :joinTo WHERE id = :id")
    abstract suspend fun setKeptOut(id: Long, keptOut: Boolean, joinFrom: Int?, joinTo: Int?)

    @Query("UPDATE playlists SET removed = 1 WHERE id = :id")
    abstract suspend fun markRemoved(id: Long)

    @Query("UPDATE playlists SET removed = 0 WHERE id = :id")
    abstract suspend fun unmarkRemoved(id: Long)

    @Query("SELECT songId FROM playlist_songs WHERE playlistId = :id ORDER BY position")
    abstract suspend fun songIds(id: Long): List<String>

    @Query("SELECT * FROM playlist_songs WHERE playlistId = :id ORDER BY position")
    abstract suspend fun entries(id: Long): List<PlaylistSongEntity>

    @Query("DELETE FROM playlist_songs WHERE playlistId = :id")
    abstract suspend fun clearSongs(id: Long)

    @Insert
    abstract suspend fun insertEntries(entries: List<PlaylistSongEntity>)

    @Query("DELETE FROM playlist_songs WHERE songId IN (:songIds)")
    abstract suspend fun removeSongsEverywhere(songIds: List<String>)

    /** Replaces a playlist's songs, keeping their order. */
    @Transaction
    open suspend fun setSongs(id: Long, songIds: List<String>) {
        clearSongs(id)
        insertEntries(songIds.mapIndexed { i, song -> PlaylistSongEntity(id, i, song) })
    }

    /** Replaces a playlist's songs with everything known about each, keeping their order; each song once. */
    @Transaction
    open suspend fun setEntries(id: Long, entries: List<PlaylistSongEntity>) {
        clearSongs(id)
        val seen = HashSet<String>()
        entries.filter { seen.add(it.songId) }.chunked(500).forEachIndexed { chunk, part ->
            insertEntries(part.mapIndexed { i, e -> e.copy(playlistId = id, position = chunk * 500 + i) })
        }
    }

    @Transaction
    open suspend fun create(playlist: PlaylistEntity, songIds: List<String>): Long {
        val id = insert(playlist)
        insertEntries(songIds.mapIndexed { i, song -> PlaylistSongEntity(id, i, song) })
        return id
    }

    @Transaction
    open suspend fun delete(id: Long) {
        clearSongs(id)
        deletePlaylist(id)
    }

    /** Puts back a playlist that was just deleted, as it was. */
    @Transaction
    open suspend fun restore(playlist: PlaylistEntity, entries: List<PlaylistSongEntity>) {
        insert(playlist)
        entries.chunked(500).forEach { insertEntries(it) }
    }

    /** Removes songs from every playlist (deleted from the tablet), closing the gaps in each. */
    @Transaction
    open suspend fun forgetSongs(songIds: List<String>) {
        if (songIds.isEmpty()) return
        val gone = songIds.toSet()
        val affected = allEntries().filter { it.songId in gone }.map { it.playlistId }.toSet()
        affected.forEach { id -> setEntries(id, entries(id).filterNot { it.songId in gone }) }
    }

    @Query("SELECT * FROM playlist_songs")
    abstract suspend fun allEntries(): List<PlaylistSongEntity>

    /** A video found for a song (step 6c), in every playlist that has it; a whole video, so no times. */
    @Query("UPDATE playlist_songs SET videoId = :videoId, startSec = NULL, endSec = NULL, kind = NULL WHERE songId = :songId")
    abstract suspend fun setFoundVideo(songId: String, videoId: String)

    /** A video chosen by staff for a song of one playlist. */
    @Query("UPDATE playlist_songs SET videoId = :videoId, startSec = NULL, endSec = NULL, kind = NULL WHERE playlistId = :playlistId AND songId = :songId")
    abstract suspend fun setChosenVideo(playlistId: Long, songId: String, videoId: String)

    @Query("UPDATE playlist_songs SET kind = :kind WHERE songId = :songId AND videoId IS NULL")
    abstract suspend fun setKind(songId: String, kind: String)

    // ------------------------------------------------------------------ songs from a phone (phase 7)

    /** Songs still to come from a phone, of every playlist (see PlaylistEntries.UPLOAD). */
    @Query("SELECT * FROM playlist_songs WHERE songId LIKE 'upload:%'")
    abstract suspend fun arriving(): List<PlaylistSongEntity>

    @Query("UPDATE playlist_songs SET songId = :songId WHERE songId = :mark")
    abstract suspend fun setArrived(mark: String, songId: String)

    /** Several in one go, so the playlists are worked out again once. */
    @Transaction
    open suspend fun setArrived(ids: Map<String, String>) = ids.forEach { (mark, songId) -> setArrived(mark, songId) }

    // ------------------------------------------------------------------ YouTube playlists (step 6d)

    @Query("SELECT * FROM playlists WHERE id = :id")
    abstract suspend fun playlist(id: Long): PlaylistEntity?

    /** What the tablet knows of a YouTube playlist: its id, the videos last seen, and a change waiting (or none). */
    @Query(
        "UPDATE playlists SET youTubeListId = :listId, youTubeSeen = :seen, youTubeNew = :new, youTubeRemoved = :removed, " +
            "youTubeCheckedAt = :checkedAt, youTubeGone = :gone WHERE id = :id",
    )
    abstract suspend fun setYouTubeState(id: Long, listId: String, seen: String, new: String?, removed: String?, checkedAt: Long, gone: Boolean)

    /** Songs of YouTube playlists that play [videoId] (to turn into songs to find when it's gone). */
    @Query(
        "SELECT s.* FROM playlist_songs s JOIN playlists p ON p.id = s.playlistId " +
            "WHERE p.youTubeListId IS NOT NULL AND s.videoId = :videoId",
    )
    abstract suspend fun youTubeEntriesWithVideo(videoId: String): List<PlaylistSongEntity>

    @Query("UPDATE playlist_songs SET songId = :songId, videoId = NULL, startSec = NULL, endSec = NULL, kind = NULL WHERE playlistId = :playlistId AND position = :position")
    abstract suspend fun makeToFind(playlistId: Long, position: Int, songId: String)
}

// ---------------------------------------------------------------------------------------------- mix presets

/** A saved mix. Faders and genres are stored as text by MixCodec. */
@Entity(tableName = "mix_presets")
data class PresetEntity(
    @PrimaryKey val name: String,
    val faders: String,
    val skippedGenres: String,
    val createdAt: Long,
)

@Dao
interface PresetDao {
    @Query("SELECT * FROM mix_presets ORDER BY createdAt")
    fun observeAll(): Flow<List<PresetEntity>>

    @Query("SELECT * FROM mix_presets")
    suspend fun all(): List<PresetEntity>

    @Query("SELECT COUNT(*) FROM mix_presets")
    suspend fun count(): Int

    @Upsert
    suspend fun upsert(preset: PresetEntity)

    @Query("DELETE FROM mix_presets WHERE name = :name")
    suspend fun delete(name: String)
}

// ---------------------------------------------------------------------------------------------- the owner's song list

/**
 * One song from the owner's song list (playlist.json), kept so songs added to the tablet later still get
 * their year and cover. [key] is SongMatch's "artist|title".
 */
@Entity(tableName = "song_list", primaryKeys = ["key"])
data class SongListEntry(
    val key: String,
    val year: Int?,
    val coverUrl: String?,
    /** The song's YouTube video in the list (database version 5), with the part to play for mix segments. */
    val videoId: String? = null,
    val videoStart: Int? = null,
    val videoEnd: Int? = null,
    /** One of the combiner's 19 genres (database version 10). */
    val genre: String? = null,
    /**
     * The song's id in the list (database version 12); more than one, with spaces between, when the list has the song
     * more than once, as a tablet copy may carry any of them. Null for a list imported before then.
     */
    val listIds: String? = null,
) {
    /** The id the app knows the song by: the first. */
    val listId: String? get() = listIds?.substringBefore(' ')
}

@Dao
abstract class SongListDao {
    @Query("SELECT * FROM song_list")
    abstract suspend fun all(): List<SongListEntry>

    @Query("SELECT * FROM song_list")
    abstract fun observeAll(): Flow<List<SongListEntry>>

    @Query("SELECT COUNT(*) FROM song_list")
    abstract fun observeCount(): Flow<Int>

    @Query("DELETE FROM song_list")
    abstract suspend fun clear()

    @Insert
    abstract suspend fun insert(entries: List<SongListEntry>)

    @Transaction
    open suspend fun replace(entries: List<SongListEntry>) {
        clear()
        entries.chunked(500).forEach { insert(it) }
    }
}
