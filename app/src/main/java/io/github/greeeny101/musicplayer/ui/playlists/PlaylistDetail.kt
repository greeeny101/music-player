package io.github.greeeny101.musicplayer.ui.playlists

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistRemove
import androidx.compose.material.icons.filled.QuestionMark
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.TabletAndroid
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.greeeny101.musicplayer.companion.InboxPlaylist
import io.github.greeeny101.musicplayer.model.Decade
import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.formatDuration
import io.github.greeeny101.musicplayer.model.formatWhen
import io.github.greeeny101.musicplayer.playlists.FolderPlaylists
import io.github.greeeny101.musicplayer.playlists.PlaylistRules
import io.github.greeeny101.musicplayer.playlists.PlaylistSort
import io.github.greeeny101.musicplayer.ui.AppViewModel
import io.github.greeeny101.musicplayer.ui.Screen
import io.github.greeeny101.musicplayer.upload.Uploads
import io.github.greeeny101.musicplayer.ui.components.DropdownButton
import io.github.greeeny101.musicplayer.ui.components.EmptyState
import io.github.greeeny101.musicplayer.ui.components.LockedLabel
import io.github.greeeny101.musicplayer.ui.components.PanelDialog
import io.github.greeeny101.musicplayer.ui.components.Tag
import io.github.greeeny101.musicplayer.ui.components.Panel
import io.github.greeeny101.musicplayer.ui.components.dragHandle
import io.github.greeeny101.musicplayer.ui.components.rememberReorderState
import io.github.greeeny101.musicplayer.ui.fixinfo.rememberNow
import io.github.greeeny101.musicplayer.ui.library.RemoveForGoodItem

/**
 * One playlist, filling the Playlists screen (decided 2026-12-21): its songs in order, with Play, Shuffle and
 * Add songs. Songs can be dragged by ≡, ticked, played or queued, and taken out. A folder playlist's songs come
 * from its folder, so they can't be changed here. The song list isn't opened here: it only feeds Everything.
 * Songs not on the tablet play from YouTube (the "Source" column's icons). Songs removed for good stay in their
 * places, greyed with ⊘, and never play. Long playlists get a search box.
 */
