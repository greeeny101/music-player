package io.github.greeeny101.musicplayer.ui.playlists

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Merge
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.greeeny101.musicplayer.model.Playlist
import io.github.greeeny101.musicplayer.ui.AppViewModel
import io.github.greeeny101.musicplayer.ui.components.DropdownButton

/**
 * Join two or more playlists, either into a new playlist or into one of them.
 * The originals are kept, and a song that's in more than one appears once.
 */
@Composable
fun MergePlaylistsDialog(vm: AppViewModel, initialId: String?, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var chosenIds by remember { mutableStateOf(setOfNotNull(initialId)) }
    var intoExisting by remember { mutableStateOf(false) }
    var intoId by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }

    val chosen = vm.playlists.filter { it.id in chosenIds }
    // A folder playlist's songs come from its folder, so it can be merged from but not into.
    val targets = chosen.filterNot { it.readOnly }
    val target = targets.find { it.id == intoId } ?: targets.firstOrNull()
    val suggestedName = chosen.joinToString(" + ") { it.name }
    val allSongs = chosen.flatMap { it.trackIds }
    val duplicates = allSongs.size - allSongs.distinct().size
    val total = allSongs.distinct().size
    val canMerge = chosen.size >= 2 && (if (intoExisting) target != null else name.ifBlank { suggestedName }.isNotBlank())

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = RoundedCornerShape(20.dp), color = colors.surfaceContainerHigh, modifier = Modifier.padding(vertical = 12.dp).width(820.dp)) {
            Column(
                Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Merge, contentDescription = null, tint = colors.primary)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "Merge playlists",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "Close") }
                }

                // Only the two halves scroll, each by itself, so the heading and Merge stay in view.
                Row(Modifier.weight(1f, fill = false), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    // Left: which playlists
                    Column(Modifier.weight(1f)) {
                        Text("1. Tick the playlists to merge", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        val list = rememberScrollState()
                        Column(Modifier.weight(1f, fill = false).fadeWhileMoreBelow(list, colors.surfaceContainerHigh).verticalScroll(list)) {
                            vm.playlists.forEach { playlist ->
                                PlaylistCheckRow(
                                    playlist = playlist,
                                    checked = playlist.id in chosenIds,
                                    onCheckedChange = { checked ->
                                        chosenIds = if (checked) chosenIds + playlist.id else chosenIds - playlist.id
                                    },
                                )
                            }
                        }
                    }

                    // Right: where the songs go
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("2. Put the songs in", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        ChoiceRow("A new playlist", selected = !intoExisting) { intoExisting = false }
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("Name", maxLines = 1) },
                            placeholder = { Text(suggestedName.ifEmpty { "New playlist" }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            singleLine = true,
                            enabled = !intoExisting,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 48.dp),
                        )
                        ChoiceRow("One of the ticked playlists", selected = intoExisting) { intoExisting = true }
                        Box(Modifier.padding(start = 48.dp)) {
                            DropdownButton(
                                label = target?.name ?: "Tick some playlists first",
                                options = targets,
                                optionLabel = { it.name },
                                onSelect = {
                                    intoId = it.id
                                    intoExisting = true
                                },
                            )
                        }
                    }
                }

                HorizontalDivider()
                Text(
                    summary(chosen, intoExisting, target, total, duplicates, name.ifBlank { suggestedName }),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "The original playlists are kept. Delete any you no longer need from their ⋮ menu.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.weight(1f).padding(end = 16.dp),
                    )
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            vm.mergePlaylists(
                                ids = chosen.map { it.id },
                                intoId = if (intoExisting) target?.id else null,
                                newName = name.ifBlank { suggestedName },
                            )
                            onDismiss()
                        },
                        enabled = canMerge,
                    ) {
                        Icon(Icons.Filled.Merge, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Merge")
                    }
                }
            }
        }
    }
}

/** Fades the bottom edge into [background] while there's more to scroll to. */
private fun Modifier.fadeWhileMoreBelow(state: ScrollState, background: Color) = drawWithContent {
    drawContent()
    if (state.canScrollForward) {
        val height = 40.dp.toPx()
        val top = size.height - height
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, background), startY = top, endY = size.height), Offset(0f, top), Size(size.width, height))
    }
}

private fun summary(
    chosen: List<Playlist>,
    intoExisting: Boolean,
    target: Playlist?,
    total: Int,
    duplicates: Int,
    newName: String,
): String {
    if (chosen.size < 2) return "Tick at least two playlists."
    val shared = when (duplicates) {
        0 -> ""
        1 -> " 1 song is in more than one of them, so it will appear once."
        else -> " $duplicates songs are in more than one of them, so each will appear once."
    }
    return if (intoExisting && target != null) {
        val before = target.trackIds.size
        "\"${target.name}\" will go from $before to $total songs.$shared"
    } else {
        "A new playlist \"$newName\" with $total songs.$shared"
    }
}

@Composable
private fun PlaylistCheckRow(playlist: Playlist, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val count = playlist.trackIds.size
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(horizontal = 12.dp))
        Text(
            playlist.name,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            if (count == 1) "1 song" else "$count songs",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

@Composable
private fun ChoiceRow(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(horizontal = 12.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
