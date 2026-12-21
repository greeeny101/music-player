package io.github.greeeny101.musicplayer.ui.playlists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.greeeny101.musicplayer.ui.AppViewModel
import io.github.greeeny101.musicplayer.youtube.SearchAllowance
import io.github.greeeny101.musicplayer.playlists.YouTubePlaylists
import io.github.greeeny101.musicplayer.ui.components.PanelDialog

/** Whichever import question or summary is waiting (step 6c). */
@Composable
fun ImportDialogs(vm: AppViewModel) {
    vm.importPick?.let { ImportPickDialog(vm, it) }
    vm.importClash?.let { ImportClashDialog(vm, it) }
    vm.importSummary?.let { ImportSummaryDialog(vm, it) }
}

private fun songs(n: Int) = if (n == 1) "1 song" else "%,d songs".format(n)

/** A file with several playlists in it (Tune My Music's CSV): pick one. */
@Composable
private fun ImportPickDialog(vm: AppViewModel, pick: AppViewModel.ImportPick) {
    var chosen by remember(pick) { mutableStateOf(pick.playlists.first()) }
    PanelDialog(title = "Which playlist from \"${pick.fileName}\"?", icon = Icons.Filled.FolderOpen, onDismiss = vm::cancelImport, width = 640.dp) {
        Column {
            pick.playlists.forEach { list ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .selectable(selected = list == chosen, role = Role.RadioButton, onClick = { chosen = list }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = list == chosen, onClick = null, modifier = Modifier.padding(horizontal = 12.dp))
                    Text(
                        list.name,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        songs(list.songs.size),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            TextButton(onClick = vm::cancelImport) { Text("Cancel") }
            Spacer(Modifier.width(8.dp))
            Button(onClick = { vm.choosePlaylistToImport(chosen) }) { Text("Import") }
        }
    }
}

/** The playlist's name is already on the tablet. */
@Composable
private fun ImportClashDialog(vm: AppViewModel, clash: AppViewModel.ImportClash) {
    val name = clash.existing.name
    PanelDialog(title = "\"$name\" is already on this tablet", icon = Icons.AutoMirrored.Filled.PlaylistAdd, onDismiss = vm::cancelImport, width = 640.dp) {
        Text(
            "Replace its songs with the file's ${songs(clash.imported.songs.size)}, or keep both? " +
                "Replacing keeps its name and its Keep out of Everything setting.",
            style = MaterialTheme.typography.bodyLarge,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = vm::cancelImport) { Text("Cancel") }
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = { vm.settleImportClash(replace = false) }) { Text("Keep both") }
            Button(onClick = { vm.settleImportClash(replace = true) }) { Text("Replace") }
        }
    }
}

/** What the import did. */
@Composable
private fun ImportSummaryDialog(vm: AppViewModel, summary: AppViewModel.ImportSummary) {
    val r = summary.result
    val title = if (summary.replaced) "Updated \"${summary.name}\"" else "Imported \"${summary.name}\""
    PanelDialog(title = title, icon = Icons.AutoMirrored.Filled.PlaylistAdd, onDismiss = { vm.closeImportSummary(openIt = false) }, width = 640.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Line("${songs(r.onTablet)} on this tablet")
            if (r.fromFile > 0) Line("${songs(r.fromFile)} from YouTube links in the file")
            if (r.fromSongList > 0) Line("${songs(r.fromSongList)} from your song list's YouTube videos")
            if (summary.lookedForBefore > 0) {
                Line("${songs(summary.lookedForBefore)} already looked for on YouTube, kept as before")
            }
            if (summary.toFind > 0) {
                Line("${songs(summary.toFind)} to find on YouTube when ${if (summary.toFind == 1) "it comes" else "they come"} up")
                Text(
                    "Each is searched for once, using up to ${SearchAllowance.FINDS_AFTER_IMPORT} of the day's searches for the next " +
                        "${SearchAllowance.IMPORT_DAYS} days, then ${SearchAllowance.FINDS_A_DAY} a day, so staff always have some left. " +
                        "A song YouTube doesn't have is marked Not on YouTube; ⋮ › Choose video… picks one by hand.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp),
                )
            }
            if (r.repeats > 0) {
                Text(
                    if (r.repeats == 1) {
                        "1 song was already in it (the same song twice, or another version of it), so it's in it once."
                    } else {
                        "${songs(r.repeats)} were already in it (the same song twice, or another version of it), so each is in it once."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = { vm.closeImportSummary(openIt = true) }) { Text("Open playlist") }
            Spacer(Modifier.width(8.dp))
            Button(onClick = { vm.closeImportSummary(openIt = false) }) { Text("Done") }
        }
    }
}

@Composable
private fun Line(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp))
}