@Composable
fun PlaylistDetail(vm: AppViewModel, playlist: Playlist) {
    val colors = MaterialTheme.colorScheme
    val byId = remember(vm.library) { vm.library.associateBy { it.id } }
    val songs = remember(playlist, byId) { playlist.trackIds.mapNotNull { playlist.track(it, byId) } }
    val editable = !playlist.readOnly
    val upload = vm.upload?.takeIf { it.playlistId == playlist.id }
    var selected by remember(playlist.id) { mutableStateOf(emptySet<String>()) }
    var showAdd by remember { mutableStateOf(false) }
    var query by remember(playlist.id) { mutableStateOf("") }
    // Sorting only changes the view; each playlist opens in its own order (decided 2026-12-21).
    var sort by remember(playlist.id) { mutableStateOf(PlaylistSort()) }
    val shown = remember(songs, query, sort, playlist, vm.removedRows) {
        sort.sort(filterSongs(songs, query)) { fromRank(it, playlist, removed = vm.isRemoved(it)) }
    }

    // Why a Private playlist can't be checked now: the owner has to sign in to Google (step 6e).
    val cannotRead = playlist.youTubeListId?.let(vm.googleAccount::cannotRead)
    val youTubeProblem = playlist.fromYouTube && (cannotRead != null || playlist.youTubeGone)

    Column(
        Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(onClick = vm::closePlaylist) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to playlists") }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        playlist.name,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    KeptOutTag(playlist)
                }
                Text(
                    playlistSubtitle(playlist, upload),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                vm.playlistsSentAt[playlist.id]?.let { SentNote(playlist, byId, it) }
            }
            // Ticked songs' buttons take the place of Play / Shuffle / Add, so the list doesn't move while ticking.
            if (selected.isNotEmpty()) {
                SelectionBar(
                    count = selected.size,
                    editable = editable,
                    // Like the Library: the first ticked song (in the order shown) plays now, the rest follow it.
                    onPlayNow = {
                        vm.playNow(shown.filter { it.id in selected && it.id !in playlist.notOnYouTube })
                        selected = emptySet()
                    },
                    onPlayNext = {
                        vm.queueTracks(songs.filter { it.id in selected && it.id !in playlist.notOnYouTube }, next = true)
                        selected = emptySet()
                    },
                    onQueue = {
                        vm.queueTracks(songs.filter { it.id in selected && it.id !in playlist.notOnYouTube }, next = false)
                        selected = emptySet()
                    },
                    onRemove = {
                        vm.removeFromPlaylist(playlist.id, selected)
                        selected = emptySet()
                    },
                    onClear = { selected = emptySet() },
                )
            } else {
                if (playlist.fromYouTube && !youTubeProblem) {
                    YouTubeButton(playlist, updating = playlist.id in vm.updatingFromYouTube, onUpdate = { vm.updateFromYouTube(playlist.id) })
                }
                FilledTonalButton(onClick = { vm.playPlaylist(playlist.id, shuffle = false) }, enabled = songs.isNotEmpty()) {
                    LockedLabel(Icons.Filled.PlayArrow, "Play", locked = false)
                }
                OutlinedButton(onClick = { vm.playPlaylist(playlist.id, shuffle = true) }, enabled = songs.isNotEmpty()) {
                    LockedLabel(Icons.Filled.Shuffle, "Shuffle", locked = false)
                }
                if (playlist.takesSongs) {
                    Button(onClick = { showAdd = true }) { LockedLabel(Icons.Filled.Add, "Add songs", locked = false) }
                }
            }
        }

        if (playlist.folder != null) {
            FolderNote(playlist.folder)
        }
        if (upload != null || playlist.arriving > 0) {
            UploadNote(playlist, upload, onStopWaiting = { vm.stopWaitingForPhone(playlist.id) })
        }
        if (youTubeProblem) {
            YouTubeNote(
                playlist,
                updating = playlist.id in vm.updatingFromYouTube,
                cannotRead = cannotRead,
                onUpdate = { vm.updateFromYouTube(playlist.id) },
                onSettings = { vm.open(Screen.SETTINGS) },
            )
        }
        if (songs.size > SEARCH_FROM) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search this playlist", maxLines = 1) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, contentDescription = "Clear search") }
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Panel(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
            padding = 8.dp,
        ) {
            if (songs.isEmpty()) {
                EmptyState(
                    Icons.Filled.LibraryMusic,
                    if (upload != null || playlist.arriving > 0) {
                        "No songs here yet: they're still to come from the phone."
                    } else if (playlist.isAdded) {
                        "No songs here now. While a YouTube song plays, tap ⋮ beside its name, then Add to… and Everything."
                    } else if (editable) {
                        "No songs yet. Tap Add songs, or tick songs in the Library and choose Add to playlist."
                    } else {
                        "No songs in this folder at the moment. Copy songs into it, then tap ⟳ in the Library."
                    },
                )
            } else if (shown.isEmpty()) {
                EmptyState(Icons.Filled.Search, "No songs in this playlist match \"${query.trim()}\".")
            } else {
                SongList(
                    vm = vm,
                    playlist = playlist,
                    songs = shown,
                    allSongs = songs,
                    editable = editable,
                    // Dragging a song among search results, or in another order, would move it somewhere unexpected.
                    canDrag = editable && query.isBlank() && sort.inPlaylistOrder,
                    sort = sort,
                    onSort = { sort = sort.tap(it) },
                    selected = selected,
                    onToggle = { id -> selected = if (id in selected) selected - id else selected + id },
                    onToggleAll = { all -> selected = if (all) selected + shown.map { it.id } else selected - shown.mapTo(HashSet()) { it.id } },
                )
            }
        }
    }

    if (showAdd) {
        AddSongsDialog(vm, playlist, onDismiss = { showAdd = false })
    }
    vm.chooseVideo?.takeIf { it.playlistId == playlist.id }?.let { ChooseVideoDialog(vm, it) }
}

/** Show the search box for playlists longer than this. */
private const val SEARCH_FROM = 30

