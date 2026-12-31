package io.github.greeeny101.musicplayer.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.TabletAndroid
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.greeeny101.musicplayer.audio.LoudnessScanner
import io.github.greeeny101.musicplayer.companion.SongListStatus
import io.github.greeeny101.musicplayer.data.appVersion
import io.github.greeeny101.musicplayer.library.SongListUpdate
import io.github.greeeny101.musicplayer.model.formatAgo
import io.github.greeeny101.musicplayer.model.formatDb
import io.github.greeeny101.musicplayer.model.formatWhen
import io.github.greeeny101.musicplayer.screen.Dimming
import io.github.greeeny101.musicplayer.ui.AppViewModel
import io.github.greeeny101.musicplayer.ui.fixinfo.CheckSongListButton
import io.github.greeeny101.musicplayer.ui.fixinfo.SongListDetailsDialog
import io.github.greeeny101.musicplayer.ui.fixinfo.SongListWarning
import io.github.greeeny101.musicplayer.ui.fixinfo.rememberNow
import io.github.greeeny101.musicplayer.ui.pin.PinDialog
import io.github.greeeny101.musicplayer.ui.youtube.PhoneLinkDialog
import io.github.greeeny101.musicplayer.ui.components.Panel
import io.github.greeeny101.musicplayer.ui.components.SectionLabel
import java.util.Locale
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
                YouTubeKeySection(vm, onHelp = { showKeyHelp = true })
            }
            SettingsPanel("YouTube account", Icons.Filled.AccountCircle) { GoogleAccountSection(vm) }
            SettingsPanel("Song list", Icons.Filled.Sync) { SongListSection(vm) }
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
            SettingsPanel("Phone link", Icons.Filled.PhoneAndroid) {
                OutlinedButton(onClick = { vm.openPhoneLink() }) { Text("Show the QR code") }
                Hint("Staff scan it once to add songs, skip and upload from their phones.")
            }
            SettingsPanel("Appearance", Icons.Filled.Palette) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Dark theme", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(checked = vm.darkTheme, onCheckedChange = vm::changeTheme)
                }
            }
            SettingsPanel("Screen", Icons.Filled.Brightness6) {
                LabeledSlider(
                    label = "Dim to",
                    valueText = if (s.dimPercent >= Dimming.OFF) "Don't dim" else "${s.dimPercent}%",
                    value = s.dimPercent.toFloat(),
                    range = Dimming.LEAST.toFloat()..Dimming.OFF.toFloat(),
                    steps = 8,
                    onChange = { vm.chooseDim((it / 10).roundToInt() * 10) },
                )
                Hint("Saves the battery: the screen dims after 5 minutes without a touch, but not during a YouTube video. A touch brings the light back.")
            }
            SettingsPanel("Number one on a date", Icons.Filled.EmojiEvents) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Also show the weeks either side", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(
                        checked = s.numberOneNeighbours,
                        onCheckedChange = { vm.updateSettings(s.copy(numberOneNeighbours = it)) },
                    )
                }
                Hint("Off: only that week's number one. On: the ones just before and after too. On the tablet and the phone page.")
            }
            SettingsPanel("Owner PIN", Icons.Filled.Lock) {
                Text(
                    "Needed to open Settings, delete songs or playlists, keep a playlist out of Everything, and change the EQ for all songs. Unlocking lasts 5 minutes.",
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
            SettingsPanel("This tablet", Icons.Filled.TabletAndroid) {
                OutlinedTextField(
                    value = s.deviceName,
                    onValueChange = { vm.updateSettings(s.copy(deviceName = it)) },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Hint("Its playlists are sent for the song list under this name.")
            }
            SettingsPanel("About", Icons.Filled.Info) {
                val context = LocalContext.current
                val version = remember { appVersion(context) }
                Text("MusicPlayer ${version.orEmpty()}".trim(), style = MaterialTheme.typography.titleMedium)
                UpdateSection(vm)
                Hint(
                    "UK number ones come from Wikipedia's \"List of UK singles chart number ones\" pages (CC BY-SA 4.0), " +
                        "checked for new ones about once a week. US number ones, for dates before the UK chart, come from " +
                        "its \"List of Billboard number-one singles\" pages for 1940 to 1952 (CC BY-SA 4.0).",
                )
            }
        }
    }
    if (vm.phoneLinkShown) PhoneLinkDialog(vm)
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

/** The song list from GitHub (step 9c). The key comes by cable from the Mac, so there's nothing to type here. */
@Composable
private fun SongListSection(vm: AppViewModel) {
    val status = vm.songListStatus
    val update = vm.songListUpdate
    val now = rememberNow()
    var showDetails by remember { mutableStateOf(false) }
    var confirmForget by remember { mutableStateOf(false) }
    val sentAt = vm.playlistsSentAt.values
    val last = update?.let {
        (if (it.source == SongListUpdate.Source.GITHUB) "updated " else "imported by hand ") +
            "${formatWhen(it.at, now)} (${"%,d songs".format(Locale.UK, it.songs)})"
    }
    Text(
        listOfNotNull(if (status.connected) "From GitHub: connected" else "Not connected to GitHub", last).joinToString(" · "),
        style = MaterialTheme.typography.bodyLarge,
    )
    SongListWarning(status, now)
    if (status.connected) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            CheckSongListButton(vm)
            if (update?.changes?.isEmpty == false) TextButton(onClick = { showDetails = true }) { Text("Details", maxLines = 1) }
            TextButton(onClick = { confirmForget = true }, enabled = !status.checking) { Text("Forget key", maxLines = 1) }
        }
        Hint(
            listOfNotNull(
                "Checked once a day while the app is open" + (status.checkedAt?.let { " (last: ${formatAgo(it, now)})" } ?: "") + ".",
                status.expiryDay(now)?.takeIf { status.expiryWarning(now) == null && status.problem != SongListStatus.Problem.KEY_REFUSED }
                    ?.let { "The key works until $it." },
            ).joinToString(" "),
        )
        Hint(
            "This tablet's playlists are sent too, so their songs join the song list." + when (sentAt.size) {
                0 -> ""
                1 -> " 1 sent, ${formatWhen(sentAt.max(), now)}."
                else -> " ${sentAt.size} sent, the last ${formatWhen(sentAt.max(), now)}."
            },
        )
        val songs = vm.songDownloads
        songs.line(now)?.let { Hint(listOfNotNull(it, songs.toDeleteLine()).joinToString(" ")) }
        songs.problem?.takeIf { songs.connected }?.let { Hint("${it.text}.") }
        vm.handAddedSent?.let { sent ->
            val songs = when (sent.songs) {
                null -> "Songs added by hand"
                1 -> "1 song added by hand"
                else -> "${"%,d".format(Locale.UK, sent.songs)} songs added by hand"
            }
            Hint("$songs: sent ${formatWhen(sent.at, now)}, to find their year, genre and cover.")
        }
    } else {
        Hint(
            "The song list is imported by hand: Library › Fix song info › Import song info. To have it come by itself, " +
                "the key is put on this tablet with the Mac, by cable.",
        )
    }
    if (showDetails && update != null) SongListDetailsDialog(update, onDismiss = { showDetails = false })
    if (confirmForget) {
        AlertDialog(
            onDismissRequest = { confirmForget = false },
            title = { Text("Forget the GitHub key?") },
            text = { Text("The song list on the tablet stays, but new ones have to be imported by hand, and playlists aren't sent, until a key is put on again with the Mac.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.forgetSongListKey()
                    confirmForget = false
                }) { Text("Forget") }
            },
            dismissButton = { TextButton(onClick = { confirmForget = false }) { Text("Keep it") } },
        )
    }
}

