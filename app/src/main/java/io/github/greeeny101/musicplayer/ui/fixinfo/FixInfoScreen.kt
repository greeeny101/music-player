package io.github.greeeny101.musicplayer.ui.fixinfo

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.greeeny101.musicplayer.model.Decade
import io.github.greeeny101.musicplayer.model.InfoChange
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.ui.AppViewModel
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

/**
 * Bulk-set decade and genre for songs whose tags are missing them, check years found online,
 * and import the owner's song list (e.g. playlist.json) to fill in years.
 */
@Composable
fun FixInfoScreen(vm: AppViewModel) {
    var groupBy by remember { mutableStateOf(GroupBy.ALBUM) }
    val choices = remember { mutableStateMapOf<String, Pair<Decade?, String?>>() }
    var checked by remember { mutableStateOf<Set<String>>(emptySet()) }
    val pickSongList = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importSongList(uri)
    }

    val missing = vm.listedSongs.filter { it.needsInfo }
    val foundOnline = vm.listedSongs.filter { it.foundOnlineToCheck }.sortedBy { it.artist }
    val groups = missing.groupBy { groupName(groupBy, it) }.toList().sortedByDescending { it.second.size }
    val genres = genreChoices()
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
                        (if (missing.size == 1) "1 song is" else "${missing.size} songs are") +
                            " missing a year or genre. Until fixed, songs with no year play under the \"No year\" fader."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
            FilledTonalButton(onClick = { pickSongList.launch(arrayOf("*/*")) }, enabled = !vm.importingSongList) {
                Icon(Icons.Filled.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (vm.importingSongList) "Importing…" else "Import song info", maxLines = 1)
            }
            Text("Group by", style = MaterialTheme.typography.labelLarge)
            DropdownButton(groupBy.label, GroupBy.entries, { it.label }, {
                groupBy = it
                checked = emptySet()
            })
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SongListNote(vm)
            SongInfoSources(vm)
        }

        Panel(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
            padding = 8.dp,
        ) {
            if (groups.isEmpty() && foundOnline.isEmpty()) {
                EmptyState(Icons.Filled.CheckCircle, "All done. Every song has a year and a genre.")
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    if (foundOnline.isNotEmpty()) {
                        item(key = "online-header") {
                            SectionHeader(
                                if (foundOnline.size == 1) "Found online: check this year" else "Found online: check these ${foundOnline.size} years",
                                action = "All look right",
                                onAction = { vm.confirmOnline(foundOnline.map { it.id }.toSet()) },
                            )
                        }
                        items(foundOnline, key = { "online-" + it.id }) { track -> FoundOnlineRow(vm, track) }
                        if (groups.isNotEmpty()) {
                            item(key = "missing-header") { SectionHeader("Missing a year or genre") }
                        }
                    }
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

/** Where song years come from besides the files: the owner's song list and the online lookup. */
@Composable
private fun SongInfoSources(vm: AppViewModel) {
    val colors = MaterialTheme.colorScheme
    val status = vm.lookupStatus
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(Icons.Filled.Public, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Text(
            buildString {
                val inList = vm.library.count { it.inSongList }
                append(
                    when {
                        vm.songListSize == 0 -> "No song list imported yet."
                        inList == 1 -> "Song list: 1 of your songs is in it."
                        else -> "Song list: $inList of your songs are in it."
                    },
                )
                append("  ")
                append(
                    when {
                        status.paused != null -> "Online lookup: ${status.paused}."
                        status.running -> "Looking up years online: ${status.waiting} to go."
                        status.found + status.notFound > 0 -> "Online lookup: ${status.found} found, ${status.notFound} not found."
                        else -> "Songs with no year are looked up online."
                    },
                )
            },
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (status.paused != null) TextButton(onClick = vm::retryLookup) { Text("Try again") }
    }
}

@Composable
private fun SectionHeader(title: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
            maxLines = 1,
        )
        if (action != null) {
            TextButton(onClick = onAction) {
                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(action, maxLines = 1)
            }
        }
    }
}

/** A year found online: confirm it, or pick the right decade. */
@Composable
private fun FoundOnlineRow(vm: AppViewModel, track: Track) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(track.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(track.artist, track.album).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            "${track.year ?: "?"} · ${track.decade.label}",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        OutlinedButton(onClick = { vm.confirmOnline(setOf(track.id)) }) {
            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Right", maxLines = 1)
        }
        DropdownButton(
            label = "Change",
            options = Decade.known,
            optionLabel = { it.label },
            onSelect = { vm.changeInfo(setOf(track.id), InfoChange(it), null) },
        )
    }
    HorizontalDivider()
}