/** Songs whose title or artist has every word typed. */
private fun filterSongs(songs: List<Track>, query: String): List<Track> {
    val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return songs
    return songs.filter { song -> words.all { w -> song.title.lowercase().contains(w) || song.artist.lowercase().contains(w) } }
}

/** "↑ Sent to the song list 22 Dec · 30 of 40 songs now in it": the companion adds its songs to the list (step 9d). */
@Composable
private fun SentNote(playlist: Playlist, library: Map<String, Track>, sentAt: Long) {
    val (inList, all) = remember(playlist, library) { InboxPlaylist.inSongList(playlist, library) }
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(Icons.Filled.ArrowUpward, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(16.dp))
        Text(
            "Sent to the song list ${formatWhen(sentAt, rememberNow())} · $inList of ${if (all == 1) "1 song" else "$all songs"} now in it",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            maxLines = 2, // the buttons beside it can leave it short of room
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Update when a change is waiting on YouTube, or Check now (step 6d). */
@Composable
private fun YouTubeButton(playlist: Playlist, updating: Boolean, onUpdate: () -> Unit) {
    when {
        playlist.youTubeChanged -> YouTubeUpdateButton(playlist, updating, onUpdate)
        updating -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        else -> TextButton(onClick = onUpdate) { Text("Check now", maxLines = 1) }
    }
}

/**
 * Only when a YouTube playlist needs attention: it can't be checked ([cannotRead]), or it's gone from YouTube. Otherwise
 * the line under its name says enough (the user, 2026-12-28).
 */
@Composable
private fun YouTubeNote(
    playlist: Playlist,
    updating: Boolean,
    cannotRead: String?,
    onUpdate: () -> Unit,
    onSettings: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(12.dp), color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 4.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.OndemandVideo, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                if (cannotRead != null) {
                    "A copy of a YouTube playlist, last checked ${checkedText(playlist.youTubeCheckedAt)}. $cannotRead."
                } else {
                    "This playlist is no longer on YouTube (deleted, or made Private there). The tablet's copy stays."
                },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(10.dp))
            when {
                cannotRead != null -> TextButton(onClick = onSettings) { Text("Settings", maxLines = 1) }
                playlist.youTubeChanged -> YouTubeUpdateButton(playlist, updating, onUpdate)
                updating -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else -> TextButton(onClick = onUpdate) { Text("Try again", maxLines = 1) }
            }
        }
    }
}

/** Songs of this playlist are arriving from a phone, or the phone stopped before sending them all (phase 7). */
@Composable
private fun UploadNote(playlist: Playlist, upload: Uploads.Status?, onStopWaiting: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(12.dp), color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 4.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.PhoneAndroid, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            if (upload != null) {
                Text("A phone is sending songs: ${upload.sent} of ${upload.of} so far.", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.width(16.dp))
                UploadBar(upload, Modifier.weight(1f), trackColor = colors.onSecondaryContainer.copy(alpha = 0.25f))
            } else {
                Text(
                    (if (playlist.arriving == 1) "1 song wasn't" else "${playlist.arriving} songs weren't") +
                        " sent from the phone. To send the rest, pick the same folder or songs again on the phone page.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(10.dp))
                TextButton(onClick = onStopWaiting) { Text("Leave them out", maxLines = 1) }
            }
        }
    }
}

/** "today", "yesterday", "on 3 Dec". */
private fun checkedText(at: Long?): String {
    if (at == null) return "never"
    val day = java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
    val today = java.time.LocalDate.now()
    return when (day) {
        today -> "today"
        today.minusDays(1) -> "yesterday"
        else -> "on " + day.format(java.time.format.DateTimeFormatter.ofPattern("d MMM"))
    }
}

@Composable
private fun FolderNote(folder: String) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(12.dp), color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                "These songs come from the folder ${FolderPlaylists.TOP}/$folder. Copy songs into it to add them.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

// Column widths, shared by the headings and the rows.
private const val TITLE_WEIGHT = 2.5f
private const val ARTIST_WEIGHT = 1.75f
private const val YEAR_WEIGHT = 0.7f
private const val GENRE_WEIGHT = 2.65f
private const val TIME_WEIGHT = 0.75f
// "Source" is an icon, so it has a fixed width: room for its heading and the sort arrow at the tablet's text size.
// The heading and icons are centred, which also keeps a long genre clear of the icon.
private val SOURCE_WIDTH = 100.dp

