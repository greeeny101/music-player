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
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistRemove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.greeeny101.musicplayer.model.Decade
import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.formatDuration
import io.github.greeeny101.musicplayer.playlists.FolderPlaylists
import io.github.greeeny101.musicplayer.playlists.PlaylistRules
import io.github.greeeny101.musicplayer.ui.AppViewModel
import io.github.greeeny101.musicplayer.ui.components.DropdownButton
import io.github.greeeny101.musicplayer.ui.components.EmptyState
import io.github.greeeny101.musicplayer.ui.components.LockedLabel
import io.github.greeeny101.musicplayer.ui.components.PanelDialog
import io.github.greeeny101.musicplayer.ui.components.Panel
import io.github.greeeny101.musicplayer.ui.components.dragHandle
import io.github.greeeny101.musicplayer.ui.components.rememberReorderState

/**
 * One playlist, filling the Playlists screen (decided 2026-12-21): its songs in order, with Play, Shuffle and
 * Add songs. Songs can be dragged by ≡, ticked, played or queued, and taken out. A folder playlist's songs come
 * from its folder, so it can't be changed here.
 */
@Composable
fun PlaylistDetail(vm: AppViewModel, playlist: Playlist) {
    val colors = MaterialTheme.colorScheme
    val byId = remember(vm.library) { vm.library.associateBy { it.id } }
    val songs = remember(playlist.trackIds, byId) { playlist.trackIds.mapNotNull(byId::get) }
    val editable = !playlist.isFolder
    var selected by remember(playlist.id) { mutableStateOf(emptySet<String>()) }
    var showAdd by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(onClick = vm::closePlaylist) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to playlists") }
            Column(Modifier.weight(1f)) {
                Text(
                    playlist.name,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    playlistSubtitle(playlist),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // Ticked songs' buttons take the place of Play / Shuffle / Add, so the list doesn't move while ticking.
            if (selected.isNotEmpty()) {
                SelectionBar(
                    count = selected.size,
                    editable = editable,
                    onPlayNext = {
                        vm.queueTracks(songs.filter { it.id in selected }, next = true)
                        selected = emptySet()
                    },
                    onQueue = {
                        vm.queueTracks(songs.filter { it.id in selected }, next = false)
                        selected = emptySet()
                    },
                    onRemove = {
                        vm.removeFromPlaylist(playlist.id, selected)
                        selected = emptySet()
                    },
                    onClear = { selected = emptySet() },
                )
            } else {
                FilledTonalButton(onClick = { vm.playPlaylist(playlist.id, shuffle = false) }, enabled = songs.isNotEmpty()) {
                    LockedLabel(Icons.Filled.PlayArrow, "Play", locked = false)
                }
                OutlinedButton(onClick = { vm.playPlaylist(playlist.id, shuffle = true) }, enabled = songs.isNotEmpty()) {
                    LockedLabel(Icons.Filled.Shuffle, "Shuffle", locked = false)
                }
                if (editable) {
                    Button(onClick = { showAdd = true }) { LockedLabel(Icons.Filled.Add, "Add songs", locked = false) }
                }
            }
        }

        if (playlist.folder != null) {
            FolderNote(playlist.folder)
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
                    if (editable) {
                        "No songs yet. Tap Add songs, or tick songs in the Library and choose Add to playlist."
                    } else {
                        "No songs in this folder at the moment. Copy songs into it, then tap ⟳ in the Library."
                    },
                )
            } else {
                SongList(
                    vm = vm,
                    playlist = playlist,
                    songs = songs,
                    editable = editable,
                    selected = selected,
                    onToggle = { id -> selected = if (id in selected) selected - id else selected + id },
                    onToggleAll = { all -> selected = if (all) songs.mapTo(HashSet()) { it.id } else emptySet() },
                )
            }
        }
    }

    if (showAdd) {
        AddSongsDialog(vm, playlist, onDismiss = { showAdd = false })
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
private const val TITLE_WEIGHT = 3.3f
private const val ARTIST_WEIGHT = 2.4f
private const val YEAR_WEIGHT = 0.9f
private const val TIME_WEIGHT = 0.7f

@Composable
private fun SongList(
    vm: AppViewModel,
    playlist: Playlist,
    songs: List<Track>,
    editable: Boolean,
    selected: Set<String>,
    onToggle: (String) -> Unit,
    onToggleAll: (Boolean) -> Unit,
) {
    val listState = rememberLazyListState()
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

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (editable) Spacer(Modifier.width(48.dp))
            Checkbox(checked = selected.size == songs.size, onCheckedChange = onToggleAll)
            HeaderCell("#", Modifier.width(44.dp))
            HeaderCell("Title", Modifier.weight(TITLE_WEIGHT))
            HeaderCell("Artist", Modifier.weight(ARTIST_WEIGHT))
            HeaderCell("Year", Modifier.weight(YEAR_WEIGHT))
            HeaderCell("Time", Modifier.weight(TIME_WEIGHT))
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
                    if (editable) {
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
                    Cell("${index + 1}", Modifier.width(44.dp), muted = true)
                    Cell(song.title, Modifier.weight(TITLE_WEIGHT), bold = true)
                    Cell(song.artist, Modifier.weight(ARTIST_WEIGHT))
                    Cell(song.year?.toString() ?: song.decade.takeIf { it != Decade.UNKNOWN }?.label ?: "—", Modifier.weight(YEAR_WEIGHT))
                    Cell(formatDuration(song.durationSec), Modifier.weight(TIME_WEIGHT))
                    SongMenu(song, editable, vm, onRemove = { vm.removeFromPlaylist(playlist.id, setOf(song.id)) })
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun HeaderCell(text: String, modifier: Modifier) {
    Text(
        text,
        modifier = modifier.padding(end = 8.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
    )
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

@Composable
private fun SongMenu(song: Track, editable: Boolean, vm: AppViewModel, onRemove: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More for ${song.title}") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            MenuItem("Play now", Icons.Filled.PlayArrow) { open = false; vm.playNow(song) }
            MenuItem("Play next", Icons.Filled.SkipNext) { open = false; vm.playNext(song) }
            MenuItem("Add to queue", Icons.AutoMirrored.Filled.QueueMusic) { open = false; vm.addToQueue(song) }
            if (editable) MenuItem("Remove from playlist", Icons.Filled.PlaylistRemove) { open = false; onRemove() }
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
    val shown = remember(query, vm.library) {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        vm.library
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