/** The bar owner's Google account, only for reading their playlists (step 6e). Google's own screens do the signing in. */
@Composable
private fun GoogleAccountSection(vm: AppViewModel) {
    val account = vm.googleAccount
    var confirmSignOut by remember { mutableStateOf(false) }
    Text(if (account.signedIn) "Signed in as ${account.name}" else "Nobody is signed in", style = MaterialTheme.typography.bodyLarge)
    val problem = vm.signInProblem ?: "Google wants you to sign in again. Until then Private playlists aren't checked for changes.".takeIf { account.signInAgain }
    if (problem != null) {
        Text(problem, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!account.signedIn || account.signInAgain) {
            Button(onClick = vm::signInToGoogle, enabled = !vm.googleBusy) {
                Text(if (account.signedIn) "Sign in again" else "Sign in with Google", maxLines = 1)
            }
        }
        if (account.signedIn) OutlinedButton(onClick = { confirmSignOut = true }, enabled = !vm.googleBusy) { Text("Sign out", maxLines = 1) }
        if (vm.googleBusy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
    }
    Hint(
        if (account.signedIn) {
            "Playlists › Import YouTube link lists this account's playlists, Private ones and Liked videos too. MusicPlayer can only look, never change anything."
        } else {
            "Only needed for the owner's Private playlists and Liked videos. MusicPlayer can only look, never change anything. " +
                "Public and Unlisted playlists work without it."
        },
    )
    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text("Sign out of Google?") },
            text = { Text("The playlists already on this tablet stay and keep playing, but Private ones aren't checked for changes any more.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.signOutOfGoogle()
                    confirmSignOut = false
                }) { Text("Sign out") }
            },
            dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text("Stay signed in") } },
        )
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * The key for YouTube search. Once saved only its last 4 characters are shown, so it can't be read off the
 * screen (or a photo of it); Replace types a new one. While typing, the eye shows the key to check it
 * (hidden again after Save or Cancel).
 */