@Composable
private fun SongList(
    vm: AppViewModel,
    playlist: Playlist,
    songs: List<Track>,
    allSongs: List<Track>,
    editable: Boolean,
    canDrag: Boolean,
    sort: PlaylistSort,
    onSort: (PlaylistSort.Column) -> Unit,
    selected: Set<String>,
    onToggle: (String) -> Unit,
    onToggleAll: (Boolean) -> Unit,
) {
    val listState = rememberLazyListState()
    // A new sort starts at the top, as in the Library.
    var shownSort by remember { mutableStateOf(sort) }
    if (sort != shownSort) {
        shownSort = sort
        listState.requestScrollToItem(0)
    }
    // While a song is dragged by its handle, the list shown is this copy; the playlist is saved once, when the
    // finger lifts (the same as Up Next).
    val reorder = rememberReorderState(listState)
    var dragOrder by remember { mutableStateOf<List<Track>?>(null) }
    LaunchedEffect(songs) { if (reorder.draggingKey == null) dragOrder = null }
    reorder.onMove = { from, to -> dragOrder = PlaylistRules.move(dragOrder ?: songs, from, to) }
    reorder.onDrop = { _, from, to ->
        val order = dragOrder
        if (from == to || order == null) dragOrder = null else vm.reorderPlaylist(playlist.id, order.map { it.id })
    }
    val shown = dragOrder ?: songs
    // The number shown is the song's place in the whole playlist, also while searching.
    val place = remember(allSongs, songs) {
        if (songs === allSongs) null else allSongs.withIndex().associate { (i, song) -> song.id to i + 1 }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (canDrag) Spacer(Modifier.width(48.dp))
            Checkbox(checked = songs.all { it.id in selected }, onCheckedChange = onToggleAll)
            SortHeaderCell(PlaylistSort.Column.PLACE, Modifier.width(56.dp), sort, onSort)
            SortHeaderCell(PlaylistSort.Column.TITLE, Modifier.weight(TITLE_WEIGHT), sort, onSort)
            SortHeaderCell(PlaylistSort.Column.ARTIST, Modifier.weight(ARTIST_WEIGHT), sort, onSort)
            SortHeaderCell(PlaylistSort.Column.YEAR, Modifier.weight(YEAR_WEIGHT), sort, onSort)
            SortHeaderCell(PlaylistSort.Column.GENRE, Modifier.weight(GENRE_WEIGHT), sort, onSort)
            SortHeaderCell(PlaylistSort.Column.FROM, Modifier.width(SOURCE_WIDTH), sort, onSort, centred = true)
            SortHeaderCell(PlaylistSort.Column.TIME, Modifier.weight(TIME_WEIGHT), sort, onSort)
            Spacer(Modifier.width(48.dp))
        }
        HorizontalDivider()
        LazyColumn(Modifier.weight(1f), state = listState) {
            itemsIndexed(shown, key = { _, song -> song.id }) { index, song ->
                val dragging = reorder.isDragging(song.id)
                Row(
                    (if (dragging) {
                        Modifier
                            .zIndex(1f)
                            .graphicsLayer { translationY = reorder.draggingOffset }
                            .shadow(8.dp, RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(10.dp))
                    } else {
                        Modifier.animateItem()
                    })
                        .fillMaxWidth()
                        .height(52.dp)
                        .clickable(onClickLabel = "Tick ${song.title}") { onToggle(song.id) }
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (canDrag) {
                        Box(
                            Modifier
                                .size(48.dp)
                                .dragHandle(reorder, song.id),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Filled.DragHandle,
                                contentDescription = "Drag ${song.title} to move it",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Checkbox(checked = song.id in selected, onCheckedChange = { onToggle(song.id) })
                    Cell("${place?.get(song.id) ?: (index + 1)}", Modifier.width(56.dp), muted = true)
                    val removed = vm.isRemoved(song)
                    val faded = if (removed) Modifier.alpha(0.5f) else Modifier
                    Cell(song.title, Modifier.weight(TITLE_WEIGHT).then(faded), bold = true)
                    Cell(song.artist, Modifier.weight(ARTIST_WEIGHT).then(faded))
                    Cell(
                        song.year?.toString() ?: song.decade.takeIf { it != Decade.UNKNOWN }?.label ?: "—",
                        Modifier.weight(YEAR_WEIGHT).then(faded),
                    )
                    Cell(song.effectiveGenre ?: "—", Modifier.weight(GENRE_WEIGHT).then(faded), muted = song.effectiveGenre == null)
                    SourceCell(song, playlist, removed, Modifier.width(SOURCE_WIDTH))
                    Cell(if (song.durationSec > 0) formatDuration(song.durationSec) else "—", Modifier.weight(TIME_WEIGHT).then(faded))
                    SongMenu(
                        song = song,
                        editable = editable,
                        playable = song.id !in playlist.notOnYouTube,
                        removed = removed,
                        vm = vm,
                        onChooseVideo = { vm.openChooseVideo(playlist.id, song) },
                        onRemove = { vm.removeFromPlaylist(playlist.id, setOf(song.id)) },
                    )
                }
                HorizontalDivider()
            }
        }
    }
}

/** A heading that sorts the list, like the Library's: tap to sort by it, again to reverse; an arrow shows which. */
@Composable
private fun SortHeaderCell(
    column: PlaylistSort.Column,
    modifier: Modifier,
    sort: PlaylistSort,
    onTap: (PlaylistSort.Column) -> Unit,
    centred: Boolean = false,
) {
    val sorted = sort.column == column
    val color = if (sorted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClickLabel = if (column == PlaylistSort.Column.PLACE) "Show in playlist order" else "Sort by ${column.label}") { onTap(column) }
            .padding(end = if (centred) 0.dp else 4.dp),
        horizontalArrangement = if (centred) Arrangement.Center else Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            column.label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (sorted) FontWeight.Bold else null,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Clip,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (sorted) {
            Icon(
                if (sort.descending) Icons.Filled.ArrowDownward else Icons.Filled.ArrowUpward,
                contentDescription = if (sort.descending) "reversed" else null,
                tint = color,
                modifier = Modifier.padding(start = 2.dp).size(18.dp),
            )
        }
    }
}

