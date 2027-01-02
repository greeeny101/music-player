package io.github.greeeny101.musicplayer.ui.playlists

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AllInclusive
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.greeeny101.musicplayer.playlists.AddToPlaylist
import io.github.greeeny101.musicplayer.playlists.SavedVideos
import io.github.greeeny101.musicplayer.ui.AppViewModel
import io.github.greeeny101.musicplayer.ui.PlaylistAsk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Pick a playlist for the chosen songs, or make a new one with them in it (kept out of Everything from the start, if
 * ticked). For a YouTube song the title and artist can be corrected first (decided 2026-12-28), and it can go straight into
 * Everything instead (decided 2027-01-02).
 */
@Composable
fun AddToPlaylistDialog(vm: AppViewModel, ask: PlaylistAsk) {
    var title by remember(ask) { mutableStateOf(ask.names?.title.orEmpty()) }
    var artist by remember(ask) { mutableStateOf(ask.names?.artist.orEmpty()) }
    var newName by remember(ask) { mutableStateOf("") }
    var keepOut by remember(ask) { mutableStateOf(false) }
    var naming by remember(ask) { mutableStateOf(false) }
    val names = ask.video?.let { SavedVideos.Names(artist, title) }
    val named = names == null || (title.isNotBlank() && artist.isNotBlank())

    if (naming) {
        val taken = vm.playlistNameTaken(newName)
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text("New playlist") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("Name") },
                        singleLine = true,
                        isError = taken,
                        supportingText = if (taken) ({ Text("There's already a playlist with this name") }) else null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .toggleable(keepOut, role = Role.Checkbox) { keepOut = it }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = keepOut, onCheckedChange = null)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("Keep it out of Everything", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "Its songs only play when it's chosen, or when someone asks for one.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { vm.answerPlaylistAsk(AddToPlaylist.Where.New(newName, keepOut), names) },
                    enabled = newName.isNotBlank() && !taken,
                ) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { naming = false }) { Text("Back") } },
        )
        return
    }
    // A folder playlist's songs come from its folder, so songs can't be added to it here.
    val playlists = vm.playlists.filter { it.takesSongs }
    AlertDialog(
        onDismissRequest = vm::closePlaylistAsk,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Text(if (ask.video != null) "Add to…" else "Add to playlist")
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (ask.video != null && names != null) {
                    OutlinedTextField(title, { title = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(artist, { artist = it }, label = { Text("Artist") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    val onTablet by produceState(false, names) {
                        delay(TYPING_MS)
                        value = withContext(Dispatchers.Default) { vm.hasTabletCopy(ask.video, names) }
                    }
                    if (onTablet) {
                        Text(
                            "The tablet has its own copy, so the playlist will play that one.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
                if (ask.video != null) {
                    TextButton(
                        onClick = { vm.answerPlaylistAsk(AddToPlaylist.Where.InEverything, names) },
                        enabled = named,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.AllInclusive, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Everything", maxLines = 1)
                            Text(
                                "No playlist needed: it can come up by itself",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                }
                TextButton(onClick = { naming = true }, enabled = named, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("New playlist…", modifier = Modifier.weight(1f), maxLines = 1)
                }
                if (playlists.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 4.dp))
                playlists.forEach { playlist ->
                    TextButton(
                        onClick = { vm.answerPlaylistAsk(AddToPlaylist.Where.Existing(playlist.id), names) },
                        enabled = named,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(playlist.name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        KeptOutTag(playlist, Modifier.padding(start = 8.dp))
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = vm::closePlaylistAsk) { Text("Cancel") } },
    )
}

/** "Add to playlist…" in a ⋮ menu; "Add to…" for a YouTube song, which can go into Everything too. */
@Composable
fun AddToPlaylistItem(youTube: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(if (youTube) "Add to…" else "Add to playlist…") },
        leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null) },
        onClick = onClick,
    )
}

/** A short wait, so the tablet's songs aren't looked through on every letter. */
private const val TYPING_MS = 250L
