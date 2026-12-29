package io.github.greeeny101.musicplayer.ui.settings

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.greeeny101.musicplayer.ui.components.Battery
import io.github.greeeny101.musicplayer.ui.components.PanelDialog

/** What to do when the tablet is plugged in but its battery goes down, from the top bar's red sign. */
@Composable
fun BatteryDialog(battery: Battery?, onDismiss: () -> Unit) {
    PanelDialog("The battery is going down", Icons.Filled.BatteryAlert, onDismiss = onDismiss, width = 560.dp) {
        Text(
            "The tablet is plugged in, but it uses more than the charger gives" + (battery?.let { " (${it.percent}% left)" } ?: "") +
                ". If it runs out, the music stops.",
            style = MaterialTheme.typography.bodyLarge,
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                "Use the tablet's own charger, in a wall socket.",
                "Push the cable in at both ends, or try another one.",
                "Turn the screen's brightness down: swipe down from the top of the screen twice.",
            ).forEach { Text("•  $it", style = MaterialTheme.typography.bodyLarge) }
        }
        Text(
            "The sign goes away by itself once the battery is filling up again. That can take a while.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Button(onClick = onDismiss) { Text("Got it", maxLines = 1) }
        }
    }
}