/** The "Source" order when sorting by it: Tablet, YouTube, Not found yet, Not on YouTube, Removed for good. */
private fun fromRank(song: Track, playlist: Playlist, removed: Boolean): Int = when {
    removed -> 4
    !song.isYouTube -> 0
    song.id in playlist.notOnYouTube -> 3
    song.toFind -> 2
    else -> 1
}

@Composable
private fun Cell(text: String, modifier: Modifier, bold: Boolean = false, muted: Boolean = false) {
    Text(
        text,
        modifier = modifier.padding(end = 8.dp),
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = if (bold) FontWeight.Medium else null,
        color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * Where a song plays from, as an icon (2026-12-22; it was a word, "Plays from"): a small tablet for the tablet's own copy, the
 * red YT tag (as in Up Next) for YouTube, a web search for a song still to be looked for at its turn (step 6c)
 * and "?" for one that isn't on YouTube. ⊘ is a song removed for good, which never plays. The words stay for
 * screen readers.
 */
@Composable
private fun SourceCell(song: Track, playlist: Playlist, removed: Boolean, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(modifier, contentAlignment = Alignment.Center) {
        when {
            removed -> SourceIcon(Icons.Filled.Block, "Removed for good: never plays", colors.error)
            !song.isYouTube -> SourceIcon(Icons.Filled.TabletAndroid, "Plays from the tablet", colors.onSurfaceVariant)
            song.id in playlist.notOnYouTube -> SourceIcon(Icons.Filled.QuestionMark, "Not on YouTube", colors.onSurfaceVariant)
            song.toFind -> SourceIcon(Icons.Filled.TravelExplore, "Not found yet: looked for on YouTube at its turn", colors.onSurfaceVariant)
            else -> Tag("YT", colors.tertiary, colors.onTertiary, Modifier.semantics { contentDescription = "Plays from YouTube" })
        }
    }
}

@Composable
private fun SourceIcon(icon: ImageVector, description: String, tint: androidx.compose.ui.graphics.Color) {
    Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(24.dp))
}

@Composable
private fun SongMenu(
    song: Track,
    editable: Boolean,
    playable: Boolean,
    removed: Boolean,
    vm: AppViewModel,
    onChooseVideo: () -> Unit,
    onRemove: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    Box {
        IconButton(
            onClick = {
                focus.clearFocus() // as in the Library: the keyboard would leave the menu too little room
                open = true
            },
        ) { Icon(Icons.Filled.MoreVert, contentDescription = "More for ${song.title}") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (playable) {
                MenuItem("Play now", Icons.Filled.PlayArrow) { open = false; vm.playNow(song) }
                MenuItem("Play next", Icons.Filled.SkipNext) { open = false; vm.playNext(song) }
                MenuItem("Add to queue", Icons.AutoMirrored.Filled.QueueMusic) { open = false; vm.addToQueue(song) }
            }
            // Songs not on the tablet: pick their video from YouTube's results (1 search).
            if (editable && song.isYouTube) MenuItem("Choose video…", Icons.Filled.VideoLibrary) { open = false; onChooseVideo() }
            if (editable) MenuItem("Remove from playlist", Icons.Filled.PlaylistRemove) { open = false; onRemove() }
            if (removed) {
                MenuItem("Put back", Icons.Filled.Restore) { open = false; vm.putBack(song) }
            } else {
                RemoveForGoodItem { open = false; vm.removeForGood(listOf(song)) }
            }
        }
    }
}

@Composable
private fun MenuItem(text: String, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(text) }, leadingIcon = { Icon(icon, contentDescription = null) }, onClick = onClick)
}

