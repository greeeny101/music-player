package io.github.greeeny101.musicplayer.ui.playlists

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Merge
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.playlists.PlaylistRules
import java.time.LocalDate
import io.github.greeeny101.musicplayer.ui.AppViewModel
import io.github.greeeny101.musicplayer.ui.components.ArtworkTile
import io.github.greeeny101.musicplayer.ui.components.LockedLabel
import io.github.greeeny101.musicplayer.ui.components.TestVersionNote
import io.github.greeeny101.musicplayer.ui.components.Panel
import io.github.greeeny101.musicplayer.ui.components.Tag
import io.github.greeeny101.musicplayer.ui.components.TextInputDialog
import io.github.greeeny101.musicplayer.ui.transfer.TransferDialog

@Composable
fun PlaylistsScreen(vm: AppViewModel) {
    var showNew by remember { mutableStateOf(false) }
    var showYouTubeImport by remember { mutableStateOf(false) }
    var showTransfer by remember { mutableStateOf(false) }
    var transferPlaylistId by remember { mutableStateOf<String?>(null) }
    var showMerge by remember { mutableStateOf(false) }
    var mergePlaylistId by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<Playlist?>(null) }
    var keepingOut by remember { mutableStateOf<Playlist?>(null) }
    val locked = !vm.isUnlocked

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importPlaylistFile(uri)
    }

    keepingOut?.let { playlist -> KeepOutDialog(vm, playlist, onDismiss = { keepingOut = null }) }
    ImportDialogs(vm)
    vm.playlists.find { it.id == vm.openedPlaylistId }?.let { opened ->
        PlaylistDetail(vm, opened)
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Playlists",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            FilledTonalButton(onClick = { showNew = true }) { LockedLabel(Icons.Filled.Add, "New", locked = false) }
            OutlinedButton(onClick = {
                mergePlaylistId = null
                showMerge = true
            }) { LockedLabel(Icons.Filled.Merge, "Merge", locked = false) }
            // Any file: playlist files have many different types (audio/x-mpegurl, application/xspf+xml, text/csv…).
            OutlinedButton(onClick = { pickFile.launch(arrayOf("*/*")) }, enabled = !vm.importingPlaylist) {
                LockedLabel(Icons.Filled.FolderOpen, if (vm.importingPlaylist) "Importing…" else "Import playlist file", locked = false)
            }
            OutlinedButton(onClick = { showYouTubeImport = true }) { LockedLabel(Icons.Filled.Link, "Import YouTube link", locked = false) }
            Button(onClick = {
                vm.requirePin("Send or receive songs") {
                    transferPlaylistId = null
                    showTransfer = true
                }
            }) { LockedLabel(Icons.AutoMirrored.Filled.Send, "Send / receive", locked = locked) }
        }
        TestVersionNote("Test version: importing YouTube playlists and sending to other tablets are still pretend.")
        Panel(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
            padding = 8.dp,
        ) {
            LazyColumn(Modifier.fillMaxSize()) {
                items(vm.playlists, key = { it.id }) { playlist ->
                    PlaylistRow(
                        playlist = playlist,
                        isSource = vm.isSourcePlaylist(playlist.id),
                        locked = locked,
                        onPlay = { vm.playPlaylist(playlist.id, shuffle = false) },
                        onShuffle = { vm.playPlaylist(playlist.id, shuffle = true) },
                        onSend = {
                            vm.requirePin("Send a playlist to another tablet") {
                                transferPlaylistId = playlist.id
                                showTransfer = true
                            }
                        },
                        onMerge = {
                            mergePlaylistId = playlist.id
                            showMerge = true
                        },
                        onRename = { renaming = playlist },
                        onOpen = { vm.openPlaylist(playlist.id) },
                        onKeepOut = { vm.requirePin("Keep \"${playlist.name}\" out of Everything") { keepingOut = playlist } },
                        onDelete = { vm.deletePlaylist(playlist.id) },
                    )
                    HorizontalDivider()
                }
            }
        }
    }

    renaming?.let { playlist ->
        TextInputDialog(
            title = "Rename playlist",
            label = "Name",
            confirm = "Rename",
            initial = playlist.name,
            onConfirm = {
                vm.renamePlaylist(playlist.id, it)
                renaming = null
            },
            onDismiss = { renaming = null },
        )
    }
    if (showNew) {
        TextInputDialog(
            title = "New playlist",
            label = "Name",
            confirm = "Create",
            onConfirm = {
                vm.createPlaylist(it)
                showNew = false
            },
            onDismiss = { showNew = false },
        )
    }
    if (showYouTubeImport) {
        YouTubeImportDialog(vm, onDismiss = { showYouTubeImport = false })
    }
    if (showMerge) {
        MergePlaylistsDialog(vm, initialId = mergePlaylistId, onDismiss = { showMerge = false })
    }
    if (showTransfer) {
        TransferDialog(vm, initialPlaylistId = transferPlaylistId, onDismiss = { showTransfer = false })
    }
}

