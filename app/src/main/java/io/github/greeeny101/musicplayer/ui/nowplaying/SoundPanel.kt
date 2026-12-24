package io.github.greeeny101.musicplayer.ui.nowplaying

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
 * this song" (anyone can save or forget a song's sound; decided 2026-12-19). The All songs side holds the
 * EQ under every tablet song (owner PIN; a song's own EQ adds on top; decided 2026-12-23).
 */
@Composable
fun SoundPanel(vm: AppViewModel, onDismiss: () -> Unit) {
    val track = vm.current?.track
    val colors = MaterialTheme.colorScheme
    val allSongs = vm.editingAllSongsEq
    // It always opens on This song.
    DisposableEffect(Unit) { onDispose { vm.chooseEqSide(false) } }
    PanelDialog(
        title = if (allSongs) "EQ for every song" else "This song: ${track?.title ?: "nothing playing"}",
        icon = Icons.Filled.Equalizer,
        onDismiss = onDismiss,
        width = 880.dp,
        headerExtra = { EqSideSwitch(allSongs, allSongsOn = vm.allSongsEqOn, unlocked = vm.isUnlocked, onChoose = vm::chooseEqSide) },
    ) {
        if (allSongs) {
            Text(
                "Shapes every song from the tablet. A song's own EQ adds on top. YouTube songs aren't changed.",
                style = MaterialTheme.typography.bodyLarge,
            )
            EqFaders(vm, colors.primary, describe = "for all songs")
            QuickPresets(vm)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Saved as you go. Anyone can still change a song's own EQ on This song.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onDismiss) { Text("Close") }
            }
            return@PanelDialog
        }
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

        if (vm.allSongsEqOn) {
            Text(
                "The All songs EQ is on as well: this song's EQ adds to it.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
        }
        EqFaders(vm, colors.secondary, describe = "for this song")
        QuickPresets(vm)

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

/** This song / All songs. All songs shows a lock until the owner PIN is in, and a dot while it isn't flat. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EqSideSwitch(allSongs: Boolean, allSongsOn: Boolean, unlocked: Boolean, onChoose: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    // A fixed width and no tick: the tick's room came out of the labels, cutting them short.
    SingleChoiceSegmentedButtonRow(
        Modifier
            .padding(start = 12.dp)
            .width(340.dp),
    ) {
        SegmentedButton(
            selected = !allSongs,
            onClick = { onChoose(false) },
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            icon = {},
            label = { Text("This song", maxLines = 1) },
        )
        SegmentedButton(
            selected = allSongs,
            onClick = { onChoose(true) },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            icon = {},
            label = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("All songs", maxLines = 1)
                    if (allSongsOn) {
                        Spacer(Modifier.width(6.dp))
                        Badge(containerColor = colors.primary)
                    }
                    if (!unlocked) {
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.Filled.Lock, contentDescription = "needs the owner PIN", modifier = Modifier.size(16.dp))
                    }
                }
            },
        )
    }
}

/** The 10 faders of the side shown. */
@Composable
private fun EqFaders(vm: AppViewModel, color: Color, describe: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(250.dp),
    ) {
        EQ_BAND_LABELS.forEachIndexed { index, label ->
            val db = vm.shownEq[index]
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
                    contentDescription = "$label hertz, $describe",
                    bipolar = true,
                    color = color,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                )
                Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun QuickPresets(vm: AppViewModel) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Quick", style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(72.dp))
        AppViewModel.EQ_PRESETS.forEach { (name, values) ->
            AssistChip(onClick = { vm.applyEqPreset(values) }, label = { Text(name) })
        }
    }
}
