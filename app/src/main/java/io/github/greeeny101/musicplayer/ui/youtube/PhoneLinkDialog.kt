package io.github.greeeny101.musicplayer.ui.youtube

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.greeeny101.musicplayer.remote.PhoneServer
import io.github.greeeny101.musicplayer.ui.AppViewModel
import io.github.greeeny101.musicplayer.ui.components.PanelDialog
import io.github.greeeny101.musicplayer.ui.components.QrCode
import kotlinx.coroutines.delay

/**
 * The QR code that opens the phone link page (decided 2026-12-20). Opened from Settings (moved there from the
 * YouTube screen, 2026-12-27), or by anyone with Playlists › Upload songs (phase 7), when it says how to send songs
 * instead: the code and the page are the same. A new code, which locks out every phone that had the old one, needs
 * the PIN.
 */
@Composable
fun PhoneLinkDialog(vm: AppViewModel) {
    // The router can give the tablet a new address; look again every few seconds while this is open.
    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000)
            vm.refreshPhoneLink()
        }
    }
    val page = vm.phonePage
    val status = vm.phoneServerStatus
    val problem = when {
        page == null || status == PhoneServer.Status.STARTING || status == PhoneServer.Status.STOPPED -> null
        status == PhoneServer.Status.FAILED -> "The phone link couldn't start. Close MusicPlayer completely and open it again."
        page.link == null -> "This tablet isn't on Wi-Fi, so phones can't reach it. Connect it to the bar's Wi-Fi."
        else -> null
    }
    val upload = vm.phoneLinkForUpload
    PanelDialog(
        if (upload) "Upload songs" else "Phone link",
        if (upload) Icons.Filled.Upload else Icons.Filled.PhoneAndroid,
        onDismiss = vm::closePhoneLink,
        width = 860.dp,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Box(
                Modifier
                    .size(270.dp)
                    .background(Color.White, RoundedCornerShape(12.dp))
                    .padding(10.dp),
                contentAlignment = Alignment.Center,
            ) {
                val link = page?.link
                when {
                    problem != null -> Icon(Icons.Filled.WifiOff, contentDescription = null, tint = Color.Gray, modifier = Modifier.size(64.dp))
                    link != null && status == PhoneServer.Status.RUNNING -> QrCode(link, Modifier.fillMaxSize())
                    else -> CircularProgressIndicator()
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (upload) "Copy songs from a phone, or another tablet, to this one." else "Staff can add songs and skip from their phones.",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                if (problem != null) {
                    Text(problem, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
                }
                Step(1, "Connect the phone to the bar's Wi-Fi, the same one as this tablet.")
                Step(2, "Scan this code with the phone's camera and open the page.")
                Step(
                    3,
                    if (upload) {
                        "On that page, under Upload songs (in its Advanced tab), tap Pick a folder to make a playlist, or Pick songs for a few."
                    } else {
                        "On that page, search for a song or paste a YouTube link (in the YouTube app: Share › Copy link)."
                    },
                )
                Text(
                    if (upload) {
                        "Songs this tablet already has aren't sent again. Keep the page on the phone's screen until it has finished. If the page " +
                            "won't open, turn off any VPN on the phone, or scan again."
                    } else {
                        "Tip: add the page to the phone's home screen. If it won't open, turn off any VPN on the phone. If it stops working, " +
                            "scan again: the router may have given the tablet a new address."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                page?.address?.let {
                    Text("Tablet address: $it", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            OutlinedButton(onClick = vm::newPhoneCode) {
                Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("New code", maxLines = 1)
            }
            Text(
                "Anyone who scans this code can add songs, skip and upload. A new code (owner) locks out every phone that had the old one.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun Step(number: Int, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "$number",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.End,
            modifier = Modifier.width(18.dp),
        )
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}
