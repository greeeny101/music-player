package io.github.greeeny101.musicplayer.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.greeeny101.musicplayer.library.LibrarySort
import io.github.greeeny101.musicplayer.library.Genres
import io.github.greeeny101.musicplayer.model.Decade
import io.github.greeeny101.musicplayer.model.InfoChange
import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.formatDuration
import io.github.greeeny101.musicplayer.ui.AppViewModel
import io.github.greeeny101.musicplayer.ui.Screen
import io.github.greeeny101.musicplayer.ui.components.ArtworkTile
import io.github.greeeny101.musicplayer.ui.components.DropdownButton
import io.github.greeeny101.musicplayer.ui.components.EmptyState
import io.github.greeeny101.musicplayer.ui.components.LockedLabel
import io.github.greeeny101.musicplayer.ui.components.Panel
import io.github.greeeny101.musicplayer.ui.components.Tag
import io.github.greeeny101.musicplayer.ui.components.TextInputDialog
import java.time.Instant
import java.time.Year
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class LibraryTab(val label: String, val singular: String) {
    SONGS("Songs", "Song"),
    ALBUMS("Albums", "Album"),
    ARTISTS("Artists", "Artist"),
    GENRES("Genres", "Genre"),
    DECADES("Decades", "Decade"),
}

private data class LibraryFilter(val tab: LibraryTab, val value: String)

private fun groupKey(tab: LibraryTab, track: Track): String = when (tab) {
    LibraryTab.SONGS -> track.title
    LibraryTab.ALBUMS -> track.album ?: "Unknown album"
    LibraryTab.ARTISTS -> track.artist
    LibraryTab.GENRES -> track.effectiveGenre ?: "No genre"
    LibraryTab.DECADES -> if (track.decade == Decade.UNKNOWN) "No year" else track.decade.label
}

private fun matches(track: Track, query: String): Boolean =
    query.isBlank() || listOfNotNull(track.title, track.artist, track.album).any { it.contains(query.trim(), ignoreCase = true) }

/** "1977" when the year can be trusted, otherwise the decade ("80s"), or null if neither is known. */
private fun yearOrDecade(track: Track): String? = track.year?.toString() ?: track.decade.takeIf { it != Decade.UNKNOWN }?.label

/** Setting a genre by hand offers only the combiner's 18 (decided 2026-12-22). */
fun genreChoices(): List<String> = Genres.LIST

