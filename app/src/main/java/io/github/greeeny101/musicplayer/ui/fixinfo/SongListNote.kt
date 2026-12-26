package io.github.greeeny101.musicplayer.ui.fixinfo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.greeeny101.musicplayer.companion.SongListStatus
import io.github.greeeny101.musicplayer.library.SongListChanges
import io.github.greeeny101.musicplayer.library.SongListUpdate
import io.github.greeeny101.musicplayer.model.formatAgo
import io.github.greeeny101.musicplayer.model.formatWhen
import io.github.greeeny101.musicplayer.ui.AppViewModel
import io.github.greeeny101.musicplayer.ui.components.PanelDialog
import kotlinx.coroutines.delay

/** The time, moving on every half minute, for "10 min ago". */
@Composable
fun rememberNow(): Long = produceState(System.currentTimeMillis()) {
    while (true) {
        delay(30_000)
        value = System.currentTimeMillis()
    }
}.value

/**
 * When the song list was last updated and what changed (step 9c). Here and in Settings only: Now Playing isn't
 * interrupted (decided 2026-12-22). Nothing until there's a key or a list has been imported.
 */
@Composable
fun SongListNote(vm: AppViewModel) {
    val status = vm.songListStatus
    val update = vm.songListUpdate
    if (!status.connected && update == null) return
    val now = rememberNow()
    var showDetails by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(Icons.Filled.Sync, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Column(Modifier.weight(1f)) {
            Text(
                when {
                    update == null -> "The song list comes from GitHub."
                    update.source == SongListUpdate.Source.GITHUB -> "Song list updated ${formatWhen(update.at, now)} from GitHub: ${update.summary()}."
                    else -> "Song list imported by hand ${formatWhen(update.at, now)}: ${update.summary()}."
                } + if (status.connected && status.checkedAt != null) " Checked ${formatAgo(status.checkedAt, now)}." else "",
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            SongListWarning(status, now)
        }
        if (update?.changes?.isEmpty == false) TextButton(onClick = { showDetails = true }) { Text("Details", maxLines = 1) }
        if (status.connected) CheckSongListButton(vm)
    }
    if (showDetails && update != null) SongListDetailsDialog(update, onDismiss = { showDetails = false })
}

/** What's wrong with the last check or with sending playlists, or that the key is about to stop working; else nothing. */
@Composable
fun SongListWarning(status: SongListStatus, now: Long) {
    val problem = status.problem ?: status.sendProblem
    val text = problem?.let { status.problemText(it, now) } ?: status.expiryWarning(now) ?: return
    // No internet or a busy GitHub puts itself right.
    val lasting = problem?.lasting != false
    Text(
        "$text.",
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = if (lasting) FontWeight.Bold else null,
        color = if (lasting) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun CheckSongListButton(vm: AppViewModel) {
    val checking = vm.songListStatus.checking
    OutlinedButton(onClick = vm::checkSongList, enabled = !checking) {
        if (checking) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(if (checking) "Checking…" else "Check now", maxLines = 1)
    }
}

/** Every song the last import added, removed or changed. */
@Composable
fun SongListDetailsDialog(update: SongListUpdate, onDismiss: () -> Unit) {
    val changes = update.changes ?: return
    PanelDialog(title = "What changed in the song list", icon = Icons.AutoMirrored.Filled.QueueMusic, onDismiss = onDismiss, width = 760.dp) {
        LazyColumn(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 440.dp),
        ) {
            songs("Added", changes.added)
            songs("Removed", changes.removed)
            changed("Years changed", changes.years, none = "no year")
            changed("Genres changed", changes.genres, none = "no genre")
        }
    }
}

private fun LazyListScope.songs(title: String, songs: List<SongListChanges.Song>) {
    if (songs.isEmpty()) return
    item { DetailsHeading(title, songs.size) }
    items(songs) { DetailsRow(it, null) }
}

private fun LazyListScope.changed(title: String, songs: List<SongListChanges.Change>, none: String) {
    if (songs.isEmpty()) return
    item { DetailsHeading(title, songs.size) }
    items(songs) { DetailsRow(it.song, "${it.from ?: none} → ${it.to ?: none}") }
}

@Composable
private fun DetailsHeading(title: String, count: Int) {
    Text(
        "$title ($count)",
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun DetailsRow(song: SongListChanges.Song, change: String?) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            listOfNotNull(song.title, song.artist).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (change != null) Text(change, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
