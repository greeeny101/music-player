package io.github.greeeny101.musicplayer.data

import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn

/**
 * Playlists, saved on the tablet. A song that's no longer on the tablet stays in the saved playlist
 * (in case it comes back) but isn't shown or played.
 */
class PlaylistRepository(
    private val db: AppDatabase,
    scope: CoroutineScope,
    songs: StateFlow<List<Track>?>,
) {
    private val dao = db.playlists()

    val playlists: StateFlow<List<Playlist>> = combine(dao.observePlaylists(), dao.observeEntries(), songs) { lists, entries, library ->
        val present = library?.mapTo(HashSet()) { it.id }
        val byList = entries.groupBy({ it.playlistId }, { it.songId })
        lists.map { p ->
            Playlist(
                id = p.id.toString(),
                name = p.name,
                trackIds = byList[p.id].orEmpty().filter { present == null || it in present },
                receivedFrom = p.receivedFrom,
            )
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Returns the new playlist's id. */
    suspend fun create(name: String, songIds: List<String>): String =
        dao.create(PlaylistEntity(name = name, createdAt = System.currentTimeMillis()), songIds.distinct()).toString()

    /** Adds songs to the end, skipping ones already in it. */
    suspend fun add(id: String, songIds: List<String>) {
        val key = id.toLongOrNull() ?: return
        val existing = dao.songIds(key)
        dao.setSongs(key, existing + songIds.distinct().filterNot { it in existing })
    }

    suspend fun setSongs(id: String, songIds: List<String>) {
        id.toLongOrNull()?.let { dao.setSongs(it, songIds.distinct()) }
    }

    suspend fun rename(id: String, name: String) {
        id.toLongOrNull()?.let { dao.rename(it, name) }
    }

    suspend fun delete(id: String) {
        id.toLongOrNull()?.let { dao.delete(it) }
    }

    /** Songs deleted from the tablet leave every playlist. */
    suspend fun forgetSongs(songIds: Collection<String>) = dao.forgetSongs(songIds.toList())
}
