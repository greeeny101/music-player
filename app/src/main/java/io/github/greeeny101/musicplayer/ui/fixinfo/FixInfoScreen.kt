package io.github.greeeny101.musicplayer.ui.fixinfo

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.greeeny101.musicplayer.model.Decade
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.prototype.PrototypeViewModel
import io.github.greeeny101.musicplayer.ui.Screen
import io.github.greeeny101.musicplayer.ui.components.DropdownButton
import io.github.greeeny101.musicplayer.ui.components.EmptyState
import io.github.greeeny101.musicplayer.ui.components.Panel
import io.github.greeeny101.musicplayer.ui.library.genreChoices

private enum class GroupBy(val label: String) { ALBUM("Album"), FOLDER("Folder"), ARTIST("Artist") }

private fun groupName(groupBy: GroupBy, track: Track): String = when (groupBy) {
    GroupBy.ALBUM -> track.album ?: "Unknown album"
    GroupBy.FOLDER -> track.folder
    GroupBy.ARTIST -> track.artist
}

/** Bulk-set decade and genre for songs whose tags are missing them. */
@Composable
fun FixInfoScreen(vm: PrototypeViewModel) {
    var groupBy by remember { mutableStateOf(GroupBy.ALBUM) }
    val choices = remember { mutableStateMapOf<String, Pair<Decade?, String?>>() }
    var checked by remember { mutableStateOf<Set<String>>(emptySet()) }

    val missing = vm.library.filter { it.needsInfo }
    val groups = missing.groupBy { groupName(groupBy, it) }.toList().sortedByDescending { it.second.size }
    val genres = genreChoices(vm)
    val colors = MaterialTheme.colorScheme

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
                Text("Fix song info", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    if (missing.isEmpty()) {
                        "Every song has a year and a genre."
                    } else {
                        "${missing.size} songs are missing a year or genre. Until fixed, songs with no year play under the \"No year\" fader."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
            Text("Group by", style = MaterialTheme.typography.labelLarge)
            DropdownButton(groupBy.label, GroupBy.entries, { it.label }, {
                groupBy = it
                checked = emptySet()
            })
        }

        Panel(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
            padding = 8.dp,
        ) {
            if (groups.isEmpty()) {
                EmptyState(Icons.Filled.CheckCircle, "All done. Every song has a year and a genre.")
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(groups, key = { it.first }) { (name, tracks) ->
                        val choice = choices[name] ?: (null to null)
                        val currentDecade = tracks.map { it.decade }.distinct().singleOrNull()?.takeIf { it != Decade.UNKNOWN }
                        // Only show a current value when every song in the group already agrees on it.
                        val currentGenre = tracks.map { it.effectiveGenre }.distinct().singleOrNull()
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Checkbox(
                                checked = name in checked,
                                onCheckedChange = { checked = if (it) checked + name else checked - name },
                            )
                            Column(Modifier.weight(1f)) {
                                Text("$name (${tracks.size})", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    tracks.joinToString(" · ") { it.title },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text("Decade", style = MaterialTheme.typography.labelLarge)
                            DropdownButton(
                                label = choice.first?.label ?: currentDecade?.label ?: "?",
                                options = Decade.known,
                                optionLabel = { it.label },
                                onSelect = {
                                    choices[name] = it to choice.second
                                    checked = checked + name
                                },
                            )
                            Text("Genre", style = MaterialTheme.typography.labelLarge)
                            DropdownButton(
                                label = choice.second ?: currentGenre ?: "?",
                                options = genres,
                                optionLabel = { it },
                                onSelect = {
                                    choices[name] = choice.first to it
                                    checked = checked + name
                                },
                            )
                        }
                        HorizontalDivider()
                    }
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Fixes are saved in the app. Your music files aren't changed.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            val ready = checked.filter { choices[it] != null }
            Button(
                onClick = {
                    var count = 0
                    ready.forEach { name ->
                        val (decade, genre) = choices[name] ?: return@forEach
                        val ids = groups.firstOrNull { it.first == name }?.second?.map { it.id }?.toSet() ?: return@forEach
                        vm.setInfo(ids, decade, genre, announce = false)
                        count += ids.size
                    }
                    vm.announce("Updated $count songs")
                    checked = emptySet()
                },
                enabled = ready.isNotEmpty(),
            ) { Text("Apply to selected (${ready.size})") }
        }
    }
}