@Composable
private fun SelectionBar(
    count: Int,
    editable: Boolean,
    onPlayNow: () -> Unit,
    onPlayNext: () -> Unit,
    onQueue: () -> Unit,
    onRemove: () -> Unit,
    onClear: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val buttonColors = ButtonDefaults.textButtonColors(contentColor = colors.onPrimaryContainer)
    Surface(shape = RoundedCornerShape(16.dp), color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
        Row(
            Modifier.padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("$count selected", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1)
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = onPlayNow, colors = buttonColors) { LockedLabel(Icons.Filled.PlayArrow, "Play now", locked = false) }
            TextButton(onClick = onPlayNext, colors = buttonColors) { LockedLabel(Icons.Filled.SkipNext, "Play next", locked = false) }
            TextButton(onClick = onQueue, colors = buttonColors) { LockedLabel(Icons.AutoMirrored.Filled.QueueMusic, "Add to queue", locked = false) }
            if (editable) {
                TextButton(onClick = onRemove, colors = buttonColors) { LockedLabel(Icons.Filled.PlaylistRemove, "Remove", locked = false) }
            }
            IconButton(onClick = onClear) { Icon(Icons.Filled.Close, contentDescription = "Clear selection") }
        }
    }
}

// ------------------------------------------------------------------------------------------------ add songs

