package io.github.greeeny101.musicplayer.ui.playlists

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.greeeny101.musicplayer.ui.KeptOutDelete
import io.github.greeeny101.musicplayer.ui.components.LockedLabel
import io.github.greeeny101.musicplayer.ui.components.PanelDialog

/** Before deleting a kept-out playlist: its songs would be let into Everything (decided 2026-12-28). */
@Composable
fun KeptOutDeleteDialog(ask: KeptOutDelete, onAnswer: (removeSongs: Boolean) -> Unit, onKeep: () -> Unit) {
    PanelDialog(title = "Delete \"${ask.name}\"?", icon = Icons.Filled.Delete, onDismiss = onKeep, width = 680.dp) {
        Text(keptOutDeleteText(ask.songs.songs.size), style = MaterialTheme.typography.titleMedium)
        Text(
            removeForGoodText(ask.songs.songs.size, ask.songs.elsewhere),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val one = ask.songs.songs.size == 1
        Button(onClick = onKeep, modifier = Modifier.fillMaxWidth()) { Text("Keep the playlist") }
        OutlinedButton(onClick = { onAnswer(false) }, modifier = Modifier.fillMaxWidth()) {
            LockedLabel(Icons.Filled.Delete, if (one) "Delete it, and let its song play" else "Delete it, and let its songs play", locked = false)
        }
        OutlinedButton(onClick = { onAnswer(true) }, modifier = Modifier.fillMaxWidth()) {
            LockedLabel(Icons.Filled.Block, if (one) "Delete it, and remove its song for good" else "Delete it, and remove its songs for good", locked = false)
        }
    }
}

internal fun keptOutDeleteText(songs: Int): String =
    if (songs == 1) "This playlist keeps 1 song out of Everything. Without it, that song can come up at any time."
    else "This playlist keeps $songs songs out of Everything. Without it, they can come up at any time."

internal fun removeForGoodText(songs: Int, elsewhere: Int): String {
    val basic = "Songs removed for good never come up, in any version. No files are deleted from the tablet."
    return when {
        elsewhere == 0 -> basic
        songs == 1 -> "$basic It's in another of your playlists too, and would stop playing there."
        elsewhere == songs -> "$basic They're all in your other playlists too, and would stop playing there."
        elsewhere == 1 -> "$basic 1 of these is in another of your playlists too, and would stop playing there."
        else -> "$basic $elsewhere of these are in your other playlists too, and would stop playing there."
    }
}
