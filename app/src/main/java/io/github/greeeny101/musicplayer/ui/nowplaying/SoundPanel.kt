package io.github.greeeny101.musicplayer.ui.nowplaying

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.greeeny101.musicplayer.model.EQ_BAND_LABELS
import io.github.greeeny101.musicplayer.model.formatDb
import io.github.greeeny101.musicplayer.model.formatTrim
import io.github.greeeny101.musicplayer.ui.AppViewModel
import io.github.greeeny101.musicplayer.ui.components.PanelDialog
import io.github.greeeny101.musicplayer.ui.components.VerticalFader

/** Volume and 10-band EQ for the song that's playing now. */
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
        if (track == null || track.isYouTube) {
            Text(
                "YouTube songs can't be adjusted here. Use the main volume slider instead.",
                style = MaterialTheme.typography.bodyLarge,
            )
            return@PanelDialog
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Volume", style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(72.dp))
            listOf(-6, -3, 0, 3).forEach { db ->
                FilterChip(selected = vm.songTrimDb == db, onClick = { vm.setTrim(db) }, label = { Text(formatTrim(db)) })
            }
            Spacer(Modifier.weight(1f))
            Text(
                "Resets at the next song unless you tap Remember",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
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

        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = vm::rememberSoundForSong) {
                Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Remember for this song")
            }
            Text(
                "Test version: the volume buttons work; the EQ and Remember start working in phase 4.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 16.dp),
            )
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    }
}
