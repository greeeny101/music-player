package io.github.greeeny101.musicplayer.data

import android.content.ContentUris
import android.provider.MediaStore
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import io.github.greeeny101.musicplayer.library.DecadeSource
import io.github.greeeny101.musicplayer.library.FileTags
import io.github.greeeny101.musicplayer.library.SongInfoRules
import io.github.greeeny101.musicplayer.library.YearSource
import io.github.greeeny101.musicplayer.model.Decade
import io.github.greeeny101.musicplayer.model.EQ_BAND_LABELS
import io.github.greeeny101.musicplayer.model.SavedSound
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.UNKNOWN_ARTIST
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
    /**
     * When the song first came onto the tablet, in seconds since 1970 (Android's "date added"), for the
     * Library's Added column; 0 if not known. A file listed again under a new id keeps the earlier date (ScanPlan).
     */
    @ColumnInfo(defaultValue = "0") val dateAdded: Long = 0,
    /** The tags exactly as found, kept so the Fix song info screen can show them. */
    val yearTag: Int?,
    val genreTag: String?,
    /**
     * The song list's id as written in the file by the companion (database version 12, see FileTags.songListId):
     * "" when the file was looked at and has none, null when it hasn't been looked at (or can't have one).
     */
    val fileListId: String? = null,
    /**
     * For a file added by hand (database version 13): its id ([io.github.greeeny101.musicplayer.library.FileId]) and
     * recording codes, read in the background. Null until read; "" when the file couldn't be read.
     */
    val fileId: String? = null,
    val isrc: String? = null,
    val deezerId: String? = null,
    val mbRecordingId: String? = null,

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

    // From the owner's song list, matched when the list is imported or the song is scanned: by [fileListId], else by
    // artist and title.
    val listYear: Int? = null,
    val listCoverUrl: String? = null,
    /** The list's genre (database version 10): it wins over the file's tag (decided 2026-12-22). */
    val listGenre: String? = null,
    /** Which song of the list it is (database version 12), whichever way it was matched. */
    val listId: String? = null,
    /** What the companion says a file added by hand is (database version 13): these win over the file's own names. */
    val listArtist: String? = null,
    val listTitle: String? = null,

    // The online lookup (only for songs nothing else gives a decade to).
    val onlineYear: Int? = null,
    /** [ONLINE_FOUND] or [ONLINE_NOT_FOUND]; null until looked up. */
    val onlineStatus: String? = null,
    val onlineCheckedAt: Long? = null,
    /** Staff confirmed the year found online ("Right" in Fix song info). */
    @ColumnInfo(defaultValue = "0") val onlineConfirmed: Boolean = false,

    // Measured from the file for auto-level (phase 4); measured again if the file changes.
    val loudnessLufs: Float? = null,
    val peakDb: Float? = null,
    /** When it was measured. Set with no loudness when the file couldn't be measured, so it isn't tried again. */
    val loudnessCheckedAt: Long? = null,

    // "Remember for this song": the "this song" volume and the EQ (10 values in dB, comma-separated).
    val savedTrimDb: Int? = null,
    val savedEq: String? = null,

    /**
     * When the file stopped being in Android's list (e.g. its SD card is out); null while it's there.
     * Missing songs are kept, hidden everywhere, for 90 days in case they come back (see ScanPlan).
     */
    val missingSince: Long? = null,

    /**
     * When another copy of the song took its place (database version 14): it's then on the To delete list and seen nowhere
     * else, because Android doesn't let the app delete a file that came by cable.
     */
    val replacedAt: Long? = null,
) {
    /** The year and decade the app uses, from the file, the song list and the online lookup. */
    fun songYear() = SongInfoRules.choose(
        decade = decade?.let(::decadeNamed),
        source = DecadeSource.entries.find { it.name == decadeSource } ?: DecadeSource.NONE,
        year = year,
        listYear = listYear,
        onlineYear = onlineYear.takeIf { onlineStatus == ONLINE_FOUND },
    )

    /** Whether to ask the music database: nothing else gave this song a decade. */
    val needsLookup: Boolean
        get() = decadeOverride == null && songYear().decade == null

    /** Not one of the companion's copies, which have the song list's id inside. An MP3 not looked at yet doesn't count. */
    val isHandAdded: Boolean
        get() = if (fileName.substringAfterLast('.', "").lowercase() in FileTags.SONG_ID_EXTENSIONS) fileListId == "" else fileListId.isNullOrEmpty()

    /**
     * With what the owner's song list says about it: [own], found by the file's id, before [listed], found by the song
     * list's id in the file or by its names.
     */
    fun withListInfo(own: TabletSongEntity?, listed: SongListEntry?): SongEntity =
        if (own != null && isHandAdded) {
            copy(
                listYear = own.year, listCoverUrl = own.coverUrl, listGenre = own.genre, listId = own.listId,
                listArtist = own.artist, listTitle = own.title,
            )
        } else {
            copy(
                listYear = listed?.year, listCoverUrl = listed?.coverUrl, listGenre = listed?.genre, listId = listed?.listId,
                listArtist = null, listTitle = null,
            )
        }

    /**
     * The same when a new song list comes in. A file added by hand that's gone from the tablet keeps the song it was
     * matched to while the list has that song, even if the list no longer mentions the file: playlists find another
     * copy by it.
     */
    fun withNewListInfo(own: TabletSongEntity?, listed: SongListEntry?, inList: (String) -> Boolean): SongEntity =
        if (missingSince != null && own == null && isHandAdded && listId?.let(inList) == true) this else withListInfo(own, listed)

    companion object {
        const val ONLINE_FOUND = "FOUND"
        const val ONLINE_NOT_FOUND = "NOT_FOUND"
    }
}

