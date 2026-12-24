package io.github.greeeny101.musicplayer.ui.youtube

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.greeeny101.musicplayer.charts.Chart
import io.github.greeeny101.musicplayer.charts.NumberOneSongs
import io.github.greeeny101.musicplayer.playback.RequestAction
import io.github.greeeny101.musicplayer.ui.AppViewModel
import io.github.greeeny101.musicplayer.ui.NumberOneNote
import io.github.greeeny101.musicplayer.ui.components.PanelDialog
import io.github.greeeny101.musicplayer.ui.components.Tag
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

/**
 * "Number one on a date" (step 5d, decided 2026-12-20): the UK number one in a date's chart week, with the
 * ones just before and after if Settings says so, each ready to play (the tablet's copy, else YouTube). Before the
 * UK chart began it's a best guess, the US number one, and says so.
 */
@Composable
fun NumberOnesDialog(vm: AppViewModel) {
    PanelDialog("Number one on a date", Icons.Filled.EmojiEvents, onDismiss = vm::closeNumberOnes, width = 900.dp) {
        // Side by side, and the rows kept tight, so three number ones fit on the tablet without scrolling.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            DateBox(vm)
            Text(
                if (vm.settings.numberOneNeighbours) {
                    "Type a date, such as a birthday, to see that week's UK number one and the ones either side."
                } else {
                    "Type a date, such as a birthday, to see that week's UK number one."
                },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
        Results(vm)
    }
}

/**
 * The date as day/month/year digits, whatever language the tablet is set to (it's a UK chart, typed by UK
 * staff). The slashes appear by themselves; the number ones show as soon as it's a whole date, and the
 * keyboard goes away then, since on the tablet it covers them (tap the box again to change the date).
 */
@Composable
private fun DateBox(vm: AppViewModel) {
    var digits by rememberSaveable { mutableStateOf(vm.numberOneLookup?.date?.format(digitsFormat).orEmpty()) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val date = if (digits.length == 8) runCatching { LocalDate.parse(digits, digitsFormat) }.getOrNull() else null
    // Reopened with a date already there, its results show without the keyboard over them.
    LaunchedEffect(Unit) { if (date == null) focus.requestFocus() }
    LaunchedEffect(date) {
        if (date == null) {
            vm.clearNumberOnes()
        } else {
            vm.findNumberOnes(date)
            keyboard?.hide()
            focusManager.clearFocus()
        }
    }
    OutlinedTextField(
        value = digits,
        onValueChange = { typed -> digits = typed.filter { it.isDigit() }.take(8) },
        label = { Text("Date (day / month / year)", maxLines = 1) },
        placeholder = { Text("dd/mm/yyyy", maxLines = 1) },
        singleLine = true,
        isError = digits.length == 8 && date == null,
        supportingText = if (digits.length == 8 && date == null) { { Text("That isn't a real date") } } else null,
        visualTransformation = SlashedDate,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        modifier = Modifier
            .width(320.dp)
            .focusRequester(focus),
    )
}

/** "14031987" shows as "14/03/1987". */
private object SlashedDate : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val shown = buildString {
            raw.forEachIndexed { i, c ->
                if (i == 2 || i == 4) append('/')
                append(c)
            }
        }
        val offsets = object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = offset + (if (offset > 2) 1 else 0) + (if (offset > 4) 1 else 0)
            override fun transformedToOriginal(offset: Int) = (offset - (if (offset > 2) 1 else 0) - (if (offset > 5) 1 else 0)).coerceIn(0, raw.length)
        }
        return TransformedText(AnnotatedString(shown), offsets)
    }
}

@Composable
private fun Results(vm: AppViewModel) {
    val lookup = vm.numberOneLookup ?: return
    if (lookup.rows.isEmpty()) {
        Text(lookup.text.orEmpty(), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        lookup.text?.let { Text(it, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(bottom = 4.dp)) }
        val thatIndex = lookup.rows.indexOfFirst { it.thatWeek }
        lookup.rows.forEachIndexed { i, row ->
            val label = when {
                i < thatIndex -> "THE ONE BEFORE"
                i > thatIndex -> "THE ONE AFTER"
                lookup.status == NumberOneSongs.Status.US -> "US NUMBER ONE · ${lookup.date.format(monthFormat).uppercase(Locale.UK)}"
                else -> "NUMBER ONE THAT WEEK"
            }
            NumberOneRow(
                row,
                label,
                note = vm.numberOneNote?.takeIf { it.week == row.number.weekEnding },
                busy = vm.numberOneBusy == row.number.weekEnding,
                enabled = vm.numberOneBusy == null,
            ) { vm.playNumberOne(row, it) }
        }
    }
}

@Composable
private fun NumberOneRow(
    row: NumberOneSongs.Row,
    label: String,
    note: NumberOneNote?,
    busy: Boolean,
    enabled: Boolean,
    onPlay: (RequestAction) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val n = row.number
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (row.thatWeek) colors.surfaceContainerHighest else Color.Transparent,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                // The source tag sits beside the label (below it only if there isn't room).
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (row.thatWeek) colors.primary else colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                    when (row.source) {
                        is NumberOneSongs.Source.Tablet -> Tag("ON THIS TABLET", colors.secondaryContainer, colors.onSecondaryContainer)
                        is NumberOneSongs.Source.SongList -> Tag("YOUTUBE · FROM THE SONG LIST", colors.tertiary, colors.onTertiary)
                        NumberOneSongs.Source.Search -> Tag("YOUTUBE · ONE SEARCH", colors.tertiary, colors.onTertiary)
                        is NumberOneSongs.Source.Searched -> Tag("YOUTUBE · FOUND BY SEARCH", colors.tertiary, colors.onTertiary)
                        is NumberOneSongs.Source.Unavailable -> Unit
                    }
                }
                Text(n.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(n.artist, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    when (row.chart) {
                        Chart.UK -> "${weeks(n.weeks)} at number one, from the chart of ${longDate(n.weekEnding)}"
                        Chart.US -> "${weeks(n.weeks)} at number one, from the week to ${longDate(n.weekEnding)}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                (row.source as? NumberOneSongs.Source.Unavailable)?.let {
                    Text(it.why, style = MaterialTheme.typography.bodySmall, color = colors.error)
                }
                if (note != null) {
                    Text(
                        (if (note.ok) "✓ " else "") + note.text,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (note.ok) colors.primary else colors.error,
                    )
                }
            }
            if (row.source !is NumberOneSongs.Source.Unavailable) {
                if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                Button(onClick = { onPlay(RequestAction.PLAY_NOW) }, enabled = enabled) { Text("Play now", maxLines = 1) }
                OutlinedButton(onClick = { onPlay(RequestAction.NEXT) }, enabled = enabled) { Text("Next", maxLines = 1) }
                OutlinedButton(onClick = { onPlay(RequestAction.QUEUE) }, enabled = enabled) { Text("Queue", maxLines = 1) }
            }
        }
    }
}

private fun weeks(n: Int) = if (n == 1) "1 week" else "$n weeks"

private val dateFormat = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.UK)
private val monthFormat = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.UK)

// Strict, so 31/02 isn't quietly read as 28 or 29 February.
private val digitsFormat = DateTimeFormatter.ofPattern("ddMMuuuu", Locale.UK).withResolverStyle(ResolverStyle.STRICT)

private fun longDate(date: LocalDate): String = date.format(dateFormat)
