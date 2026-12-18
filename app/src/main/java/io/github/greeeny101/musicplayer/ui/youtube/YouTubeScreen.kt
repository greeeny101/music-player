package io.github.greeeny101.musicplayer.ui.youtube

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.greeeny101.musicplayer.model.YouTubeResult
import io.github.greeeny101.musicplayer.model.formatDuration
import io.github.greeeny101.musicplayer.prototype.PrototypeViewModel
import io.github.greeeny101.musicplayer.ui.Screen
import io.github.greeeny101.musicplayer.ui.components.ArtworkTile
import io.github.greeeny101.musicplayer.ui.components.EmptyState
import io.github.greeeny101.musicplayer.ui.components.Panel

@Composable
fun YouTubeScreen(vm: PrototypeViewModel) {
    var showPaste by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val search = {
        keyboard?.hide()
        vm.searchYouTube()
    }
    Column(
        Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = vm.youTubeQuery,
                onValueChange = vm::changeYouTubeQuery,
                placeholder = { Text("Search YouTube, e.g. mr brightside") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }),
                modifier = Modifier.weight(1f),
            )
            Button(onClick = search, modifier = Modifier.height(56.dp)) { Text("Search") }
            OutlinedButton(onClick = { showPaste = true }, modifier = Modifier.height(56.dp)) {
                Icon(Icons.Filled.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Paste link")
            }
        }
        Text(
            "Searches left today: about ${vm.searchesLeft}. Pasting a link doesn't use one. (Prototype: results are made up.)",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Panel(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
            padding = 8.dp,
        ) {
            if (vm.youTubeResults.isEmpty()) {
                EmptyState(
                    Icons.Filled.OndemandVideo,
                    "Search for a customer's request, or paste a YouTube link.\nIt plays in the video window on Now Playing, then the mix carries on.",
                )
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(vm.youTubeResults, key = { it.videoId }) { result ->
                        ResultRow(
                            result = result,
                            onPlayNow = {
                                vm.playNow(vm.youTubeTrack(result))
                                vm.open(Screen.NOW_PLAYING)
                            },
                            onNext = { vm.playNext(vm.youTubeTrack(result)) },
                            onQueue = { vm.addToQueue(vm.youTubeTrack(result)) },
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }
    if (showPaste) PasteLinkDialog(vm, onDismiss = { showPaste = false })
}

@Composable
private fun ResultRow(result: YouTubeResult, onPlayNow: () -> Unit, onNext: () -> Unit, onQueue: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ArtworkTile(
            seed = result.videoId,
            modifier = Modifier
                .width(120.dp)
                .height(68.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(
                result.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${result.channel} · ${formatDuration(result.durationSec)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Button(onClick = onPlayNow) { Text("Play now") }
        OutlinedButton(onClick = onNext) { Text("Next") }
        OutlinedButton(onClick = onQueue) { Text("Queue") }
    }
}

@Composable
private fun PasteLinkDialog(vm: PrototypeViewModel, onDismiss: () -> Unit) {
    var link by remember { mutableStateOf("") }
    val track = vm.trackFromLink(link)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Paste a YouTube link") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = link,
                    onValueChange = { link = it },
                    label = { Text("Link") },
                    placeholder = { Text("https://youtu.be/…") },
                    singleLine = true,
                    isError = link.isNotBlank() && track == null,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    if (link.isNotBlank() && track == null) {
                        "That doesn't look like a YouTube video link."
                    } else {
                        "Links from the Share button in YouTube or YouTube Music work."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (link.isNotBlank() && track == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        track?.let {
                            vm.playNow(it)
                            vm.open(Screen.NOW_PLAYING)
                        }
                        onDismiss()
                    },
                    enabled = track != null,
                ) { Text("Play now") }
                OutlinedButton(onClick = { track?.let(vm::playNext); onDismiss() }, enabled = track != null) { Text("Next") }
                OutlinedButton(onClick = { track?.let(vm::addToQueue); onDismiss() }, enabled = track != null) { Text("Queue") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