@Composable
fun LibraryScreen(vm: AppViewModel) {
    var tab by remember { mutableStateOf(LibraryTab.SONGS) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf<LibraryFilter?>(null) }
    var infoTarget by remember { mutableStateOf<Set<String>?>(null) }
    var playlistTarget by remember { mutableStateOf<Set<String>?>(null) }

    val sort = vm.librarySort
    val listed = vm.listedSongs
    val searched = remember(listed, query) { listed.filter { matches(it, query) } }
    val songs = remember(searched, filter, sort) {
        sort.sort(searched.filter { t -> filter?.let { groupKey(it.tab, t).equals(it.value, ignoreCase = true) } ?: true })
    }
    val missingCount = listed.count { it.needsInfo }
    val removedCount = vm.removedRows.size

    Column(
        Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LibraryTab.entries.forEach { t ->
                FilterChip(
                    selected = tab == t,
                    onClick = { tab = t },
                    label = { Text(t.label, style = MaterialTheme.typography.titleSmall) },
                    modifier = Modifier.height(44.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search library", maxLines = 1) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, contentDescription = "Clear search") }
                    }
                },
                singleLine = true,
                modifier = Modifier.width(270.dp),
            )
            // Songs copied over USB normally appear by themselves; this is for when they don't.
            if (vm.scanning) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp)) }
            } else {
                IconButton(onClick = vm::rescan) { Icon(Icons.Filled.Refresh, contentDescription = "Look for new songs") }
            }
            FilledTonalButton(onClick = { vm.open(Screen.FIX_INFO) }, modifier = Modifier.height(52.dp)) {
                Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Fix song info ($missingCount)", maxLines = 1)
            }
        }

        // Its own line, and only when there's something in it: the row above is full at the tablet's text size.
        if (filter != null || removedCount > 0) {
            Row(Modifier.height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                filter?.let { f ->
                    InputChip(
                        selected = true,
                        onClick = { filter = null },
                        label = { Text("${f.tab.singular}: ${f.value}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        trailingIcon = { Icon(Icons.Filled.Close, contentDescription = "Clear filter", modifier = Modifier.size(18.dp)) },
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                Spacer(Modifier.weight(0.01f))
                if (removedCount > 0) {
                    TextButton(onClick = { vm.open(Screen.REMOVED) }) {
                        LockedLabel(Icons.Filled.Block, "Removed for good ($removedCount)", locked = false)
                    }
                }
            }
        }

        Panel(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
            padding = 8.dp,
        ) {
            if (!vm.libraryLoaded) {
                EmptyState(Icons.Filled.LibraryMusic, "Loading your music…")
            } else if (vm.library.isEmpty()) {
                EmptyState(
                    Icons.Filled.LibraryMusic,
                    "No songs found on this tablet. Copy music into its Music folder, then tap the refresh button above.",
                )
            } else if (tab == LibraryTab.SONGS) {
                SongTable(
                    songs = songs,
                    vm = vm,
                    onEditInfo = { infoTarget = it },
                    onAddToPlaylist = { playlistTarget = it },
                )
            } else {
                GroupList(tab, searched) { value ->
                    filter = LibraryFilter(tab, value)
                    tab = LibraryTab.SONGS
                }
            }
        }

        if (vm.selection.isNotEmpty()) {
            SelectionBar(
                vm = vm,
                onEditInfo = { infoTarget = vm.selection },
                onAddToPlaylist = { playlistTarget = vm.selection },
            )
        }
    }

    infoTarget?.let { ids ->
        SetInfoDialog(
            title = if (ids.size == 1) "Set decade and genre" else "Set decade and genre for ${ids.size} songs",
            tracks = vm.library.filter { it.id in ids },
            genres = genreChoices(),
            onApply = { decade, genre ->
                vm.changeInfo(ids, decade, genre)
                vm.clearSelection()
                infoTarget = null
            },
            onDismiss = { infoTarget = null },
        )
    }
    playlistTarget?.let { ids ->
        ChoosePlaylistDialog(
            // A folder playlist's songs come from its folder, so songs can't be added to it here.
            playlists = vm.playlists.filterNot { it.readOnly },
            onChoose = {
                vm.addToPlaylist(ids, it.id)
                vm.clearSelection()
                playlistTarget = null
            },
            onCreate = { name ->
                vm.createPlaylist(name, ids.toList())
                vm.clearSelection()
                playlistTarget = null
            },
            onDismiss = { playlistTarget = null },
        )
    }
}

// ------------------------------------------------------------------ songs

@Composable
private fun SongTable(
    songs: List<Track>,
    vm: AppViewModel,
    onEditInfo: (Set<String>) -> Unit,
    onAddToPlaylist: (Set<String>) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val allSelected = songs.isNotEmpty() && songs.all { it.id in vm.selection }
            Checkbox(
                checked = allSelected,
                onCheckedChange = { if (it) vm.selectAll(songs.map { s -> s.id }) else vm.clearSelection() },
            )
            val sort = vm.librarySort
            SortHeaderCell(LibrarySort.Column.TITLE, TITLE_WEIGHT, sort, vm::tapSortHeading)
            SortHeaderCell(LibrarySort.Column.ARTIST, ARTIST_WEIGHT, sort, vm::tapSortHeading)
            SortHeaderCell(LibrarySort.Column.YEAR, YEAR_WEIGHT, sort, vm::tapSortHeading)
            SortHeaderCell(LibrarySort.Column.GENRE, GENRE_WEIGHT, sort, vm::tapSortHeading)
            SortHeaderCell(LibrarySort.Column.TIME, TIME_WEIGHT, sort, vm::tapSortHeading)
            SortHeaderCell(LibrarySort.Column.ADDED, ADDED_WEIGHT, sort, vm::tapSortHeading)
            Spacer(Modifier.width(48.dp))
        }
        HorizontalDivider()
        // A new sort starts at the top; otherwise the list would keep the song that was at the top in view.
        val listState = rememberLazyListState()
        val sort = vm.librarySort
        var shownSort by remember { mutableStateOf(sort) }
        if (sort != shownSort) {
            shownSort = sort
            listState.requestScrollToItem(0)
        }
        LazyColumn(Modifier.weight(1f), state = listState) {
            items(songs, key = { it.id }) { song ->
                SongRow(song, selected = song.id in vm.selection, vm = vm, onEditInfo = onEditInfo, onAddToPlaylist = onAddToPlaylist)
            }
        }
    }
}

