package io.github.greeeny101.musicplayer.data

import io.github.greeeny101.musicplayer.companion.InboxPlaylist
import io.github.greeeny101.musicplayer.library.SongList
import io.github.greeeny101.musicplayer.library.SongMatch
import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.YouTubeVideo
import io.github.greeeny101.musicplayer.playlists.FolderPlaylists
import io.github.greeeny101.musicplayer.playlists.PlaylistEntries
import io.github.greeeny101.musicplayer.playlists.PlaylistMatcher
import io.github.greeeny101.musicplayer.playlists.PlaylistRules
import io.github.greeeny101.musicplayer.playlists.SavedVideos
import io.github.greeeny101.musicplayer.playlists.YouTubePlaylists
import io.github.greeeny101.musicplayer.upload.UploadPlaylist
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate

/**
 * Playlists, saved on the tablet. A song that's no longer on the tablet stays in the saved playlist (in case it
 * comes back); another copy of the same song plays in its place, else it isn't shown or played.
 *
 * Folder playlists (Music/Playlists/<name>, from step 6a) save no songs: theirs are whatever is in the folder now.
 * A new folder becomes a playlist by itself, announced through [notices].
 *
 * From step 6b a playlist can also hold songs that aren't on the tablet (the owner's song list, imports):
 * each saved entry says what the song is and where its video is, and [PlaylistEntries.resolve] decides,
 * whenever the library changes, whether it plays from the tablet or from YouTube.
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

    /** The tablet's songs by id, and by the song list's id and artist and title (for entries saved as videos or "find:"). */
    private class Tablet(val byId: Map<String, Track>, val byKey: Map<String, String>, val missing: Map<String, Track> = emptyMap())

    /** Songs no longer on the tablet, by id. */
    private val missing: Flow<Map<String, Track>> = db.songs().observeMissing()
        .distinctUntilChanged()
        .map { rows -> rows.map { it.toTrack() }.associateBy { it.id } }

    private val tablet: StateFlow<Tablet> = songs.filterNotNull()
        .map { library -> Tablet(library.associateBy { it.id }, PlaylistEntries.tabletIndex(library)) }
        .combine(missing) { now, gone -> Tablet(now.byId, now.byKey, gone) }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.Eagerly, Tablet(emptyMap(), emptyMap()))

    /** The owner's song list: which of its songs a playlist's song is, and the genre of those that play from YouTube. */
    private val songList: Flow<Map<String, SongListEntry>> = db.songList().observeAll()
        .map { SongList.index(it) }
        .onEach { listedNow = it }
        .flowOn(Dispatchers.Default)

    /** The latest [songList], once read. */
    @Volatile
    private var listedNow: Map<String, SongListEntry> = emptyMap()

    val playlists: StateFlow<List<Playlist>> = combine(
        dao.observePlaylists(), dao.observeEntries(), tablet, folders, songList,
    ) { lists, entries, library, byFolder, listed ->
        val byList = entries.groupBy { it.playlistId }
        lists.filterNot { it.removed }.map { p ->
            val base = Playlist(
                id = p.id.toString(),
                name = p.name,
                trackIds = emptyList(),
                keptOut = p.keptOut,
                joinFrom = p.joinFrom,
                joinTo = p.joinTo,
                folder = p.folder,
                isSongList = p.builtIn == PlaylistEntity.SONG_LIST,
                isAdded = p.builtIn == PlaylistEntity.ADDED,
                youTubeListId = p.youTubeListId,
                youTubeNew = idList(p.youTubeNew).size,
                youTubeRemoved = idList(p.youTubeRemoved).size,
                youTubeCheckedAt = p.youTubeCheckedAt,
                youTubeGone = p.youTubeGone,
            )
            if (p.folder != null) {
                base.copy(trackIds = byFolder[FolderPlaylists.key(p.folder)]?.trackIds.orEmpty())
            } else {
                val r = PlaylistEntries.resolve(byList[p.id].orEmpty().map { it.toEntry() }, library.byId, library.byKey, listed, library.missing)
                base.copy(
                    trackIds = r.trackIds,
                    videos = r.videos,
                    savedIds = r.savedIds,
                    byHandOnly = r.byHandOnly,
                    notOnYouTube = r.notOnYouTube,
                    toFindCount = r.toFind,
                    youTubeCount = r.videos.size - r.notOnYouTube.size - r.toFind,
                    arriving = r.arriving,
                )
            }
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
    suspend fun create(name: String, songIds: List<String>, keptOut: Boolean = false): String =
        dao.create(PlaylistEntity(name = name, createdAt = System.currentTimeMillis(), keptOut = keptOut), songIds.distinct()).toString()

    /** Adds tablet songs to the end, skipping ones already in it. Returns how many were added. */
    suspend fun add(id: String, songIds: List<String>): Int {
        val key = id.toLongOrNull() ?: return 0
        val existing = dao.entries(key)
        val shown = find(id)?.trackIds.orEmpty().toSet() + existing.map { it.songId }
        val added = songIds.distinct().filterNot { it in shown }
        dao.setEntries(key, existing + added.map { PlaylistSongEntity(key, 0, it) })
        return added.size
    }

    /**
     * Saves a YouTube song at the end of a playlist, called [names], with its year if the song list or its title has one.
     * False when it's there already ([SavedVideos.add]).
     */
    suspend fun addVideo(id: String, video: Track, names: SavedVideos.Names): Boolean = withContext(Dispatchers.Default) {
        val key = id.toLongOrNull() ?: return@withContext false
        val year = SongList.find(listedNow, video.video?.listId, names.artist, names.title)?.year
            ?: YouTubePlaylists.yearInTitle(video.title, LocalDate.now().year)
        val entry = SavedVideos.entry(video, names, year) ?: return@withContext false
        val library = tablet.value
        val rows = SavedVideos.add(dao.entries(key).map { it.toEntry() }, entry) {
            PlaylistEntries.resolve(it, library.byId, library.byKey, listedNow, library.missing).trackIds
        } ?: return@withContext false
        dao.setEntries(key, rows.mapIndexed { i, row -> PlaylistSongEntity.of(row, key, i) })
        true
    }

    /** Saves a YouTube song in "Added to Everything", made the first time ([addVideo]). False when it's there already. */
    suspend fun addToEverything(video: Track, names: SavedVideos.Names): Boolean {
        // One at a time, or two phones at once could make two of them.
        val id = makingAdded.withLock {
            dao.allPlaylists().find { it.builtIn == PlaylistEntity.ADDED }?.id
                ?: dao.insert(PlaylistEntity(name = freeName(ADDED_NAME), createdAt = System.currentTimeMillis(), builtIn = PlaylistEntity.ADDED))
        }
        return addVideo(id.toString(), video, names)
    }

    private val makingAdded = Mutex()

    /** The tablet's own copy of a YouTube song, which plays instead of it in a playlist. */
    fun tabletCopy(entry: PlaylistEntries.Entry): Track? {
        val library = tablet.value
        return PlaylistEntries.resolve(listOf(entry), library.byId, library.byKey, listedNow).trackIds.firstNotNullOfOrNull(library.byId::get)
    }

    /**
     * Joins playlists into [intoId] (its songs first) or into a new playlist called [newName], keeping
     * everything known about each song; a song in more than one of them appears once.
     */
    suspend fun merge(ids: List<String>, intoId: String?, newName: String) {
        val ordered = ids.sortedBy { it != intoId }.mapNotNull { find(it) }
        val seen = HashSet<String>()
        val merged = mutableListOf<PlaylistSongEntity>()
        for (playlist in ordered) {
            val entries = if (playlist.isFolder) {
                playlist.trackIds.map { PlaylistSongEntity(0, 0, it) }
            } else {
                dao.entries(playlist.id.toLong())
            }
            val shownBySaved = playlist.savedIds.entries.associate { (shown, saved) -> saved to shown }
            for (entry in entries) {
                val shown = shownBySaved[entry.songId] ?: entry.songId
                if (seen.add(shown)) merged += entry
            }
        }
        val target = intoId?.toLongOrNull()
        if (target != null) {
            dao.setEntries(target, merged)
        } else {
            val newId = dao.insert(PlaylistEntity(name = newName, createdAt = System.currentTimeMillis()))
            dao.setEntries(newId, merged)
        }
    }

    /** Takes songs out of one playlist (they stay on the tablet). [songIds] are the ids shown. */
    suspend fun remove(id: String, songIds: Collection<String>) {
        val key = id.toLongOrNull() ?: return
        val gone = savedIds(id, songIds).toSet()
        val shown = songIds.toSet()
        val library = tablet.value
        // A song can be saved twice and shown once (a file that's gone, and the copy that plays for it): both go.
        dao.setEntries(key, dao.entries(key).filterNot { row ->
            row.songId in gone ||
                PlaylistEntries.resolve(listOf(row.toEntry()), library.byId, library.byKey, listedNow, library.missing).trackIds.any { it in shown }
        })
    }

    /** Saves a new order of the songs staff can see; songs not shown now keep their places. */
    suspend fun reorder(id: String, shownOrder: List<String>) {
        val key = id.toLongOrNull() ?: return
        val entries = dao.entries(key)
        val bySaved = entries.associateBy { it.songId }
        val order = PlaylistRules.reorder(entries.map { it.songId }, savedIds(id, shownOrder))
        dao.setEntries(key, order.mapNotNull(bySaved::get))
    }

    /**
     * Makes (or replaces the songs of) the built-in "Song list" playlist from the owner's song list. Staff don't see
     * it as a playlist (decided 2026-12-24): it's where Everything gets the list's songs. Returns how many it has.
     */
    suspend fun replaceSongList(entries: List<PlaylistEntries.Entry>): Int {
        val saved = dao.allPlaylists()
        val id = saved.find { it.builtIn == PlaylistEntity.SONG_LIST }?.id ?: run {
            val names = saved.filterNot { it.removed }.mapTo(HashSet()) { it.name.lowercase() }
            val name = listOf(SONG_LIST_NAME, "Owner's song list", "Imported song list").firstOrNull { it.lowercase() !in names }
                ?: "$SONG_LIST_NAME ${System.currentTimeMillis() % 1000}"
            dao.insert(PlaylistEntity(name = name, createdAt = System.currentTimeMillis(), builtIn = PlaylistEntity.SONG_LIST))
        }
        // Videos found on YouTube, and "Not on YouTube" marks, survive importing the list again.
        val rows = PlaylistRules.keepFound(entries.mapIndexed { i, entry -> PlaylistSongEntity.of(entry, id, i) }, dao.entries(id))
        dao.setEntries(id, rows)
        return rows.size
    }

    /** The song list's songs as saved, in its order; empty before one is imported. */
    suspend fun songListEntries(): List<PlaylistEntries.Entry> =
        dao.allPlaylists().find { it.builtIn == PlaylistEntity.SONG_LIST }?.let { list -> dao.entries(list.id).map { it.toEntry() } }.orEmpty()

    /**
     * After a song list import: songs in saved playlists with no year get the list's year, so a newer list from
     * the combiner reaches playlists imported earlier. Folder playlists (their songs are the tablet's) and the
     * song list itself are left alone. Returns how many songs got a year.
     */
    suspend fun fillYearsFromSongList(): Int {
        val index = songListIndex()
        if (index.isEmpty()) return 0
        var filled = 0
        for (p in dao.allPlaylists()) {
            if (p.removed || p.folder != null || p.builtIn == PlaylistEntity.SONG_LIST) continue
            val before = dao.entries(p.id)
            val after = PlaylistRules.fillYears(before) { artist, title -> SongList.find(index, null, artist, title)?.year } ?: continue
            filled += after.count { it.year != null } - before.count { it.year != null }
            dao.setEntries(p.id, after)
        }
        return filled
    }

    /** Matches imported songs against the tablet's [library] and the owner's song list (its years and videos). */
    suspend fun importMatcher(library: List<Track>): PlaylistMatcher {
        // The song list's own artist and title, from its playlist: the video plays that version, not "(Live …)".
        val names = HashMap<String, Pair<String?, String?>>()
        dao.allPlaylists().find { it.builtIn == PlaylistEntity.SONG_LIST }?.let { list ->
            for (entry in dao.entries(list.id)) {
                SongMatch.keys(entry.artist, entry.title).forEach { names.putIfAbsent(it, entry.artist to entry.title) }
            }
        }
        val list = songListIndex().mapValues { (_, row) ->
            val (artist, title) = names[row.key] ?: (null to null)
            val video = row.videoId?.let { YouTubeVideo(it, row.videoStart ?: 0, row.videoEnd) }
            PlaylistMatcher.ListSong(row.year, video, title, artist, row.listId)
        }
        return PlaylistMatcher(library, list)
    }

    /** The owner's song list as saved now, for [SongList.find] and [PlaylistEntries.resolve]. */
    suspend fun songListIndex(): Map<String, SongListEntry> = SongList.index(db.songList().all())

    /**
     * Every playlist as it's sent to the companion (step 9d), kept-out ones too, but not the song list itself. Songs
     * missing for now (the SD card is out) still count, or the playlist would be sent again without them.
     */
    suspend fun forInbox(): List<InboxPlaylist.Saved> = withContext(Dispatchers.Default) {
        val saved = dao.allPlaylists().filter { !it.removed && it.builtIn != PlaylistEntity.SONG_LIST }.sortedBy { it.id }
        val songs = db.songs().all()
        val byHand = songs.filter { it.isHandAdded }
        val files = byHand.mapNotNull { song -> song.handAdded()?.let { song.id.toString() to it } }.toMap()
        val unread = byHand.filter { it.fileId == null && it.missingSince == null }.mapTo(HashSet()) { it.id.toString() }
        val tracks = songs.map { it.toTrack() }
        val byId = tracks.associateBy { it.id }
        val byFolder = FolderPlaylists.songsByFolder(tracks)
        val index = songListIndex()
        val library = InboxPlaylist.Saved(
            InboxPlaylist.LIBRARY_ID,
            0,
            InboxPlaylist(
                name = "Songs added by hand",
                kind = InboxPlaylist.Kind.LIBRARY,
                youTubePlaylistId = null,
                keptOut = false,
                joinFrom = null,
                joinTo = null,
                songs = InboxPlaylist.songs(files.keys.sorted().map { PlaylistEntries.Entry(it) }, byId, index, files),
            ),
            ready = unread.isEmpty(),
        )
        listOf(library) + saved.map { p ->
            val entries = if (p.folder != null) {
                byFolder[FolderPlaylists.key(p.folder)]?.trackIds.orEmpty().map { PlaylistEntries.Entry(it) }
            } else {
                dao.entries(p.id).map { it.toEntry() }
            }
            InboxPlaylist.Saved(
                p.id,
                p.createdAt,
                InboxPlaylist(
                    name = p.name,
                    kind = InboxPlaylist.kindOf(p.folder, p.youTubeListId, entries),
                    youTubePlaylistId = p.youTubeListId,
                    keptOut = p.keptOut,
                    joinFrom = p.joinFrom,
                    joinTo = p.joinTo,
                    songs = InboxPlaylist.songs(entries, byId, index, files),
                ),
                ready = entries.none { it.songId in unread },
            )
        }
    }

    /** What the companion is told about a file added by hand; null until its id is known. */
    private fun SongEntity.handAdded(): InboxPlaylist.HandAdded? {
        return InboxPlaylist.HandAdded(
            id = fileId?.ifEmpty { null } ?: return null,
            name = fileName,
            folder = folder.trim('/').removePrefix("Music/").ifEmpty { null },
            album = album,
            albumArtist = albumArtist,
            isrc = isrc,
            deezerId = deezerId,
            mbRecordingId = mbRecordingId,
            artist = artist,
            title = title,
        )
    }

    /**
     * Saves an imported playlist file (step 6c): a new playlist called [name], or, with [replaceId], new songs
     * for that playlist (its name and Keep out settings stay). A video already found for a song, or its "Not on
     * YouTube" mark, is kept ([PlaylistRules.keepFound]).
     * [keptOut]: a new playlist is kept out of Everything from the start (phase 7).
     * Returns the playlist's id, and how many of its songs still have to be looked for on YouTube.
     */
    suspend fun import(name: String, entries: List<PlaylistEntries.Entry>, replaceId: String?, keptOut: Boolean = false): Pair<String, Int> {
        val target = replaceId?.toLongOrNull()
        val id = target ?: dao.insert(PlaylistEntity(name = name, createdAt = System.currentTimeMillis(), keptOut = keptOut))
        val before = if (target != null) dao.entries(target) else emptyList()
        val rows = PlaylistRules.keepFound(entries.mapIndexed { i, entry -> PlaylistSongEntity.of(entry, id, i) }, before)
        dao.setEntries(id, rows)
        val stillToFind = rows.distinctBy { it.songId }.count {
            it.songId.startsWith(PlaylistEntries.FIND) && it.videoId == null && it.kind != PlaylistEntries.NOT_ON_YOUTUBE
        }
        return id.toString() to stillToFind
    }

    /** A video found on YouTube for a song to find ([findId] is its "find:…" id), in every playlist. */
    suspend fun saveFoundVideo(findId: String, videoId: String) = dao.setFoundVideo(findId, videoId)

    /** Searched for and not found: "Not on YouTube", never searched again (unless a video is chosen by hand). */
    suspend fun markNotOnYouTube(findId: String) = dao.setKind(findId, PlaylistEntries.NOT_ON_YOUTUBE)

    /**
     * "Choose video…": the video staff picked for one song of one playlist. [shownId] is the song as shown. The same
     * song in the song list gets it too when it had no video, or the one just replaced, so Everything plays it
     * ([PlaylistRules.alsoChosen]): the song list itself can't be opened to fix it there (decided 2026-12-24).
     */
    suspend fun chooseVideo(playlistId: String, shownId: String, videoId: String) {
        val key = playlistId.toLongOrNull() ?: return
        val savedId = savedIds(playlistId, listOf(shownId)).single()
        val song = dao.entries(key).find { it.songId == savedId } ?: return
        val songList = dao.allPlaylists().find { it.builtIn == PlaylistEntity.SONG_LIST }?.id
        dao.setChosenVideo(key, savedId, videoId)
        if (songList == null || songList == key) return
        PlaylistRules.alsoChosen(song, dao.entries(songList)).forEach { dao.setChosenVideo(songList, it, videoId) }
    }

    // ------------------------------------------------------------------ songs from a phone (phase 7)

    /** Those of [entries] that playlist [id] hasn't got yet. */
    suspend fun uploadedNotIn(id: String, entries: List<PlaylistEntries.Entry>): List<PlaylistEntries.Entry> {
        val key = id.toLongOrNull() ?: return entries
        return UploadPlaylist.notIn(dao.entries(key), find(id)?.trackIds.orEmpty(), entries)
    }

    /** Puts a phone's songs at the end of a playlist, without the ones it has. */
    suspend fun addUploaded(id: String, entries: List<PlaylistEntries.Entry>) {
        val key = id.toLongOrNull() ?: return
        dao.setEntries(key, dao.entries(key) + uploadedNotIn(id, entries).map { PlaylistSongEntity.of(it, key, 0) })
    }

    /** Carries on with an upload that was stopped (see [UploadPlaylist.resume]). */
    suspend fun resumeUpload(id: String, entries: List<PlaylistEntries.Entry>) {
        val key = id.toLongOrNull() ?: return
        dao.setEntries(key, UploadPlaylist.resume(dao.entries(key), find(id)?.trackIds.orEmpty(), entries))
    }

    /** The playlist still waiting for songs with these [marks] (the most of them), with its songs as saved. */
    suspend fun unfinishedUpload(marks: Set<String>): Pair<Playlist, List<PlaylistSongEntity>>? {
        val id = dao.arriving().filter { it.songId in marks }.groupingBy { it.playlistId }.eachCount().maxByOrNull { it.value }?.key ?: return null
        val playlist = find(id.toString()) ?: return null
        return playlist to dao.entries(id)
    }

    /** Songs that have come: from their marks to their ids on the tablet, in every playlist (a merged one too). */
    suspend fun uploadArrived(ids: Map<String, String>) = dao.setArrived(ids)

    suspend fun isWaitingForPhone(): Boolean = dao.arriving().isNotEmpty()

    /** Gives playlists the songs that had arrived without them noticing; how many. */
    suspend fun linkUnnoticed(): Int = withContext(Dispatchers.Default) {
        val found = UploadPlaylist.arrivedUnnoticed(dao.arriving(), db.songs().all().filter { it.missingSince == null }.map { it.toTrack() })
        dao.setArrived(found)
        found.size
    }

    /** Songs that won't come after all: these [marks], or every one [id] was waiting for. The rest stays as it is. */
    suspend fun forgetArriving(id: String, marks: Set<String>? = null) {
        val key = id.toLongOrNull() ?: return
        val rows = dao.entries(key)
        val kept = rows.filterNot { it.songId.startsWith(PlaylistEntries.UPLOAD) && (marks == null || it.songId in marks) }
        if (kept.size < rows.size) dao.setEntries(key, kept)
    }

    /** How many songs [id] has, and how many more are still to come; null if it's gone. */
    suspend fun uploadCounts(id: String): Pair<Int, Int>? {
        val key = id.toLongOrNull() ?: return null
        if (dao.playlist(key) == null) return null
        val (toCome, here) = dao.entries(key).partition { it.songId.startsWith(PlaylistEntries.UPLOAD) }
        return here.size to toCome.size
    }

    /** [playlists] with everything saved up to now: a playlist made a moment ago takes about a second to show there. */
    suspend fun upToDate(): List<Playlist> {
        val saved = dao.allPlaylists().filterNot { it.removed }.mapTo(HashSet()) { it.id.toString() to it.name }
        return withTimeoutOrNull(5_000) { playlists.first { now -> now.mapTo(HashSet()) { it.id to it.name } == saved } } ?: playlists.value
    }

    /** "Friday Mix", or "Friday Mix (2)" if that's taken. */
    fun freeName(name: String): String {
        val taken = playlists.value.mapTo(HashSet()) { it.name.lowercase() }
        if (name.lowercase() !in taken) return name
        return (2..999).map { "$name ($it)" }.first { it.lowercase() !in taken }
    }

    // ------------------------------------------------------------------ YouTube playlists (step 6d)

    /**
     * Saves an imported YouTube playlist: a new playlist called [name], or new songs for [replaceId] (Replace, or the
     * same YouTube playlist imported again). [seen] is every video YouTube listed, left-out ones included, so the
     * daily check only reports real changes. Videos found for songs, and "Not on YouTube" marks, are kept.
     */
    suspend fun importYouTube(name: String, listId: String, entries: List<PlaylistEntries.Entry>, seen: List<String>, replaceId: String?): String {
        val target = replaceId?.toLongOrNull()
        val id = target ?: dao.insert(PlaylistEntity(name = name, createdAt = System.currentTimeMillis()))
        val before = if (target != null) dao.entries(target) else emptyList()
        dao.setEntries(id, PlaylistRules.keepFound(entries.mapIndexed { i, entry -> PlaylistSongEntity.of(entry, id, i) }, before))
        dao.setYouTubeState(id, listId, seen.distinct().joinToString(","), null, null, System.currentTimeMillis(), gone = false)
        return id.toString()
    }

    /** The tablet's copy of YouTube playlist [listId], if it has one. */
    fun youTubeCopy(listId: String): Playlist? = playlists.value.find { it.youTubeListId == listId }

    /** Imported YouTube playlists (for the daily check). */
    suspend fun youTubePlaylists(): List<PlaylistEntity> = dao.allPlaylists().filter { !it.removed && it.youTubeListId != null }

    /**
     * The daily check's result for [p]: [now] is every video YouTube lists now, or null when the playlist is no
     * longer on YouTube. Only a real change is saved as waiting.
     */
    suspend fun saveYouTubeCheck(p: PlaylistEntity, now: List<String>?) {
        val listId = p.youTubeListId ?: return
        val seen = p.youTubeSeen.orEmpty()
        val at = System.currentTimeMillis()
        if (now == null) {
            dao.setYouTubeState(p.id, listId, seen, p.youTubeNew, p.youTubeRemoved, at, gone = true)
            return
        }
        val change = YouTubePlaylists.change(idList(seen), now)
        // Only songs the tablet's copy still has count as removed (not ones left out, or taken out on the tablet).
        val inCopy = dao.entries(p.id).mapNotNullTo(HashSet()) { YouTubePlaylists.sourceVideo(it) }
        dao.setYouTubeState(
            p.id, listId, seen,
            change.added.joinToString(",").ifEmpty { null },
            change.removed.filter { it in inCopy }.joinToString(",").ifEmpty { null },
            at, gone = false,
        )
    }

    /**
     * "Update from YouTube": songs new on YouTube ([added], converted from what YouTube lists [now]) go at the end,
     * songs whose video was removed there go; the tablet's order and its own edits stay.
     */
    suspend fun applyYouTubeUpdate(id: String, added: List<PlaylistEntries.Entry>, now: List<String>): Pair<Int, Int>? {
        val key = id.toLongOrNull() ?: return null
        val p = dao.playlist(key) ?: return null
        val listId = p.youTubeListId ?: return null
        val change = YouTubePlaylists.change(idList(p.youTubeSeen), now)
        val rows = dao.entries(key)
        val after = YouTubePlaylists.applyUpdate(rows, added.filter { it.videoId in change.added }, change.removed)
        dao.setEntries(key, after)
        dao.setYouTubeState(key, listId, now.distinct().joinToString(","), null, null, System.currentTimeMillis(), gone = false)
        val kept = rows.count { YouTubePlaylists.sourceVideo(it) !in change.removed }
        return (after.size - kept) to (rows.size - kept)
    }

    /**
     * A video of an imported YouTube playlist has gone (deleted, made private or blocked since): its songs become
     * songs to find, keeping their artist and title, so [io.github.greeeny101.musicplayer.playlists.SongFinder]
     * looks for another upload at their next turn. Returns how many songs changed.
     */
    suspend fun videoGone(videoId: String): Int {
        var changed = 0
        for (row in dao.youTubeEntriesWithVideo(videoId)) {
            if (row.title.isNullOrBlank()) continue
            dao.makeToFind(row.playlistId, row.position, PlaylistMatcher.findId(row.artist, row.title))
            changed++
        }
        return changed
    }

    private fun idList(text: String?): List<String> = text?.split(',')?.filter { it.isNotBlank() }.orEmpty()

    private fun find(id: String): Playlist? = playlists.value.find { it.id == id }

    /** The saved ids of songs as shown (a tablet copy of a saved video is shown under the tablet song's id). */
    private fun savedIds(id: String, shown: Collection<String>): List<String> {
        val map = find(id)?.savedIds.orEmpty()
        return shown.map { map[it] ?: it }
    }

    suspend fun rename(id: String, name: String) {
        id.toLongOrNull()?.let { dao.rename(it, name) }
    }

    suspend fun setKeptOut(id: String, keptOut: Boolean, joinFrom: Int?, joinTo: Int?) {
        id.toLongOrNull()?.let { dao.setKeptOut(it, keptOut, joinFrom.takeIf { keptOut }, joinTo.takeIf { keptOut }) }
    }

    /** A folder playlist is only marked, so its folder isn't made into a playlist again; the files stay. */
    /** What [delete] deleted, for [putBack]. */
    class Deleted internal constructor(internal val playlist: PlaylistEntity, internal val entries: List<PlaylistSongEntity>)

    suspend fun delete(id: String): Deleted? {
        val key = id.toLongOrNull() ?: return null
        val playlist = dao.allPlaylists().find { it.id == key } ?: return null
        val deleted = Deleted(playlist, dao.entries(key))
        if (playlist.folder != null) dao.markRemoved(key) else dao.delete(key)
        return deleted
    }

    /** Undoes [delete]; returns once the playlist is in [playlists] again (so it keeps its songs out straight away). */
    suspend fun putBack(deleted: Deleted) {
        val playlist = deleted.playlist
        when {
            playlist.folder != null -> dao.unmarkRemoved(playlist.id)
            dao.allPlaylists().any { it.id == playlist.id } -> return
            else -> dao.restore(playlist, deleted.entries)
        }
        upToDate()
    }

    companion object {
        const val SONG_LIST_NAME = "Song list"
        const val ADDED_NAME = "Added to Everything"
    }

    /** Songs deleted from the tablet leave every playlist. */
    suspend fun forgetSongs(songIds: Collection<String>) = dao.forgetSongs(songIds.toList())
}
