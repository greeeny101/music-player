package io.github.greeeny101.musicplayer.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.greeeny101.musicplayer.model.formatAgo
import io.github.greeeny101.musicplayer.model.formatWhen
import io.github.greeeny101.musicplayer.ui.AppViewModel
import io.github.greeeny101.musicplayer.ui.components.PanelDialog
import io.github.greeeny101.musicplayer.ui.fixinfo.rememberNow

/** New versions of MusicPlayer, in Settings › About. */
@Composable
internal fun UpdateSection(vm: AppViewModel) {
    val status = vm.updateStatus
    val now = rememberNow()
    val context = LocalContext.current
    val small = MaterialTheme.typography.bodySmall
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Text(status.text, style = MaterialTheme.typography.bodyMedium)
    status.problem?.let { Text(it, style = small, color = MaterialTheme.colorScheme.error) }
    val times = listOfNotNull(
        status.updatedAt?.let { "Updated ${formatWhen(it, now)}." },
        status.checkedAt?.let { "Checked ${formatAgo(it, now)}." },
    )
    if (times.isNotEmpty()) Text(times.joinToString(" "), style = small, color = quiet)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        // First, on the left: the floating video can cover the right of the page.
        if (status.ready != null) Button(onClick = vm::showUpdate, enabled = status.working == null) { Text("Update now", maxLines = 1) }
        OutlinedButton(onClick = vm::checkForUpdate, enabled = status.working == null) { Text("Check now", maxLines = 1) }
    }
    if (!status.mayInstall) {
        Permission("To update by itself, MusicPlayer needs Android's \"Install unknown apps\".") {
            context.openSettings(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
        }
    }
    if (!status.mayReopen) {
        Permission("To open again after an update, it needs Android's \"Appear on top\".") {
            context.openSettings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
        }
    }
}

@Composable
private fun Permission(text: String, onAllow: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
        TextButton(onClick = onAllow) { Text("Allow…", maxLines = 1) }
    }
}

private fun Context.openSettings(action: String) {
    try {
        startActivity(Intent(action, Uri.parse("package:$packageName")))
    } catch (_: ActivityNotFoundException) {
        startActivity(Intent(Settings.ACTION_SETTINGS))
    }
}

/** "A new version is ready", from Settings or the top bar's sign. No PIN (decided 2026-12-27). */
@Composable
fun UpdateDialog(vm: AppViewModel) {
    val info = vm.updateStatus.ready ?: return
    PanelDialog("A new version is ready", Icons.Filled.SystemUpdate, onDismiss = vm::hideUpdate, width = 560.dp) {
        Text(info.versionName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (info.notes.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                info.notes.forEach { Text("•  $it", style = MaterialTheme.typography.bodyLarge) }
            }
        }
        Text(
            "The music stops for about a minute. Playlists and settings are kept.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            TextButton(onClick = vm::hideUpdate) { Text("Later", maxLines = 1) }
            Button(onClick = vm::updateNow) { Text("Update now", maxLines = 1) }
        }
    }
}