// Column widths, shared by the headings and the rows. Added took Album's place, and every heading sorts (2026-12-21).
private const val TITLE_WEIGHT = 2.8f
private const val ARTIST_WEIGHT = 2.1f
private const val YEAR_WEIGHT = 0.7f
// Wide enough for the longest of the 18 genres, "New Wave & Synth-pop" (2026-12-22).
private const val GENRE_WEIGHT = 2.4f
private const val TIME_WEIGHT = 0.7f
private const val ADDED_WEIGHT = 1.0f

/** A heading that sorts the list: tap to sort by it, again to reverse; an arrow shows the sorted one. */
@Composable
private fun RowScope.SortHeaderCell(
    column: LibrarySort.Column,
    weight: Float,
    sort: LibrarySort,
    onTap: (LibrarySort.Column) -> Unit,
) {
    val sorted = sort.column == column
    val color = if (sorted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier
            .weight(weight)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClickLabel = "Sort by ${column.label}") { onTap(column) }
            .padding(end = 4.dp),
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

private val thisYear = Year.now().value
private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.UK)
private val monthYear = DateTimeFormatter.ofPattern("MMM yyyy", Locale.UK)

/** "12 Dec" this year, "Dec 2025" before; "—" when not known. */
private fun addedText(addedAt: Long): String {
    if (addedAt <= 0) return "—"
    val date = Instant.ofEpochMilli(addedAt).atZone(ZoneId.systemDefault()).toLocalDate()
    return (if (date.year == thisYear) dayMonth else monthYear).format(date)
}