@Composable
private fun YouTubeKeySection(vm: AppViewModel, onHelp: () -> Unit) {
    var typing by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    val ending = vm.youTubeKeyEnding
    if (ending != null && !typing) {
        Text("Key saved, ending …$ending", style = MaterialTheme.typography.bodyLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { vm.testYouTubeKey() }, enabled = !vm.testingKey) {
                if (vm.testingKey) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text("Test key", maxLines = 1)
            }
            OutlinedButton(onClick = { typed = ""; showKey = false; typing = true }) { Text("Replace", maxLines = 1) }
            TextButton(onClick = { confirmRemove = true }) { Text("Remove", maxLines = 1) }
        }
        Hint("Searches left today: about ${vm.searchesLeft} (Google's day starts again at ${vm.resetTime()}).")
    } else {
        OutlinedTextField(
            value = typed,
            onValueChange = { typed = it },
            label = { Text("YouTube API key") },
            // Shown, it wraps, so the whole key (39 characters) can be checked at once.
            singleLine = !showKey,
            maxLines = if (showKey) 3 else 1,
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            // A password field even while shown, so the keyboard doesn't learn or suggest the key.
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Done,
            ),
            // Shown in a fixed-width font, where 0 and O or l and 1 are easier to tell apart.
            textStyle = if (showKey) LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace) else LocalTextStyle.current,
            trailingIcon = {
                IconButton(onClick = { showKey = !showKey }) {
                    Icon(
                        if (showKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (showKey) "Hide the key" else "Show the key",
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    vm.saveYouTubeKey(typed)
                    typed = ""
                    showKey = false
                    typing = false
                },
                enabled = typed.isNotBlank(),
            ) { Text("Save and test", maxLines = 1) }
            if (typing) TextButton(onClick = { typed = ""; showKey = false; typing = false }) { Text("Cancel", maxLines = 1) }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Only needed for search (about 100 a day). Pasted links work without it.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onHelp) { Text("How to get a key") }
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove the YouTube key?") },
            text = { Text("Search stops working until a key is typed in again. Pasted links keep working.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.removeYouTubeKey()
                    confirmRemove = false
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Keep it") } },
        )
    }
}

@Composable
private fun KeyHelpDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Getting a YouTube API key") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("It's free, needs no card and takes about 5 minutes on a computer. Sign in to Google, then:")
                Text("1. Go to console.cloud.google.com/projectcreate, name the project \"MusicPlayer\" and click Create.")
                Text("2. Go to console.cloud.google.com/apis/library/youtube.googleapis.com and click Enable.")
                Text("3. Go to console.cloud.google.com/apis/credentials and choose Create credentials › API key.")
                Text("4. In the form, choose YouTube Data API v3 under API restrictions. Leave the service account box unticked and Application restrictions on None, then click Create.")
                Text("5. Copy the key into a password manager, then type it in here.")
                Text(
                    "Google allows 100 searches a day, starting again at midnight in California. Never post the key in a chat or a photo.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
