package io.github.greeeny101.musicplayer.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import io.github.greeeny101.musicplayer.ui.components.Panel

/**
 * Shown until the app may see the music on the tablet. Android asks once with its own pop-up; if that's
 * refused twice, Android stops asking and the only way is the app's page in the tablet's Settings.
 */
@Composable
fun PermissionScreen(permission: String, onResult: () -> Unit) {
    val activity = LocalActivity.current
    var askedAndRefused by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        askedAndRefused = !granted
        onResult()
    }
    // After a refusal Android may stop showing its pop-up; then the button opens the app's settings page.
    val mustUseSettings = askedAndRefused && activity != null &&
        !ActivityCompat.shouldShowRequestPermissionRationale(activity as Activity, permission)

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Panel(Modifier.width(560.dp), padding = 32.dp) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Icon(Icons.Filled.LibraryMusic, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
                Text("Let MusicPlayer see your music", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    if (mustUseSettings) {
                        "Android won't ask again. Open the app's settings, tap Permissions, then Music and audio, and choose Allow."
                    } else {
                        "To play the songs on this tablet, the app needs permission to read its music. It only reads them; it never changes your files."
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
                Box(Modifier.height(4.dp))
                Button(
                    onClick = {
                        if (mustUseSettings) {
                            activity?.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)),
                            )
                        } else {
                            launcher.launch(permission)
                        }
                    },
                    modifier = Modifier.padding(horizontal = 8.dp),
                ) {
                    Text(if (mustUseSettings) "Open app settings" else "Allow access to music")
                }
            }
        }
    }
}
