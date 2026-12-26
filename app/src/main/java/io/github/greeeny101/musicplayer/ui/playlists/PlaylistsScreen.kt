package io.github.greeeny101.musicplayer.ui.playlists

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Merge
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import android.content.ClipboardManager
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.playlists.PlaylistRules
import io.github.greeeny101.musicplayer.playlists.YouTubePlaylists
import io.github.greeeny101.musicplayer.ui.components.PanelDialog
import java.time.LocalDate
import io.github.greeeny101.musicplayer.ui.AppViewModel
import io.github.greeeny101.musicplayer.ui.components.ArtworkTile
import io.github.greeeny101.musicplayer.ui.components.EmptyState
import io.github.greeeny101.musicplayer.ui.components.LockedLabel
import io.github.greeeny101.musicplayer.ui.components.Panel
import io.github.greeeny101.musicplayer.ui.components.Tag
import io.github.greeeny101.musicplayer.ui.components.TextInputDialog
import io.github.greeeny101.musicplayer.ui.youtube.PhoneLinkDialog
import io.github.greeeny101.musicplayer.upload.Uploads

@Composable
fun PlaylistsScreen(vm: AppViewModel) {
    var showNew by remember { mutableStateOf(false) }
    var showYouTubeImport by remember { mutableStateOf(false) }
    var showMerge by remember { mutableStateOf(false) }
    var mergePlaylistId by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<Playlist?>(null) }
    var keepingOut by remember { mutableStateOf<Playlist?>(null) }
    val locked = !vm.isUnlocked

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importPlaylistFile(uri)
    }

    keepingOut?.let { playlist -> KeepOutDialog(vm, playlist, onDismiss = { keepingOut = null }) }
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
            OutlinedButton(onClick = { showYouTubeImport = true }, enabled = !vm.readingYouTubePlaylist) {
                LockedLabel(Icons.Filled.Link, if (vm.readingYouTubePlaylist) "Importing…" else "Import YouTube link", locked = false)
            }
            Button(onClick = { vm.openPhoneLink(forUpload = true) }) { LockedLabel(Icons.Filled.Upload, "Upload songs", locked = false) }
        }
        Panel(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
            padding = 8.dp,
        ) {
            if (vm.playlists.isEmpty()) {
                EmptyState(Icons.Filled.MusicNote, "No playlists yet.\nTap New, import one, or upload a folder of songs.")
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(vm.playlists, key = { it.id }) { playlist ->
                        PlaylistRow(
                            playlist = playlist,
                            isSource = vm.isSourcePlaylist(playlist.id),
                            locked = locked,
                            updating = playlist.id in vm.updatingFromYouTube,
                            upload = vm.upload?.takeIf { it.playlistId == playlist.id },
                            onUpdate = { vm.updateFromYouTube(playlist.id) },
                            onPlay = { vm.playPlaylist(playlist.id, shuffle = false) },
                            onShuffle = { vm.playPlaylist(playlist.id, shuffle = true) },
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
    if (vm.phoneLinkShown) PhoneLinkDialog(vm)
}

@Composable
private fun PlaylistRow(
    playlist: Playlist,
    isSource: Boolean,
    locked: Boolean,
    updating: Boolean,
    /** Its songs are arriving from a phone now. */
    upload: Uploads.Status?,
    onUpdate: () -> Unit,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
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
                    // A long name gives way, so the tags still show.
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isSource) Tag("PLAYING", colors.primaryContainer, colors.onPrimaryContainer)
                KeptOutTag(playlist)
            }
            Text(
                playlistSubtitle(playlist, upload),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (upload != null) UploadBar(upload, Modifier.padding(top = 4.dp).width(300.dp))
        }
        if (playlist.youTubeChanged) YouTubeUpdateButton(playlist, updating, onUpdate)
        FilledTonalButton(onClick = onPlay) { LockedLabel(Icons.Filled.PlayArrow, "Play", locked = false) }
        OutlinedButton(onClick = onShuffle) { LockedLabel(Icons.Filled.Shuffle, "Shuffle", locked = false) }
        var open by remember { mutableStateOf(false) }
        Box {
            IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More for ${playlist.name}") }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                DropdownMenuItem(
                    text = { LockedLabel(Icons.Filled.Merge, "Merge with other playlists", locked = false) },
                    onClick = { open = false; onMerge() },
                )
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

/** How far a phone's songs have got (phase 7). */
@Composable
internal fun UploadBar(upload: Uploads.Status, modifier: Modifier = Modifier, trackColor: Color = MaterialTheme.colorScheme.outlineVariant) {
    LinearProgressIndicator(
        progress = { if (upload.of == 0) 1f else upload.sent.toFloat() / upload.of },
        modifier = modifier,
        trackColor = trackColor,
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
}

/**
 * "24 songs · 3 not found yet · from a folder". Songs still to come from a phone are counted too: "300 songs ·
 * 23 still arriving from a phone" while [upload] is sending them.
 */
internal fun playlistSubtitle(playlist: Playlist, upload: Uploads.Status? = null): String {
    val total = playlist.trackIds.size + playlist.arriving
    val parts = mutableListOf(if (total == 1) "1 song" else "$total songs")
    if (upload != null) {
        val left = upload.of - upload.sent
        parts += if (left > 0) "$left still arriving from a phone" else "the last ones are arriving from a phone"
    } else if (playlist.arriving > 0) {
        parts += "${playlist.arriving} not sent from the phone yet"
    }
    if (playlist.youTubeCount > 0) parts += "${playlist.youTubeCount} from YouTube"
    if (playlist.toFindCount > 0) parts += "${playlist.toFindCount} not found yet"
    if (playlist.notOnYouTube.isNotEmpty()) parts += "${playlist.notOnYouTube.size} not on YouTube"
    if (playlist.isFolder) parts += "from a folder"
    if (playlist.fromYouTube) parts += if (playlist.youTubeGone) "no longer on YouTube" else "a YouTube playlist"
    // Kept out of Everything shows as its own tag beside the name (decided 2026-12-23), not here.
    return parts.joinToString(" · ")
}

/** What a kept-out playlist's tag says: [tag] on screen, [spoken] for TalkBack; null if it's in Everything. */
internal data class KeptOutLabel(val tag: String, val spoken: String, val inDates: Boolean)

internal fun keptOutLabel(playlist: Playlist, today: LocalDate = LocalDate.now()): KeptOutLabel? {
    if (!playlist.keptOut) return null
    val from = playlist.joinFrom
    val to = playlist.joinTo
    if (from == null || to == null) return KeptOutLabel("KEPT OUT", "Kept out of Everything", inDates = false)
    val start = PlaylistRules.dayLabel(from)
    val end = PlaylistRules.dayLabel(to)
    return if (PlaylistRules.inDates(from, to, PlaylistRules.dayOf(today))) {
        KeptOutLabel("IN EVERYTHING UNTIL ${end.uppercase()}", "In Everything until $end, then kept out again", inDates = true)
    } else {
        KeptOutLabel("KEPT OUT · JOINS ${start.uppercase()}", "Kept out of Everything, joins it $start to $end", inDates = false)
    }
}

/**
 * The coloured tag that says a playlist is kept out of Everything (decided 2026-12-23: the grey words under
 * its name were easy to miss). On the Playlists row, the opened playlist's heading and the Source dialog.
 */
@Composable
internal fun KeptOutTag(playlist: Playlist, modifier: Modifier = Modifier) {
    val label = keptOutLabel(playlist) ?: return
    val colors = MaterialTheme.colorScheme
    val container = if (label.inDates) colors.secondaryContainer else colors.errorContainer
    val content = if (label.inDates) colors.onSecondaryContainer else colors.onErrorContainer
    Surface(
        modifier = modifier.clearAndSetSemantics { contentDescription = label.spoken },
        shape = RoundedCornerShape(6.dp),
        color = container,
    ) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!label.inDates) {
                Icon(Icons.Filled.Block, contentDescription = null, tint = content, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
            }
            Text(label.tag, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = content, maxLines = 1)
        }
    }
}

/** "⟳ Update: 3 new, 1 removed": a change found on YouTube, waiting (step 6d). */
@Composable
internal fun YouTubeUpdateButton(playlist: Playlist, updating: Boolean, onUpdate: () -> Unit) {
    Button(onClick = onUpdate, enabled = !updating) {
        if (updating) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
            Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(8.dp))
        Text("Update: " + YouTubePlaylists.changeText(playlist.youTubeNew, playlist.youTubeRemoved), maxLines = 1)
    }
}

