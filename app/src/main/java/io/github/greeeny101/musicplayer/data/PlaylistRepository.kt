package io.github.greeeny101.musicplayer.data

import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.playlists.FolderPlaylists
import io.github.greeeny101.musicplayer.playlists.PlaylistRules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Playlists, saved on the tablet. A song that's no longer on the tablet stays in the saved playlist
 * (in case it comes back) but isn't shown or played.
 *
 * Folder playlists (Music/Playlists/<name>, from step 6a) save no songs: theirs are whatever is in the folder now.
 * A new folder becomes a playlist by itself, announced through [notices].
 */
class PlaylistRepository(
    private val db: AppDatabase,
    scope: CoroutineScope,
    songs: StateFlow<List<Track>?>,
) {
    private val dao = db.playlists()

    private val folders: StateFlow<Map<String, FolderPlaylists.Folder>> =
        songs.filterNotNull()
            .map { FolderPlaylists.songsByFolder(it) }
            .flowOn(Dispatchers.Default)
            .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    val playlists: StateFlow<List<Playlist>> = combine(dao.observePlaylists(), dao.observeEntries(), songs, folders) { lists, entries, library, byFolder ->
        val present = library?.mapTo(HashSet()) { it.id }
        val byList = entries.groupBy({ it.playlistId }, { it.songId })
        lists.filterNot { it.removed }.map { p ->
            Playlist(
                id = p.id.toString(),
                name = p.name,
                trackIds = if (p.folder != null) {
                    byFolder[FolderPlaylists.key(p.folder)]?.trackIds.orEmpty()
                } else {
                    byList[p.id].orEmpty().filter { present == null || it in present }
                },
                receivedFrom = p.receivedFrom,
                keptOut = p.keptOut,
                joinFrom = p.joinFrom,
                joinTo = p.joinTo,
                folder = p.folder,
            )
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** "New playlist from folder: Christmas (24 songs)". */
    val notices: SharedFlow<String> = _notices

    init {
        // One at a time, so a folder is never made into two playlists.
        scope.launch {
            folders.collect { byFolder ->
                if (byFolder.isEmpty()) return@collect
                val saved = dao.allPlaylists()
                val known = saved.mapNotNullTo(HashSet()) { it.folder?.let(FolderPlaylists::key) }
                val names = saved.filterNot { it.removed }.mapTo(mutableListOf()) { it.name }
                for (folder in FolderPlaylists.toCreate(byFolder, known)) {
                    val name = FolderPlaylists.playlistName(folder.name, names)
                    names += name
                    dao.insert(PlaylistEntity(name = name, createdAt = System.currentTimeMillis(), folder = folder.name))
                    val count = folder.trackIds.size
                    _notices.tryEmit("New playlist from folder: $name (${if (count == 1) "1 song" else "$count songs"})")
                }
            }
        }
    }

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

    /** Takes songs out of one playlist (they stay on the tablet). */
    suspend fun remove(id: String, songIds: Collection<String>) {
        val key = id.toLongOrNull() ?: return
        val gone = songIds.toSet()
        dao.setSongs(key, dao.songIds(key).filterNot { it in gone })
    }

    /** Saves a new order of the songs staff can see; songs not on the tablet now keep their places. */
    suspend fun reorder(id: String, shownOrder: List<String>) {
        val key = id.toLongOrNull() ?: return
        dao.setSongs(key, PlaylistRules.reorder(dao.songIds(key), shownOrder))
    }

    suspend fun rename(id: String, name: String) {
        id.toLongOrNull()?.let { dao.rename(it, name) }
    }

    suspend fun setKeptOut(id: String, keptOut: Boolean, joinFrom: Int?, joinTo: Int?) {
        id.toLongOrNull()?.let { dao.setKeptOut(it, keptOut, joinFrom.takeIf { keptOut }, joinTo.takeIf { keptOut }) }
    }

    /** A folder playlist is only marked, so its folder isn't made into a playlist again; the files stay. */
    suspend fun delete(id: String) {
        val key = id.toLongOrNull() ?: return
        if (dao.allPlaylists().find { it.id == key }?.folder != null) dao.markRemoved(key) else dao.delete(key)
    }

    /** Songs deleted from the tablet leave every playlist. */
    suspend fun forgetSongs(songIds: Collection<String>) = dao.forgetSongs(songIds.toList())
}
