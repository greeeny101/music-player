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
import io.github.greeeny101.musicplayer.audio.LoudnessScanner
import io.github.greeeny101.musicplayer.model.formatDb
import io.github.greeeny101.musicplayer.ui.AppViewModel
import io.github.greeeny101.musicplayer.ui.pin.PinDialog
import io.github.greeeny101.musicplayer.ui.components.Panel
import io.github.greeeny101.musicplayer.ui.components.SectionLabel
import kotlin.math.roundToInt

/** Owner-only settings (behind the PIN). */
@Composable
fun SettingsScreen(vm: AppViewModel) {
    val s = vm.settings
    var showKeyHelp by remember { mutableStateOf(false) }
    var showChangePin by remember { mutableStateOf(false) }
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
                MeasuringProgress(vm.loudnessProgress)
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
                Hint("For the random mix. Requests, and playlists played in order, can repeat sooner.")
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
                if (vm.pinIsDefault) {
                    Text(
                        "The PIN is still 0000, which staff could guess. Change it to one only you know.",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showChangePin = true }) {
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
                Text(
                    "MusicPlayer 0.4.0, test version. Playing your songs, the mix, presets, playlists and the sound " +
                        "settings work. Still to come: YouTube (phase 5), importing playlists (phase 6) and transfers (phase 7).",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
    if (showKeyHelp) KeyHelpDialog(onDismiss = { showKeyHelp = false })
    if (showChangePin) {
        ChangePinDialogs(
            onChosen = {
                vm.changePin(it)
                showChangePin = false
            },
            onDismiss = { showChangePin = false },
        )
    }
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

/** Each song is measured once, in the background, for auto-level. */
@Composable
private fun MeasuringProgress(p: LoudnessScanner.Progress) {
    if (p.total == 0) return
    HorizontalDivider(Modifier.padding(vertical = 4.dp))
    Text(
        if (p.done) {
            "All ${p.total} songs are measured for auto-level."
        } else {
            "Measuring songs for auto-level: ${p.measured} of ${p.total} done" +
                (p.msLeft?.let { " · about ${minutes(it)} left" } ?: "")
        },
        style = MaterialTheme.typography.bodyLarge,
    )
    if (!p.done) {
        LinearProgressIndicator(progress = { p.measured / p.total.toFloat() }, modifier = Modifier.fillMaxWidth())
        Hint("It runs while the app is open, even during music, and makes no sound. Songs not measured yet play as they are.")
    }
    if (p.failed > 0) Hint("${p.failed} couldn't be measured, so they play as they are.")
}

private fun minutes(ms: Long): String {
    val min = (ms / 60_000.0).roundToInt()
    return if (min < 1) "less than a minute" else "$min min"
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

/** The new PIN is typed twice, so a slip of the finger can't lock the owner out. */
@Composable
private fun ChangePinDialogs(onChosen: (String) -> Unit, onDismiss: () -> Unit) {
    var first by remember { mutableStateOf<String?>(null) }
    val chosen = first
    if (chosen == null) {
        PinDialog(
            title = "New PIN",
            reason = "Type the new 4-digit owner PIN",
            onSubmit = {
                first = it
                true
            },
            onDismiss = onDismiss,
        )
    } else {
        // A new key so the keypad starts empty for the second go.
        key(chosen) {
            PinDialog(
                title = "New PIN",
                reason = "Type the new PIN again to check it",
                wrongText = "That didn't match, try again",
                onSubmit = { second ->
                    if (second == chosen) onChosen(second)
                    second == chosen
                },
                onDismiss = onDismiss,
            )
        }
    }
}
