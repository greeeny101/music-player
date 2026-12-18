package io.github.greeeny101.musicplayer.ui.transfer

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.greeeny101.musicplayer.prototype.PrototypeViewModel
import io.github.greeeny101.musicplayer.ui.components.DropdownButton

/** Send songs to, or receive songs from, another tablet on the same Wi-Fi (phase 7). */
@Composable
fun TransferDialog(vm: PrototypeViewModel, initialPlaylistId: String?, onDismiss: () -> Unit) {
    var receiving by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.width(640.dp),
        ) {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Share songs with another tablet",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "Close") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !receiving,
                        onClick = { receiving = false },
                        label = { Text("Send") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    )
                    FilterChip(
                        selected = receiving,
                        onClick = { receiving = true },
                        label = { Text("Receive") },
                        leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    )
                }
                if (receiving) ReceivePane(vm) else SendPane(vm, initialPlaylistId)
            }
        }
    }
}

@Composable
private fun SendPane(vm: PrototypeViewModel, initialPlaylistId: String?) {
    val selectionSize = vm.selection.size
    var useSelection by remember { mutableStateOf(initialPlaylistId == null && selectionSize > 0) }
    var playlistId by remember { mutableStateOf(initialPlaylistId ?: vm.playlists.firstOrNull()?.id) }
    var device by remember { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf("") }
    val transfer = vm.transfer
    val playlist = vm.playlists.find { it.id == playlistId }
    val songCount = if (useSelection) selectionSize else playlist?.trackIds?.size ?: 0

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("What to send", style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = !useSelection, onClick = { useSelection = false })
            Text("Playlist", modifier = Modifier.padding(end = 12.dp))
            DropdownButton(
                label = playlist?.name ?: "Choose",
                options = vm.playlists,
                optionLabel = { it.name },
                onSelect = {
                    playlistId = it.id
                    useSelection = false
                },
            )
            Spacer(Modifier.width(24.dp))
            RadioButton(selected = useSelection, onClick = { useSelection = true }, enabled = selectionSize > 0)
            Text("Songs selected in the Library ($selectionSize)")
        }

        Text("Send to", style = MaterialTheme.typography.titleMedium)
        vm.otherDevices.forEach { name ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .selectable(selected = device == name, onClick = { device = name }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = device == name, onClick = { device = name })
                Icon(Icons.Filled.Wifi, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Text("found on Wi-Fi", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(
            "Both tablets need to be on the same Wi-Fi. Staff Wi-Fi works best, because guest Wi-Fi often hides devices from each other.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            OutlinedTextField(
                value = code,
                onValueChange = { code = it.filter(Char::isDigit).take(4) },
                label = { Text("Code from the other tablet", maxLines = 1) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.width(320.dp),
            )
            Spacer(Modifier.weight(1f))
            Button(
                onClick = { device?.let { vm.send(songCount, it) } },
                enabled = device != null && code.length == 4 && songCount > 0 && transfer == null,
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (songCount == 1) "Send 1 song" else "Send $songCount songs")
            }
        }

        if (transfer != null) {
            Text("Sending ${transfer.songCount} songs (${transfer.totalMb} MB) to ${transfer.device}…")
            LinearProgressIndicator(progress = { transfer.progress }, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun ReceivePane(vm: PrototypeViewModel) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Other tablets see this one as \"${vm.settings.deviceName}\".", style = MaterialTheme.typography.bodyLarge)
        Text("Type this code on the sending tablet:", style = MaterialTheme.typography.bodyMedium)
        Text(
            vm.receiveCode.toList().joinToString(" "),
            style = MaterialTheme.typography.displayMedium,
            fontWeight = FontWeight.Bold,
            letterSpacing = 8.sp,
            color = MaterialTheme.colorScheme.primary,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(12.dp))
            Text("Waiting for another tablet. Keep this window open.")
        }
        Text(
            "Songs you receive arrive as a new playlist.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