fun SongEntity.toTrack(): Track {
    val chosen = songYear()
    val override = decadeOverride?.let(::decadeNamed)
    return Track(
        id = id.toString(),
        title = listTitle ?: title,
        artist = listArtist ?: artist ?: UNKNOWN_ARTIST,
        album = album,
        // A year from another decade than the one staff chose would only confuse ("70s" but "1986").
        year = chosen.year?.takeIf { override == null || Decade.of(it) == override },
        genre = listGenre ?: genre,
        durationSec = (durationMs / 1000).toInt(),
        folder = "/" + folder.trimEnd('/'),
        decadeOverride = override,
        genreOverride = genreOverride,
        hidden = hidden,
        uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id).toString(),
        guessedDecade = chosen.decade,
        lastPlayedAt = lastPlayedAt,
        coverUrl = listCoverUrl,
        foundOnlineToCheck = chosen.source == YearSource.ONLINE && !onlineConfirmed && decadeOverride == null,
        // A file the companion knows, but whose song isn't in the list, has details and no id.
        inSongList = listId != null || (listTitle == null && (listYear != null || listCoverUrl != null || listGenre != null)),
        loudnessLufs = loudnessLufs,
        loudnessMeasured = loudnessCheckedAt != null,
        savedSound = savedTrimDb?.let { SavedSound(it, decodeEq(savedEq)) },
        addedAt = dateAdded * 1000,
        fileName = fileName,
        sizeBytes = sizeBytes,
        listId = listId ?: fileListId?.ifEmpty { null },
        hasIdInFile = !fileListId.isNullOrEmpty(),
    )
}

/** The saved EQ as stored: "0,0,1.5,…"; anything unreadable counts as flat. */
fun encodeEq(bands: List<Float>): String = bands.joinToString(",")

fun decodeEq(text: String?): List<Float> {
    val values = text?.split(',')?.map { it.toFloatOrNull() ?: 0f }.orEmpty()
    return List(EQ_BAND_LABELS.size) { values.getOrElse(it) { 0f } }
}

/**
 * What the owner's song list says about a file added to a tablet by hand (database version 13), by the file's id:
 * `tablet_files` on the list's songs, and `tablet_songs` for files whose song isn't in the list (no [listId]).
 */
@Entity(tableName = "tablet_songs")
data class TabletSongEntity(
    @PrimaryKey val fileId: String,
    val listId: String?,
    val artist: String?,
    val title: String?,
    val year: Int?,
    val genre: String?,
    val coverUrl: String?,
)