/** Tick tablet songs to add to the end of a playlist; songs already in it are shown ticked. */
@Composable
private fun AddSongsDialog(vm: AppViewModel, playlist: Playlist, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf(emptyList<String>()) }
    val already = remember(playlist.trackIds) { playlist.trackIds.toSet() }
    val listed = vm.listedSongs
    val shown = remember(query, listed) {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        listed
            .filter { song -> words.all { w -> song.title.lowercase().contains(w) || song.artist.lowercase().contains(w) } }
            .sortedBy { it.title.lowercase() }
    }

    PanelDialog(title = "Add songs to \"${playlist.name}\"", icon = Icons.Filled.Add, onDismiss = onDismiss, width = 820.dp) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search by title or artist", maxLines = 1) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        // A fixed height, because the dialog itself scrolls.
        Box(Modifier.height(300.dp)) {
            if (shown.isEmpty()) {
                EmptyState(Icons.Filled.Search, "No songs on this tablet match \"${query.trim()}\".")
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(shown, key = { it.id }) { song ->
                        val isIn = song.id in already
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .toggleable(
                                    value = isIn || song.id in picked,
                                    enabled = !isIn,
                                    role = Role.Checkbox,
                                ) { on -> picked = if (on) picked + song.id else picked - song.id },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = isIn || song.id in picked, onCheckedChange = null, enabled = !isIn)
                            Spacer(Modifier.width(12.dp))
                            Text(
                                song.title,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                if (isIn) "Already in" else song.artist,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(0.7f)
                                    .padding(start = 12.dp),
                            )
                        }
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Added songs go at the end.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) { Text("Cancel") }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = {
                    vm.addToPlaylist(picked, playlist.id)
                    onDismiss()
                },
                enabled = picked.isNotEmpty(),
            ) {
                Text(
                    when (picked.size) {
                        0 -> "Add songs"
                        1 -> "Add 1 song"
                        else -> "Add ${picked.size} songs"
                    },
                )
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------ keep out

/**
 * "Keep out of Everything" (owner PIN, asked before this opens), with optional dates when the playlist joins
 * Everything, e.g. Christmas in December.
 */
@Composable
fun KeepOutDialog(vm: AppViewModel, playlist: Playlist, onDismiss: () -> Unit) {
    var keptOut by remember { mutableStateOf(true) }
    var withDates by remember { mutableStateOf(playlist.joinFrom != null && playlist.joinTo != null) }
    var from by remember { mutableIntStateOf(playlist.joinFrom ?: 1201) }
    var to by remember { mutableIntStateOf(playlist.joinTo ?: 1231) }
    val colors = MaterialTheme.colorScheme

    PanelDialog(title = playlist.name, icon = Icons.Filled.Block, onDismiss = onDismiss, width = 640.dp) {
        CheckLine(
            checked = keptOut,
            onChange = { keptOut = it },
            title = "Keep out of Everything",
            detail = "Its songs only play when \"${playlist.name}\" is chosen, or when someone requests them, " +
                "even if they're in other playlists too.",
        )
        CheckLine(
            checked = withDates && keptOut,
            onChange = { withDates = it },
            enabled = keptOut,
            title = "Join Everything on some dates",
            detail = "For example Christmas songs in December. The dates come round every year.",
        )
        if (keptOut && withDates) {
            Row(
                Modifier.padding(start = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("From", style = MaterialTheme.typography.bodyLarge)
                DayPicker(from) { from = it }
                Text("to", style = MaterialTheme.typography.bodyLarge)
                DayPicker(to) { to = it }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDismiss) { Text("Cancel") }
            Spacer(Modifier.width(8.dp))
            Button(onClick = {
                vm.setKeptOut(playlist.id, keptOut, from.takeIf { withDates }, to.takeIf { withDates })
                onDismiss()
            }) { Text("Save") }
        }
        if (!keptOut && playlist.keptOut) {
            Text("Saving puts its songs back in Everything.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun CheckLine(checked: Boolean, onChange: (Boolean) -> Unit, title: String, detail: String, enabled: Boolean = true) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.Top,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled, modifier = Modifier.padding(12.dp))
        Column(Modifier.padding(top = 10.dp)) {
            val alpha = if (enabled) 1f else 0.5f
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.graphicsLayer { this.alpha = alpha })
            Text(
                detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.graphicsLayer { this.alpha = alpha },
            )
        }
    }
}

/** A day of the year (month × 100 + day) as a day and a month drop-down. */
@Composable
private fun DayPicker(value: Int, onChange: (Int) -> Unit) {
    val month = value / 100
    val day = value % 100
    DropdownButton(
        label = "$day",
        options = (1..PlaylistRules.daysIn(month)).toList(),
        optionLabel = { "$it" },
        onSelect = { onChange(month * 100 + it) },
    )
    DropdownButton(
        label = PlaylistRules.MONTHS[month - 1],
        options = (1..12).toList(),
        optionLabel = { PlaylistRules.MONTHS[it - 1] },
        onSelect = { m -> onChange(m * 100 + day.coerceAtMost(PlaylistRules.daysIn(m))) },
    )
}