@Composable
private fun YouTubeImportDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var link by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    PanelDialog(title = "Import a YouTube playlist", icon = Icons.Filled.Link, onDismiss = onDismiss, width = 720.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = link,
                onValueChange = {
                    link = it
                    invalid = false
                },
                label = { Text("Playlist link") },
                placeholder = { Text("https://youtube.com/playlist?list=…", maxLines = 1) },
                singleLine = true,
                isError = invalid,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                onClick = {
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.let {
                        link = it.trim()
                        invalid = false
                    }
                },
                modifier = Modifier.height(56.dp),
            ) {
                Icon(Icons.Filled.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Paste", maxLines = 1)
            }
        }
        Text(
            if (invalid) {
                "That isn't a YouTube playlist link. On YouTube, open the playlist and use Share › Copy link."
            } else {
                "Public and Unlisted playlists. Songs already on this tablet play from the tablet; the rest from YouTube. " +
                    "The tablet checks the playlist on YouTube once a day and offers any changes."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = if (invalid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDismiss) { Text("Cancel") }
            Spacer(Modifier.width(8.dp))
            Button(onClick = { if (vm.importYouTubePlaylist(link)) onDismiss() else invalid = true }, enabled = link.isNotBlank()) {
                Text("Import")
            }
        }
    }
}