/** What was read from a file added by hand, while it had this size and date. */
class FileInfo(val songId: Long, val sizeBytes: Long, val dateModified: Long, val fileId: String, val codes: FileTags.Codes)

/** One song's measurement; [lufs] and [peakDb] are null when it couldn't be measured. */
data class LoudnessResult(val id: Long, val lufs: Float?, val peakDb: Float?, val at: Long)

/** Tolerant of decade names it doesn't know. */
private fun decadeNamed(name: String): Decade? = Decade.entries.find { it.name == name }

@Dao
abstract class SongDao {
    /** The songs that are on the tablet now: not missing, and not an old copy to delete. */
    @Query("SELECT * FROM songs WHERE missingSince IS NULL AND replacedAt IS NULL ORDER BY title COLLATE NOCASE")
    abstract fun observeAll(): Flow<List<SongEntity>>

    /** The songs that were on the tablet and aren't now, kept for a while (see ScanPlan), and old copies to delete. */
    @Query("SELECT * FROM songs WHERE missingSince IS NOT NULL OR replacedAt IS NOT NULL")
    abstract fun observeMissing(): Flow<List<SongEntity>>

    /** Every saved song, including missing ones. */
    @Query("SELECT * FROM songs")
    abstract suspend fun all(): List<SongEntity>

    @Upsert
    abstract suspend fun upsert(songs: List<SongEntity>)

    @Query("DELETE FROM songs WHERE id IN (:ids)")
    abstract suspend fun delete(ids: List<Long>)

    @Query("UPDATE songs SET hidden = :hidden WHERE id IN (:ids)")
    abstract suspend fun setHidden(ids: List<Long>, hidden: Boolean)

    /** Null puts the decade back to what the app works out by itself. */
    @Query("UPDATE songs SET decadeOverride = :decade WHERE id IN (:ids)")
    abstract suspend fun setDecadeOverride(ids: List<Long>, decade: String?)

    /** Null puts the genre back to the one in the file. */
    @Query("UPDATE songs SET genreOverride = :genre WHERE id IN (:ids)")
    abstract suspend fun setGenreOverride(ids: List<Long>, genre: String?)

    @Query("UPDATE songs SET onlineYear = :year, onlineStatus = :status, onlineCheckedAt = :at WHERE id = :id")
    abstract suspend fun setOnlineResult(id: Long, year: Int?, status: String, at: Long)

    @Query("UPDATE songs SET onlineConfirmed = 1 WHERE id IN (:ids)")
    abstract suspend fun confirmOnline(ids: List<Long>)

    @Query("UPDATE songs SET listYear = :year, listCoverUrl = :cover, listGenre = :genre, listId = :listId, listArtist = :artist, listTitle = :title WHERE id = :id")
    abstract suspend fun setListInfo(id: Long, year: Int?, cover: String?, genre: String?, listId: String?, artist: String?, title: String?)

    /** Only while the file is still the one that was read. */
    @Query(
        "UPDATE songs SET fileId = :fileId, isrc = :isrc, deezerId = :deezerId, mbRecordingId = :mbRecordingId " +
            "WHERE id = :id AND sizeBytes = :size AND dateModified = :modified",
    )
    abstract suspend fun setFileInfo(id: Long, size: Long, modified: Long, fileId: String, isrc: String?, deezerId: String?, mbRecordingId: String?)

    @Query("SELECT * FROM tablet_songs")
    abstract suspend fun tabletSongs(): List<TabletSongEntity>

    @Query("DELETE FROM tablet_songs")
    abstract suspend fun clearTabletSongs()

    @Upsert
    abstract suspend fun insertTabletSongs(songs: List<TabletSongEntity>)

    @Transaction
    open suspend fun replaceTabletSongs(songs: List<TabletSongEntity>) {
        clearTabletSongs()
        songs.chunked(500).forEach { insertTabletSongs(it) }
    }

    /** Keeps playlists pointing at a song whose media-list id changed (see LibraryRepository.scan). */
    @Query("UPDATE playlist_songs SET songId = :newId WHERE songId = :oldId")
    abstract suspend fun movePlaylistEntries(oldId: String, newId: String)

