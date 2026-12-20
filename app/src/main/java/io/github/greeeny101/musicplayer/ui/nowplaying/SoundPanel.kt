package io.github.greeeny101.musicplayer.ui.nowplaying

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.greeeny101.musicplayer.model.EQ_BAND_LABELS
import io.github.greeeny101.musicplayer.model.formatDb
import io.github.greeeny101.musicplayer.model.formatTrim
import io.github.greeeny101.musicplayer.ui.AppViewModel
import io.github.greeeny101.musicplayer.ui.components.PanelDialog
import io.github.greeeny101.musicplayer.ui.components.VerticalFader

/**
 * Volume and 10-band EQ for the song playing now, how much auto-level changed it, and "Remember for
 * this song" (anyone can save or forget a song's sound; decided 2026-12-19).
 */
@Composable
fun SoundPanel(vm: AppViewModel, onDismiss: () -> Unit) {
    val track = vm.current?.track
    val colors = MaterialTheme.colorScheme
    PanelDialog(
        title = "This song: ${track?.title ?: "nothing playing"}",
        icon = Icons.Filled.Equalizer,
        onDismiss = onDismiss,
        width = 880.dp,
    ) {
        if (track == null) {
            Text("Nothing is playing.", style = MaterialTheme.typography.bodyLarge)
            return@PanelDialog
        }
        if (track.isYouTube) {
            // YouTube's sound plays in its own player, out of reach of the app's EQ, auto-level and limiter.
            Text(
                "YouTube songs don't go through the EQ, auto-level or limiter. They can be turned down for this song, " +
                    "or use the main VOLUME fader.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Volume", style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(72.dp))
                listOf(-9, -6, -3, 0).forEach { db ->
                    FilterChip(selected = vm.songTrimDb == db, onClick = { vm.setTrim(db) }, label = { Text(formatTrim(db)) })
                }
            }
            return@PanelDialog
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Volume", style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(72.dp))
            listOf(-6, -3, 0, 3, 6).forEach { db ->
                FilterChip(selected = vm.songTrimDb == db, onClick = { vm.setTrim(db) }, label = { Text(formatTrim(db)) })
            }
            Spacer(Modifier.weight(1f))
            Text(
                vm.autoLevelText,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Row(
            Modifier
                .fillMaxWidth()
                .height(250.dp),
        ) {
            EQ_BAND_LABELS.forEachIndexed { index, label ->
                val db = vm.eqBands[index]
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(formatDb(db), style = MaterialTheme.typography.labelMedium)
                    VerticalFader(
                        value = (db + 12f) / 24f,
                        onValueChange = { vm.setEqBand(index, it * 24f - 12f) },
                        contentDescription = "$label hertz",
                        bipolar = true,
                        color = colors.secondary,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                    )
                    Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Quick", style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(72.dp))
            AppViewModel.EQ_PRESETS.forEach { (name, values) ->
                AssistChip(onClick = { vm.applyEqPreset(values) }, label = { Text(name) })
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = vm::rememberSoundForSong, enabled = !vm.usingRememberedSound) {
                Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Remember for this song", maxLines = 1)
            }
            if (vm.hasSavedSound) {
                OutlinedButton(onClick = vm::forgetSoundForSong) {
                    Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Forget saved sound", maxLines = 1)
                }
            }
            Text(
                when {
                    vm.usingRememberedSound -> "This song always starts with this sound"
                    vm.hasSavedSound -> "Changed from the saved sound: tap Remember to keep it"
                    else -> "Resets at the next song unless you tap Remember"
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
            )
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    }
}
