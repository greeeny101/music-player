package io.github.greeeny101.musicplayer.ui.pin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

private const val PIN_LENGTH = 4
private const val BACKSPACE = "back"
private const val CANCEL = "cancel"

/** Owner PIN keypad. [onSubmit] returns false for a wrong PIN, and [wrongText] is shown. */
@Composable
fun PinDialog(
    reason: String,
    onSubmit: (String) -> Boolean,
    onDismiss: () -> Unit,
    title: String = "Owner PIN",
    wrongText: String = "Wrong PIN, try again",
) {
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme

    fun press(digit: String) {
        if (pin.length >= PIN_LENGTH) return
        pin += digit
        wrong = false
        if (pin.length == PIN_LENGTH && !onSubmit(pin)) {
            wrong = true
            pin = ""
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(24.dp), color = colors.surfaceContainerHigh) {
            Column(
                Modifier
                    .padding(24.dp)
                    .width(300.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Filled.Lock, contentDescription = null, tint = colors.primary, modifier = Modifier.size(32.dp))
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    reason,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    repeat(PIN_LENGTH) { i ->
                        Box(
                            Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(if (i < pin.length) colors.primary else colors.outlineVariant),
                        )
                    }
                }
                Text(
                    if (wrong) wrongText else " ",
                    color = colors.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
                listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf(BACKSPACE, "0", CANCEL),
                ).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { key ->
                            FilledTonalButton(
                                onClick = {
                                    when (key) {
                                        BACKSPACE -> pin = pin.dropLast(1)
                                        CANCEL -> onDismiss()
                                        else -> press(key)
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier.size(width = 76.dp, height = 56.dp),
                            ) {
                                when (key) {
                                    BACKSPACE -> Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "Delete last digit")
                                    CANCEL -> Icon(Icons.Filled.Close, contentDescription = "Cancel")
                                    else -> Text(key, style = MaterialTheme.typography.titleLarge)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
