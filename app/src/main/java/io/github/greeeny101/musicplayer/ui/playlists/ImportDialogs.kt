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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.greeeny101.musicplayer.playlists.Imports
import io.github.greeeny101.musicplayer.ui.AppViewModel
import io.github.greeeny101.musicplayer.ui.components.PanelDialog

/**
 * The import's question or summary (steps 6c and 6d), over whichever screen it started on (Playlists or YouTube).
 * The steps and their words come from [Imports], which the phone page uses too.
 */
@Composable
fun ImportDialogs(vm: AppViewModel) {
    when (val step = vm.importStep) {
        is Imports.Step.Pick -> PickDialog(vm, step)
        is Imports.Step.Clash -> ClashDialog(vm, step)
        is Imports.Step.Done -> SummaryDialog(vm, step.summary)
        else -> Unit
    }
}

/** A file with several playlists in it (Tune My Music's CSV): pick one. */
@Composable
private fun PickDialog(vm: AppViewModel, pick: Imports.Step.Pick) {
    var chosen by remember(pick) { mutableIntStateOf(0) }
    PanelDialog(title = "Which playlist from \"${pick.fileName}\"?", icon = Icons.Filled.FolderOpen, onDismiss = vm::cancelImport, width = 640.dp) {
        Column {
            pick.playlists.forEachIndexed { index, list ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .selectable(selected = index == chosen, role = Role.RadioButton, onClick = { chosen = index }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = index == chosen, onClick = null, modifier = Modifier.padding(horizontal = 12.dp))
                    Text(
                        list.name,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        Imports.count(list.songs.size),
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
            Button(onClick = { vm.pickImport(chosen) }) { Text("Import") }
        }
    }
}

/** The name is already on the tablet (Replace or Keep both), or the same YouTube playlist was imported before (Update). */
@Composable
private fun ClashDialog(vm: AppViewModel, clash: Imports.Step.Clash) {
    PanelDialog(title = clash.title, icon = Icons.AutoMirrored.Filled.PlaylistAdd, onDismiss = vm::cancelImport, width = 640.dp) {
        Text(clash.text, style = MaterialTheme.typography.bodyLarge)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = vm::cancelImport) { Text("Cancel") }
            Spacer(Modifier.weight(1f))
            if (clash.sameList) {
                Button(onClick = { vm.answerImport(replace = true) }) { Text("Update") }
            } else {
                OutlinedButton(onClick = { vm.answerImport(replace = false) }) { Text("Keep both") }
                Button(onClick = { vm.answerImport(replace = true) }) { Text("Replace") }
            }
        }
    }
}

/** What the import did. */
@Composable
private fun SummaryDialog(vm: AppViewModel, summary: Imports.Summary) {
    PanelDialog(title = summary.title, icon = Icons.AutoMirrored.Filled.PlaylistAdd, onDismiss = { vm.closeImportSummary(openIt = false) }, width = 640.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            summary.lines.forEach { line ->
                val type = MaterialTheme.typography
                val muted = MaterialTheme.colorScheme.onSurfaceVariant
                when (line.kind) {
                    Imports.Line.Kind.COUNT -> Text(line.text, style = type.titleMedium)
                    Imports.Line.Kind.ITEM -> Text(line.text, style = type.bodyLarge, modifier = Modifier.padding(start = 16.dp))
                    Imports.Line.Kind.ITEM_NOTE -> Text(line.text, style = type.bodySmall, color = muted, modifier = Modifier.padding(start = 16.dp))
                    Imports.Line.Kind.TEXT -> Text(line.text, style = type.bodyLarge)
                    Imports.Line.Kind.NOTE -> Text(line.text, style = type.bodySmall, color = muted)
                }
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