@Composable
private fun PlaylistRow(
    playlist: Playlist,
    isSource: Boolean,
    locked: Boolean,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onSend: () -> Unit,
    onMerge: () -> Unit,
    onRename: () -> Unit,
    onOpen: () -> Unit,
    onKeepOut: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .height(76.dp)
            .clickable(onClickLabel = "Open ${playlist.name}", onClick = onOpen)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ArtworkTile(
            seed = playlist.name,
            modifier = Modifier.size(52.dp),
            icon = when {
                playlist.isFolder -> Icons.Filled.Folder
                playlist.isSongList -> Icons.Filled.LibraryMusic
                else -> Icons.Filled.MusicNote
            },
        )
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    playlist.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isSource) Tag("PLAYING", colors.primaryContainer, colors.onPrimaryContainer)
            }
            Text(
                playlistSubtitle(playlist),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        FilledTonalButton(onClick = onPlay) { LockedLabel(Icons.Filled.PlayArrow, "Play", locked = false) }
        OutlinedButton(onClick = onShuffle) { LockedLabel(Icons.Filled.Shuffle, "Shuffle", locked = false) }
        var open by remember { mutableStateOf(false) }
        Box {
            IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More for ${playlist.name}") }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                DropdownMenuItem(
                    text = { LockedLabel(Icons.AutoMirrored.Filled.Send, "Send to another tablet", locked) },
                    onClick = { open = false; onSend() },
                )
                DropdownMenuItem(
                    text = { LockedLabel(Icons.Filled.Merge, "Merge with other playlists", locked = false) },
                    onClick = { open = false; onMerge() },
                )
                // The song list is kept by the app: it changes only by importing the list again.
                if (!playlist.isSongList) {
                    DropdownMenuItem(
                        text = {
                            LockedLabel(Icons.Filled.Block, if (playlist.keptOut) "Kept out of Everything…" else "Keep out of Everything…", locked)
                        },
                        onClick = { open = false; onKeepOut() },
                    )
                    DropdownMenuItem(
                        text = { LockedLabel(Icons.Filled.Edit, "Rename", locked = false) },
                        onClick = { open = false; onRename() },
                    )
                    DropdownMenuItem(
                        text = { LockedLabel(Icons.Filled.Delete, "Delete", locked) },
                        onClick = { open = false; onDelete() },
                    )
                }
            }
        }
    }
}

/** "24 songs · from a folder · kept out of Everything, joins it 1 Dec to 31 Dec". */
internal fun playlistSubtitle(playlist: Playlist): String {
    val total = playlist.trackIds.size
    val parts = mutableListOf(if (total == 1) "1 song" else "$total songs")
    if (playlist.youTubeCount > 0) parts += "${playlist.youTubeCount} from YouTube"
    if (playlist.toFindCount > 0) parts += "${playlist.toFindCount} not found yet"
    if (playlist.notOnYouTube.isNotEmpty()) parts += "${playlist.notOnYouTube.size} not on YouTube"
    if (playlist.isFolder) parts += "from a folder"
    if (playlist.isSongList) parts += "your song list"
    if (playlist.receivedFrom != null) parts += "received from ${playlist.receivedFrom} on ${playlist.receivedOn}"
    if (playlist.keptOut) parts += keptOutText(playlist)
    return parts.joinToString(" · ")
}

private fun keptOutText(playlist: Playlist): String {
    val from = playlist.joinFrom
    val to = playlist.joinTo
    if (from == null || to == null) return "kept out of Everything"
    val dates = "${PlaylistRules.dayLabel(from)} to ${PlaylistRules.dayLabel(to)}"
    return if (PlaylistRules.inDates(from, to, PlaylistRules.dayOf(LocalDate.now()))) {
        "in Everything until ${PlaylistRules.dayLabel(to)}"
    } else {
        "kept out of Everything, joins it $dates"
    }
}

@Composable
private fun YouTubeImportDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    var link by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import a YouTube playlist") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = link,
                    onValueChange = {
                        link = it
                        invalid = false
                    },
                    label = { Text("Playlist link") },
                    placeholder = { Text("https://youtube.com/playlist?list=…") },
                    singleLine = true,
                    isError = invalid,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    if (invalid) {
                        "That doesn't look like a YouTube playlist link."
                    } else {
                        "Songs already on this tablet play from the tablet. The rest play from YouTube."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (invalid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(onClick = { if (vm.importYouTubePlaylist(link)) onDismiss() else invalid = true }, enabled = link.isNotBlank()) {
                Text("Import")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