@Composable
private fun RowScope.Cell(text: String, weight: Float, missing: Boolean = false) {
    Text(
        text,
        modifier = Modifier
            .weight(weight)
            .padding(end = 8.dp),
        style = MaterialTheme.typography.bodyLarge,
        color = if (missing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun SongRow(
    song: Track,
    selected: Boolean,
    vm: AppViewModel,
    onEditInfo: (Set<String>) -> Unit,
    onAddToPlaylist: (Set<String>) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clickable { vm.toggleSelected(song.id) }
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = selected, onCheckedChange = { vm.toggleSelected(song.id) })
        Row(
            Modifier
                .weight(TITLE_WEIGHT)
                .padding(end = 8.dp)
                .alpha(if (song.hidden) 0.5f else 1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                song.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (song.hidden) Tag("HIDDEN", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Cell(song.artist, ARTIST_WEIGHT)
        Cell(yearOrDecade(song) ?: "??", YEAR_WEIGHT, missing = song.decade == Decade.UNKNOWN)
        Cell(song.effectiveGenre ?: "??", GENRE_WEIGHT, missing = song.effectiveGenre == null)
        Cell(formatDuration(song.durationSec), TIME_WEIGHT)
        Cell(addedText(song.addedAt), ADDED_WEIGHT)
        SongMenu(song, vm, onEditInfo, onAddToPlaylist)
    }
}

@Composable
private fun SongMenu(
    song: Track,
    vm: AppViewModel,
    onEditInfo: (Set<String>) -> Unit,
    onAddToPlaylist: (Set<String>) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    Box {
        IconButton(
            onClick = {
                focus.clearFocus() // puts the search box's keyboard away, or the menu's last lines don't fit
                open = true
            },
        ) { Icon(Icons.Filled.MoreVert, contentDescription = "More for ${song.title}") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            MenuItem("Play now", Icons.Filled.PlayArrow) { open = false; vm.playNow(song) }
            MenuItem("Play next", Icons.Filled.SkipNext) { open = false; vm.playNext(song) }
            MenuItem("Add to queue", Icons.AutoMirrored.Filled.QueueMusic) { open = false; vm.addToQueue(song) }
            MenuItem("Add to playlist…", Icons.AutoMirrored.Filled.PlaylistAdd) { open = false; onAddToPlaylist(setOf(song.id)) }
            if (song.hidden) {
                MenuItem("Put back in the mix", Icons.Filled.Visibility) { open = false; vm.setHidden(setOf(song.id), false) }
            } else {
                MenuItem("Hide from mix", Icons.Filled.VisibilityOff) { open = false; vm.setHidden(setOf(song.id), true) }
            }
            MenuItem("Set decade / genre…", Icons.Filled.Edit) { open = false; onEditInfo(setOf(song.id)) }
            RemoveForGoodItem { open = false; vm.removeForGood(listOf(song)) }
        }
    }
}

@Composable
private fun MenuItem(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(text) }, leadingIcon = { Icon(icon, contentDescription = null) }, onClick = onClick)
}

/** "Remove for good", in red, at the end of a song's menu (also on Now Playing and in opened playlists). */
@Composable
fun RemoveForGoodItem(onClick: () -> Unit) {
    val red = MaterialTheme.colorScheme.error
    DropdownMenuItem(
        text = { Text("Remove for good") },
        leadingIcon = { Icon(Icons.Filled.Block, contentDescription = null) },
        onClick = onClick,
        colors = MenuDefaults.itemColors(textColor = red, leadingIconColor = red),
    )
}

@Composable
private fun SelectionBar(vm: AppViewModel, onEditInfo: () -> Unit, onAddToPlaylist: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val ids = vm.selection
    val buttonColors = ButtonDefaults.textButtonColors(contentColor = colors.onPrimaryContainer)
    fun chosen() = vm.library.filter { it.id in ids }
    Surface(shape = RoundedCornerShape(16.dp), color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
        // Two rows: playing the songs on top (what staff use most), changing them underneath.
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 2.dp, bottom = 2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "${ids.size} selected",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = {
                    vm.playNow(chosen())
                    vm.clearSelection()
                }, colors = buttonColors) { LockedLabel(Icons.Filled.PlayArrow, "Play now", locked = false) }
                TextButton(onClick = {
                    vm.queueTracks(chosen(), next = true)
                    vm.clearSelection()
                }, colors = buttonColors) { LockedLabel(Icons.Filled.SkipNext, "Play next", locked = false) }
                TextButton(onClick = {
                    vm.queueTracks(chosen(), next = false)
                    vm.clearSelection()
                }, colors = buttonColors) { LockedLabel(Icons.AutoMirrored.Filled.QueueMusic, "Add to queue", locked = false) }
                IconButton(onClick = vm::clearSelection) { Icon(Icons.Filled.Close, contentDescription = "Clear selection") }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onAddToPlaylist, colors = buttonColors) {
                    LockedLabel(Icons.AutoMirrored.Filled.PlaylistAdd, "Add to playlist", locked = false)
                }
                TextButton(onClick = {
                    vm.setHidden(ids, true)
                    vm.clearSelection()
                }, colors = buttonColors) { LockedLabel(Icons.Filled.VisibilityOff, "Hide from mix", locked = false) }
                TextButton(onClick = onEditInfo, colors = buttonColors) {
                    LockedLabel(Icons.Filled.Edit, "Set decade / genre", locked = false)
                }
                TextButton(onClick = { vm.removeForGood(chosen()) }, colors = buttonColors) {
                    LockedLabel(Icons.Filled.Block, "Remove for good", locked = false)
                }
                TextButton(onClick = { vm.deleteSongs(ids) }, colors = buttonColors) {
                    LockedLabel(Icons.Filled.Delete, "Delete", locked = !vm.isUnlocked)
                }
                // Lines the buttons up with the ones above, which end before the ✕.
                Spacer(Modifier.width(48.dp))
            }
        }
    }
}

// ------------------------------------------------------------------ albums, artists, genres, decades

