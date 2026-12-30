package io.github.greeeny101.musicplayer.library

import io.github.greeeny101.musicplayer.data.SongEntity
import io.github.greeeny101.musicplayer.data.SongListEntry
import io.github.greeeny101.musicplayer.data.TabletSongEntity

/**
 * Works out what a library scan changes, from what Android lists now and what the app has saved.
 * Plain Kotlin, so it can be tested.
 *
 * - A song found keeps everything set for it in the app; what comes from the file is refreshed.
 *   Its loudness is kept only while the file's size and date are unchanged.
 * - A song listed under a new id (a file copied over again, or a card being listed again) is matched by
 *   where the file is, and takes over the old row: its settings, and its place in playlists.
 * - A song not found is **kept, hidden, for [KEEP_MISSING_MS]** (decided 2026-12-20): music on an SD
 *   card that's out, or that Android is still listing again after it went back in, comes back with
 *   everything as it was. After that it's removed.
 */
object ScanPlan {

    data class Result(
        /** Rows to write: new, refreshed, or just gone missing. */
        val changed: List<SongEntity>,
        /** Rows to delete: taken over by a new id, or missing for too long. */
        val gone: List<Long>,
        /** Old id to new id, so playlists follow the song. */
        val moved: Map<Long, Long>,
    )

    const val KEEP_MISSING_MS = 90L * 24 * 60 * 60 * 1000

    fun plan(
        found: List<SongEntity>,
        saved: Map<Long, SongEntity>,
        listed: (SongEntity) -> SongListEntry?,
        now: Long,
        /** What the song list says about a file added by hand, by the file's id. */
        own: (String) -> TabletSongEntity? = { null },
    ): Result {
        val foundIds = found.mapTo(HashSet()) { it.id }
        val notFound = saved.values.filter { it.id !in foundIds }
        val notFoundByPath = notFound.associateBy { it.folder + it.fileName }
        val moved = HashMap<Long, Long>()

        val changed = found.mapNotNullTo(ArrayList()) { row ->
            val old = saved[row.id] ?: notFoundByPath[row.folder + row.fileName]?.also { moved[it.id] = row.id }
            // Keep what was set in the app or found online; refresh everything that comes from the file.
            val merged = row.copy(
                dateAdded = earlierDate(old?.dateAdded, row.dateAdded),
                decadeOverride = old?.decadeOverride,
                genreOverride = old?.genreOverride,
                hidden = old?.hidden ?: false,
                playCount = old?.playCount ?: 0,
                lastPlayedAt = old?.lastPlayedAt,
                onlineYear = old?.onlineYear,
                onlineStatus = old?.onlineStatus,
                onlineCheckedAt = old?.onlineCheckedAt,
                onlineConfirmed = old?.onlineConfirmed ?: false,
                savedTrimDb = old?.savedTrimDb,
                savedEq = old?.savedEq,
                missingSince = null,
                replacedAt = old?.replacedAt,
            ).let { if (old != null && sameFile(old, row)) it.withFileInfoOf(old) else it }
                .let { it.withListInfo(it.fileId?.let(own), listed(it)) }
            merged.takeIf { it != saved[row.id] }
        }

        val gone = ArrayList<Long>(moved.keys)
        for (song in notFound) {
            if (song.id in moved) continue
            val since = song.missingSince
            when {
                since == null -> changed += song.copy(missingSince = now)
                now - since > KEEP_MISSING_MS -> gone += song.id
            }
        }
        return Result(changed, gone, moved)
    }

    /** The songs a scan forgets because they've been missing too long, not those only listed under a new id. */
    fun forgotten(plan: Result, saved: Map<Long, SongEntity>): List<SongEntity> =
        plan.gone.filter { it !in plan.moved }.mapNotNull(saved::get)

    /**
     * A song keeps the date it first came onto the tablet, even when Android lists it again under a new id
     * (e.g. its SD card went back in). 0 means not known.
     */
    private fun earlierDate(old: Long?, new: Long): Long = when {
        old == null || old <= 0 -> new
        new <= 0 -> old
        else -> minOf(old, new)
    }

    /** A file that changed is measured, and its id worked out, again. */
    private fun sameFile(old: SongEntity, new: SongEntity) =
        old.sizeBytes == new.sizeBytes && old.dateModified == new.dateModified

    private fun SongEntity.withFileInfoOf(old: SongEntity) = copy(
        loudnessLufs = old.loudnessLufs, peakDb = old.peakDb, loudnessCheckedAt = old.loudnessCheckedAt,
        fileId = old.fileId, isrc = old.isrc, deezerId = old.deezerId, mbRecordingId = old.mbRecordingId,
    )
}
