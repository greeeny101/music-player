package io.github.greeeny101.musicplayer.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.greeeny101.musicplayer.model.formatDb
import io.github.greeeny101.musicplayer.prototype.PrototypeViewModel
import io.github.greeeny101.musicplayer.ui.components.Panel
import io.github.greeeny101.musicplayer.ui.components.SectionLabel
import kotlin.math.roundToInt

/** Owner-only settings (behind the PIN). */
@Composable
fun SettingsScreen(vm: PrototypeViewModel) {
    val s = vm.settings
    var showKeyHelp by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxSize()
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingsPanel("YouTube", Icons.Filled.OndemandVideo) {
                OutlinedTextField(
                    value = s.youTubeApiKey,
                    onValueChange = { vm.updateSettings(s.copy(youTubeApiKey = it.trim())) },
                    label = { Text("YouTube API key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Only needed for search (about 100 a day). Pasted links work without it.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { showKeyHelp = true }) { Text("How to get a key") }
                }
            }
            SettingsPanel("Sound", Icons.Filled.Equalizer) {
                LabeledSlider(
                    label = "Loudness target",
                    valueText = "${formatDb(s.loudnessTargetLufs)} LUFS",
                    value = s.loudnessTargetLufs,
                    range = -20f..-10f,
                    steps = 9,
                    onChange = { vm.updateSettings(s.copy(loudnessTargetLufs = it.roundToInt().toFloat())) },
                )
                Hint("−14 LUFS is about YouTube's level, so songs from the tablet and YouTube requests sound equally loud.")
                LabeledSlider(
                    label = "Limiter ceiling",
                    valueText = "${formatDb(s.limiterCeilingDb)} dB",
                    value = s.limiterCeilingDb,
                    range = -3f..0f,
                    steps = 5,
                    onChange = { vm.updateSettings(s.copy(limiterCeilingDb = (it * 2).roundToInt() / 2f)) },
                )
                Hint("The limiter stops peaks going above this, so loud songs don't distort the speakers.")
            }
            SettingsPanel("Mix", Icons.Filled.Tune) {
                LabeledSlider(
                    label = "Don't repeat a song within",
                    valueText = "${s.noRepeatHours} h",
                    value = s.noRepeatHours.toFloat(),
                    range = 1f..8f,
                    steps = 6,
                    onChange = { vm.updateSettings(s.copy(noRepeatHours = it.roundToInt())) },
                )
            }
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingsPanel("Appearance", Icons.Filled.Palette) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Dark theme", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(checked = vm.darkTheme, onCheckedChange = vm::changeTheme)
                }
            }
            SettingsPanel("Owner PIN", Icons.Filled.Lock) {
                Text(
                    "Needed to delete songs, open Settings, delete playlists, and send or receive songs. Unlocking lasts 5 minutes.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.announce("In the real app you choose your PIN the first time it opens") }) {
                        Text("Change PIN")
                    }
                    OutlinedButton(onClick = vm::lockNow) { Text("Lock now") }
                }
            }
            SettingsPanel("Transfers", Icons.Filled.Wifi) {
                OutlinedTextField(
                    value = s.deviceName,
                    onValueChange = { vm.updateSettings(s.copy(deviceName = it)) },
                    label = { Text("This tablet's name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Hint("Shown to other tablets on the same Wi-Fi.")
            }
            SettingsPanel("About", Icons.Filled.Info) {
                Text("MusicPlayer 0.1.0: prototype with made-up songs. Nothing is saved yet.", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    if (showKeyHelp) KeyHelpDialog(onDismiss = { showKeyHelp = false })
}

@Composable
private fun SettingsPanel(title: String, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    Panel(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            SectionLabel(title)
        }
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onChange: (Float) -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(valueText, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range, steps = steps)
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun KeyHelpDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Getting a YouTube API key") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("It's free and takes about 5 minutes on a computer:")
                Text("1. Go to console.cloud.google.com and sign in with any Google account.")
                Text("2. Create a project, for example \"Bar music\".")
                Text("3. In APIs & Services › Library, find \"YouTube Data API v3\" and click Enable.")
                Text("4. In APIs & Services › Credentials, choose Create credentials › API key.")
                Text("5. Restrict the key to the YouTube Data API v3, then copy it and paste it here.")
                Text("Google allows about 100 searches a day.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Got it") } },
    )
}