    /** The same for a song on the Removed for good list. */
    @Query("UPDATE removed_songs SET songId = :newId WHERE songId = :oldId")
    abstract suspend fun moveRemovedEntries(oldId: String, newId: String)

    @Query("UPDATE songs SET playCount = playCount + 1, lastPlayedAt = :at WHERE id = :id")
    abstract suspend fun recordPlay(id: Long, at: Long)

    @Query("UPDATE songs SET loudnessLufs = :lufs, peakDb = :peak, loudnessCheckedAt = :at WHERE id = :id")
    abstract suspend fun setLoudness(id: Long, lufs: Float?, peak: Float?, at: Long)

    /** Several measurements in one go, so the library (and every screen showing it) updates once. */
    @Transaction
    open suspend fun setLoudness(results: List<LoudnessResult>) {
        results.forEach { setLoudness(it.id, it.lufs, it.peakDb, it.at) }
    }

    /** Null [trimDb] forgets the saved sound. */
    @Query("UPDATE songs SET savedTrimDb = :trimDb, savedEq = :eq WHERE id = :id")
    abstract suspend fun setSavedSound(id: Long, trimDb: Int?, eq: String?)

    /**
     * Applies a scan in one go, so the library never shows half a scan. [moved] maps old ids to new ones. [copies]
     * maps songs being forgotten to another copy of the same song, which takes their places in playlists.
     */
    @Transaction
    open suspend fun applyScan(changed: List<SongEntity>, gone: List<Long>, moved: Map<Long, Long> = emptyMap(), copies: Map<String, String> = emptyMap()) {
        changed.chunked(500).forEach { upsert(it) }
        gone.chunked(500).forEach { delete(it) }
        moved.forEach { (old, new) ->
            movePlaylistEntries(old.toString(), new.toString())
            moveRemovedEntries(old.toString(), new.toString())
        }
        copies.forEach { (old, copy) -> movePlaylistEntries(old, copy) }
    }

    @Transaction
    open suspend fun setListInfo(updates: List<SongEntity>) {
        updates.forEach { setListInfo(it.id, it.listYear, it.listCoverUrl, it.listGenre, it.listId, it.listArtist, it.listTitle) }
    }
}

@Database(
    entities = [
        SongEntity::class,
        PlaylistEntity::class,
        PlaylistSongEntity::class,
        PresetEntity::class,
        SongListEntry::class,
        RemovedSongEntity::class,
        TabletSongEntity::class,
        SongDownloadEntity::class,
    ],
    version = 14,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5),
        // 6: songs.dateAdded (the Library's Added column); filled in by the scan at the next start.
        AutoMigration(from = 5, to = 6),
        // 7 (step 6a): playlists kept out of Everything (with dates), and folder playlists.
        AutoMigration(from = 6, to = 7),
        // 8 (step 6b): playlist songs that aren't tablet songs (title, artist, year, video, …), built-in playlists.
        AutoMigration(from = 7, to = 8),
        // 9 (step 6d): playlists imported from YouTube, and the daily check's findings.
        AutoMigration(from = 8, to = 9),
        // 10 (2026-12-22): the song list's genres (song_list.genre, songs.listGenre).
        AutoMigration(from = 9, to = 10),
        // 11 (2026-12-24): songs removed for good (removed_songs).
        AutoMigration(from = 10, to = 11),
        // 12 (step 9b): the song list's ids (songs.fileListId and listId, song_list.listIds, removed_songs.listId).
        AutoMigration(from = 11, to = 12),
        // 13 (2026-12-27): files added by hand (songs.fileId, its codes, listArtist and listTitle; tablet_songs).
        AutoMigration(from = 12, to = 13),
        // 14 (2026-12-30): songs over the internet (song_downloads), and old copies to delete (songs.replacedAt).
        AutoMigration(from = 13, to = 14),
    ],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun songs(): SongDao
    abstract fun playlists(): PlaylistDao
    abstract fun presets(): PresetDao
    abstract fun songList(): SongListDao
    abstract fun removed(): RemovedSongDao
    abstract fun songDownloads(): SongDownloadDao
}