// ---------------------------------------------------------------- YouTube playlists (step 6d)

/** The YouTube import's question or summary, on whichever screen the import started (Playlists or YouTube). */
@Composable
fun YouTubeImportDialogs(vm: AppViewModel) {
    vm.youTubeClash?.let { YouTubeClashDialog(vm, it) }
    vm.youTubeImportSummary?.let { YouTubeSummaryDialog(vm, it) }
}

/** Imported before (Update it), or its name is taken (Replace or Keep both). */
@Composable
private fun YouTubeClashDialog(vm: AppViewModel, clash: AppViewModel.YouTubeClash) {
    val name = clash.existing.name
    val count = songs(clash.ready.converted.entries.size)
    PanelDialog(
        title = if (clash.sameList) "This playlist is already on the tablet" else "\"$name\" is already on this tablet",
        icon = Icons.AutoMirrored.Filled.PlaylistAdd,
        onDismiss = vm::cancelYouTubeImport,
        width = 640.dp,
    ) {
        Text(
            if (clash.sameList) {
                "It was imported before as \"$name\". Update it from YouTube? Songs new on YouTube are added at the end and " +
                    "songs removed there are taken out; the tablet's order and its own changes stay."
            } else {
                "Replace its songs with the YouTube playlist's $count, or keep both? " +
                    "Replacing keeps its name and its Keep out of Everything setting."
            },
            style = MaterialTheme.typography.bodyLarge,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = vm::cancelYouTubeImport) { Text("Cancel") }
            Spacer(Modifier.weight(1f))
            if (clash.sameList) {
                Button(onClick = { vm.settleYouTubeClash(replace = true) }) { Text("Update") }
            } else {
                OutlinedButton(onClick = { vm.settleYouTubeClash(replace = false) }) { Text("Keep both") }
                Button(onClick = { vm.settleYouTubeClash(replace = true) }) { Text("Replace") }
            }
        }
    }
}

@Composable
private fun YouTubeSummaryDialog(vm: AppViewModel, summary: AppViewModel.YouTubeImportSummary) {
    val title = if (summary.replaced) "Replaced \"${summary.name}\"" else "Imported \"${summary.name}\""
    PanelDialog(title = title, icon = Icons.AutoMirrored.Filled.PlaylistAdd, onDismiss = { vm.closeYouTubeImportSummary(openIt = false) }, width = 640.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(songs(summary.songs), style = MaterialTheme.typography.titleMedium)
            if (summary.onTablet > 0) Line("${summary.onTablet} on this tablet")
            Line("${summary.songs - summary.onTablet} from YouTube")
            if (summary.longVideos > 0) {
                Line(
                    if (summary.longVideos == 1) {
                        "1 long video (over 15 minutes): it only plays when chosen"
                    } else {
                        "${summary.longVideos} long videos (over 15 minutes): they only play when chosen"
                    },
                )
            }
            val left = listOfNotNull(
                summary.leftOut[YouTubePlaylists.Status.PRIVATE_OR_DELETED]?.let { "$it private or deleted" },
                summary.leftOut[YouTubePlaylists.Status.NOT_EMBEDDABLE]?.let { "$it that can't play in other apps" },
                summary.leftOut[YouTubePlaylists.Status.BLOCKED_HERE]?.let { "$it blocked in this country" },
            )
            if (left.isNotEmpty()) Text("Left out: " + left.joinToString(", "), style = MaterialTheme.typography.bodyLarge)
            if (summary.repeats > 0) {
                Text(
                    if (summary.repeats == 1) "1 video was in it twice, so it's in it once." else "${summary.repeats} videos were in it twice, so each is in it once.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "The tablet checks this playlist on YouTube once a day, and shows an Update button when it has changed.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = { vm.closeYouTubeImportSummary(openIt = true) }) { Text("Open playlist") }
            Spacer(Modifier.width(8.dp))
            Button(onClick = { vm.closeYouTubeImportSummary(openIt = false) }) { Text("Done") }
        }
    }
}
