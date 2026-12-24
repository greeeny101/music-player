package io.github.greeeny101.musicplayer.ui.library

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.greeeny101.musicplayer.ui.AppViewModel
import io.github.greeeny101.musicplayer.ui.RemovedAsk
import io.github.greeeny101.musicplayer.ui.RemovedRow
import io.github.greeeny101.musicplayer.ui.Screen
import io.github.greeeny101.musicplayer.ui.components.EmptyState
import io.github.greeeny101.musicplayer.ui.components.LockedLabel
import io.github.greeeny101.musicplayer.ui.components.Panel
import io.github.greeeny101.musicplayer.ui.components.PanelDialog

/**
 * The songs removed for good on this tablet (decided 2026-12-23), opened from the Library. Anyone can put one
 * back; deleting the tablet's copy needs the owner PIN, and the song stays on the list.
 */
@Composable
fun RemovedScreen(vm: AppViewModel) {
    val rows = vm.removedRows
    Column(
        Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(onClick = { vm.open(Screen.LIBRARY) }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Library")
            }
            Column(Modifier.weight(1f)) {
                Text("Removed for good", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    "These songs never play by themselves on this tablet, in any version or playlist.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Panel(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
            padding = 8.dp,
        ) {
            if (rows.isEmpty()) {
                EmptyState(Icons.Filled.Block, "No songs have been removed for good.")
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(rows, key = { it.entry.id }) { row ->
                        RemovedSongRow(
                            row,
                            locked = !vm.isUnlocked,
                            onPutBack = { vm.putBack(row.entry) },
                            onDelete = { vm.deleteSongs(row.copies.mapTo(HashSet()) { it.id }) },
                            modifier = Modifier.animateItem(),
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun RemovedSongRow(row: RemovedRow, locked: Boolean, onPutBack: () -> Unit, onDelete: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val entry = row.entry
    val copies = row.copies.size
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Filled.Block, contentDescription = null, tint = colors.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(entry.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${entry.artist} · ${entry.day()} · " + when {
                    copies == 1 -> "tablet copy here"
                    copies > 1 -> "$copies tablet copies here"
                    row.onYouTube -> "YouTube only"
                    else -> "not on this tablet"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (copies > 0) {
            TextButton(onClick = onDelete) {
                LockedLabel(Icons.Filled.Delete, if (copies == 1) "Delete copy" else "Delete copies", locked = locked)
            }
        }
        OutlinedButton(onClick = onPutBack) { LockedLabel(Icons.Filled.Restore, "Put back", locked = false) }
    }
}

/** Staff asked for a song that was removed for good: play it this once, or put it back? */
@Composable
fun RemovedAskDialog(ask: RemovedAsk, onAnswer: (putBack: Boolean) -> Unit, onDismiss: () -> Unit) {
    PanelDialog(title = "Removed for good", icon = Icons.Filled.Block, onDismiss = onDismiss, width = 680.dp) {
        Text(ask.text, style = MaterialTheme.typography.titleMedium)
        Text(
            "Play it once anyway, and it stays removed. Put it back, and it can come up by itself again.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(onClick = onDismiss) { Text("Cancel") }
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = { onAnswer(true) }) { LockedLabel(Icons.Filled.Restore, "Put back", locked = false) }
            Button(onClick = { onAnswer(false) }) { LockedLabel(Icons.Filled.PlayArrow, "Play once anyway", locked = false) }
        }
    }
}