@Composable
private fun GroupList(tab: LibraryTab, songs: List<Track>, onOpen: (String) -> Unit) {
    // "A-ha" and "A-Ha" are one group, named the way most of its songs spell it (found in the bar, 2026-12-21).
    val groups = songs.groupBy { groupKey(tab, it).lowercase() }.values.map { tracks ->
        tracks.groupingBy { groupKey(tab, it) }.eachCount().maxBy { it.value }.key to tracks
    }.let { list ->
        if (tab == LibraryTab.DECADES) {
            list.sortedBy { (name, _) -> Decade.entries.indexOfFirst { it.label == name }.let { i -> if (i < 0) 99 else i } }
        } else if (tab == LibraryTab.ARTISTS) {
            // The Killers under K, as in the song list (decided 2026-12-21).
            list.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { LibrarySort.artistSortName(it.first) })
        } else {
            list.sortedBy { it.first.lowercase() }
        }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(groups, key = { it.first }) { (name, tracks) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .clickable { onOpen(name) }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ArtworkTile(seed = name, modifier = Modifier.size(44.dp), artUri = tracks.first().uri, coverUrl = tracks.first().coverUrl)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (tab == LibraryTab.ALBUMS) {
                        Text(
                            tracks.map { it.artist }.distinct().joinToString(", "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Text(
                    if (tracks.size == 1) "1 song" else "${tracks.size} songs",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
            }
        }
    }
}

// ------------------------------------------------------------------ dialogs

@Composable
fun SetInfoDialog(
    title: String,
    tracks: List<Track>,
    genres: List<String>,
    onApply: (InfoChange<Decade>?, InfoChange<String>?) -> Unit,
    onDismiss: () -> Unit,
) {
    // Null: keep as is. InfoChange(null): back to what the app works out itself ("Automatic").
    var decade by remember { mutableStateOf<InfoChange<Decade>?>(null) }
    var genre by remember { mutableStateOf<InfoChange<String>?>(null) }
    fun <T : Any> label(change: InfoChange<T>?, name: (T) -> String) = when {
        change == null -> "Keep as is"
        change.value == null -> "Automatic"
        else -> name(change.value)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                SongsForReference(tracks)
                Text("Saved in the app only. Your music files aren't changed. Automatic undoes a decade or genre set here.")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Decade", modifier = Modifier.width(80.dp))
                    DropdownButton(
                        label(decade) { it.label },
                        listOf(InfoChange<Decade>(null)) + Decade.known.map { InfoChange(it) },
                        { label(it) { d -> d.label } },
                        { decade = it },
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Genre", modifier = Modifier.width(80.dp))
                    DropdownButton(
                        label(genre) { it },
                        listOf(InfoChange<String>(null)) + genres.map { InfoChange(it) },
                        { label(it) { g -> g } },
                        { genre = it },
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onApply(decade, genre) }, enabled = decade != null || genre != null) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** The songs being changed, with what they're set to now, so staff can check they picked the right ones. */
@Composable
private fun SongsForReference(tracks: List<Track>, max: Int = 4) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(12.dp), color = colors.surfaceContainerHighest, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            tracks.take(max).forEach { track ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ArtworkTile(seed = track.album ?: track.title, modifier = Modifier.size(40.dp), artUri = track.uri, coverUrl = track.coverUrl)
                    Column(Modifier.weight(1f)) {
                        Text(
                            track.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            listOfNotNull(track.artist, track.album).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val year = yearOrDecade(track)
                    val trackGenre = track.effectiveGenre
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = if (year == null) colors.error else colors.onSurface)) {
                                append(year ?: "No year")
                            }
                            append(" · ")
                            withStyle(SpanStyle(color = if (trackGenre == null) colors.error else colors.onSurface)) {
                                append(trackGenre ?: "No genre")
                            }
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                    )
                }
            }
            if (tracks.size > max) {
                Text(
                    "and ${tracks.size - max} more",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

/** Pick a playlist for the chosen songs, or make a new one with them in it. */
@Composable
private fun ChoosePlaylistDialog(
    playlists: List<Playlist>,
    onChoose: (Playlist) -> Unit,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var naming by remember { mutableStateOf(false) }
    if (naming) {
        TextInputDialog(
            title = "New playlist",
            label = "Name",
            confirm = "Create",
            onConfirm = onCreate,
            onDismiss = { naming = false },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to playlist") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                TextButton(onClick = { naming = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("New playlist…", modifier = Modifier.weight(1f), maxLines = 1)
                }
                if (playlists.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 4.dp))
                playlists.forEach { playlist ->
                    TextButton(onClick = { onChoose(playlist) }, modifier = Modifier.fillMaxWidth()) {
                        Text(playlist.name, modifier = Modifier.fillMaxWidth(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
