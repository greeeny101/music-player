package io.github.greeeny101.musicplayer.ui.playlists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.formatDuration
import io.github.greeeny101.musicplayer.ui.AppViewModel
import io.github.greeeny101.musicplayer.ui.components.ArtworkTile
import io.github.greeeny101.musicplayer.ui.components.PanelDialog

/** ⋮ › Choose video… (step 6c): YouTube's results for a playlist song, to pick the one it plays. */
@Composable
fun ChooseVideoDialog(vm: AppViewModel, choose: AppViewModel.ChooseVideo) {
    val song = choose.song
    val heading = listOf(song.artist, song.title).filter { it.isNotBlank() }.joinToString(" - ")
    PanelDialog(title = "Choose a video: $heading", icon = Icons.Filled.VideoLibrary, onDismiss = vm::closeChooseVideo, width = 820.dp) {
        val results = choose.results
        when {
            results == null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(Modifier.size(24.dp))
                Text("Searching YouTube…", style = MaterialTheme.typography.bodyLarge)
            }
            choose.problem != null -> Text(choose.problem, style = MaterialTheme.typography.bodyLarge)
            else -> {
                Text(
                    "Tap Use this on the right video. The song plays it from then on, in this playlist.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column {
                    results.forEachIndexed { i, video ->
                        if (i > 0) HorizontalDivider()
                        VideoRow(video, onUse = { vm.useVideo(video) })
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoRow(track: Track, onUse: () -> Unit) {
    val video = track.video ?: return
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box {
            ArtworkTile(
                seed = track.id,
                modifier = Modifier
                    .width(120.dp)
                    .height(68.dp),
                coverUrl = video.thumbnailUrl,
                artSizePx = 240,
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(track.artist.takeIf { it.isNotBlank() }, track.durationSec.takeIf { it > 0 }?.let(::formatDuration))
                    .joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Button(onClick = onUse) { Text("Use this", maxLines = 1) }
    }
}
