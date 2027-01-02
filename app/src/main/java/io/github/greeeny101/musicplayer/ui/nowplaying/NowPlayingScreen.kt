package io.github.greeeny101.musicplayer.ui.nowplaying

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import io.github.greeeny101.musicplayer.ui.components.fadeWhileMoreBelow
import io.github.greeeny101.musicplayer.model.Decade
import io.github.greeeny101.musicplayer.model.PlaySource
import io.github.greeeny101.musicplayer.model.QueueItem
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.formatDuration
import io.github.greeeny101.musicplayer.model.formatTrim
import io.github.greeeny101.musicplayer.model.shortYear
import io.github.greeeny101.musicplayer.ui.AppViewModel
import io.github.greeeny101.musicplayer.ui.components.ArtworkTile
import io.github.greeeny101.musicplayer.ui.components.DialogPlacement
import io.github.greeeny101.musicplayer.ui.playlists.KeptOutTag
import io.github.greeeny101.musicplayer.ui.components.LocalScreenTouches
import io.github.greeeny101.musicplayer.ui.components.Panel
import io.github.greeeny101.musicplayer.ui.components.PanelDialog
import io.github.greeeny101.musicplayer.ui.components.ReorderState
import io.github.greeeny101.musicplayer.ui.components.SectionLabel
import io.github.greeeny101.musicplayer.ui.components.Tag
import io.github.greeeny101.musicplayer.ui.components.VerticalFader
import io.github.greeeny101.musicplayer.ui.components.VideoSlotBox
import io.github.greeeny101.musicplayer.ui.components.dragHandle
import io.github.greeeny101.musicplayer.ui.components.rememberReorderState
import io.github.greeeny101.musicplayer.ui.library.RemoveForGoodItem
import io.github.greeeny101.musicplayer.ui.playlists.AddToPlaylistItem
import io.github.greeeny101.musicplayer.playback.QueueController
import kotlin.math.roundToInt

@Composable
fun NowPlayingScreen(vm: AppViewModel) {
    var showSound by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxSize()
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            Modifier
                .weight(0.64f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DeckPanel(vm, onOpenSound = { showSound = true })
            MixerPanel(
                vm,
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )
        }
        UpNextPanel(
            vm,
            Modifier
                .weight(0.36f)
                .fillMaxHeight(),
        )
    }
    if (showSound) SoundPanel(vm, onDismiss = { showSound = false })
}

// ------------------------------------------------------------------ deck

/**
 * Text that doesn't fit scrolls slowly sideways, waiting about 3 s before each pass; text that fits
 * stays still. Calm on purpose: it's a bar screen.
 */
private fun Modifier.slowScroll(): Modifier = basicMarquee(
    iterations = Int.MAX_VALUE,
    initialDelayMillis = 3_000,
    repeatDelayMillis = 3_000,
    spacing = MarqueeSpacing(64.dp),
    velocity = 40.dp,
)

@Composable
private fun DeckPanel(vm: AppViewModel, onOpenSound: () -> Unit) {
    val item = vm.current
    val track = item?.track
    val isYouTube = track?.isYouTube == true
    val colors = MaterialTheme.colorScheme
    Panel(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            // A YouTube song shows the video's picture here; the video itself is at the top of Up Next.
            ArtworkTile(
                seed = track?.album ?: track?.title.orEmpty(),
                modifier = Modifier.size(128.dp),
                artUri = track?.uri,
                artSizePx = 256,
                coverUrl = track?.coverUrl,
            )
            Column(Modifier.weight(1f)) {
                Row {
                    Column(Modifier.weight(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (item?.isRequest == true) Tag("REQUEST", colors.primaryContainer, colors.onPrimaryContainer)
                            if (isYouTube) Tag("YOUTUBE", colors.tertiary, colors.onTertiary)
                            if (vm.usingRememberedSound) Tag("SAVED SOUND", colors.secondaryContainer, colors.onSecondaryContainer)
                        }
                        Text(
                            text = track?.title ?: when {
                                vm.loading -> "Loading your music…"
                                vm.library.isEmpty() -> "No songs on this tablet yet"
                                else -> "Nothing playing"
                            },
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            modifier = Modifier.slowScroll(),
                        )
                        Text(
                            text = track?.let(::trackSubtitle) ?: when {
                                vm.loading -> "Carrying on from where it left off"
                                vm.library.isEmpty() -> "Copy music into the tablet's Music folder, then tap Rescan in the Library"
                                else -> "Press play to start the mix"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            modifier = Modifier.slowScroll(),
                        )
                    }
                    if (track != null) DeckMenu(track, onAddToPlaylist = vm::askPlaylist, onRemoveForGood = { vm.removeForGood(listOf(it)) })
                }
                ProgressRow(position = vm.positionSec, duration = vm.currentDurationSec, onSeek = vm::seek)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TransportButtons(
                isPlaying = vm.isPlaying,
                onPrevious = vm::skipPrevious,
                onPlayPause = vm::togglePlay,
                onNext = vm::skipNext,
            )
            Spacer(Modifier.weight(1f))
            ThisSongTrim(trimDb = vm.songTrimDb, maxDb = vm.maxTrimDb, onNudge = vm::nudgeTrim)
            Spacer(Modifier.width(12.dp))
            // A dot while the All songs EQ isn't flat, so it's never left on by mistake.
            FilledTonalButton(onClick = onOpenSound, modifier = Modifier.height(52.dp)) {
                Icon(Icons.Filled.Equalizer, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("EQ")
                if (vm.allSongsEqOn) {
                    Spacer(Modifier.width(6.dp))
                    Badge(
                        containerColor = colors.primary,
                        modifier = Modifier.semantics { contentDescription = "All songs EQ on" },
                    )
                }
            }
            Spacer(Modifier.width(16.dp))
            LimiterIndicator(active = !isYouTube, working = { vm.limiterWorking })
        }
    }
}

/** ⋮ on the song playing: Remove for good takes two taps, so it isn't pressed by accident (decided 2026-12-23). */
@Composable
private fun DeckMenu(playing: Track, onAddToPlaylist: (Track) -> Unit, onRemoveForGood: (Track) -> Unit) {
    // The song the menu was opened for: the next one may start while it's open.
    var openFor by remember { mutableStateOf<Track?>(null) }
    Box {
        IconButton(onClick = { openFor = playing }) { Icon(Icons.Filled.MoreVert, contentDescription = "More for ${playing.title}") }
        DropdownMenu(expanded = openFor != null, onDismissRequest = { openFor = null }) {
            AddToPlaylistItem(youTube = (openFor ?: playing).isYouTube) {
                openFor?.let(onAddToPlaylist)
                openFor = null
            }
            RemoveForGoodItem {
                openFor?.let(onRemoveForGood)
                openFor = null
            }
        }
    }
}

/** Artist first, then year and genre (what staff check), album last because it's often long. */
private fun trackSubtitle(track: Track): String =
    listOfNotNull(
        track.artist,
        track.year?.toString() ?: track.decade.takeIf { it != Decade.UNKNOWN }?.label,
        track.effectiveGenre,
        track.album,
    ).joinToString(" · ")

/** The song's progress. Dragging only moves the slider; the song jumps there when the finger lifts. */
@Composable
private fun ProgressRow(position: Int, duration: Int, onSeek: (Int) -> Unit) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val max = duration.coerceAtLeast(1).toFloat()
    val shown = dragging ?: position.toFloat()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(formatDuration(shown.roundToInt()), style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(44.dp))
        Slider(
            value = shown.coerceIn(0f, max),
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let { onSeek(it.roundToInt()) }
                dragging = null
            },
            valueRange = 0f..max,
            modifier = Modifier.weight(1f),
        )
        Text(
            formatDuration(duration),
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.End,
            modifier = Modifier.width(44.dp),
        )
    }
}

@Composable
private fun TransportButtons(isPlaying: Boolean, onPrevious: () -> Unit, onPlayPause: () -> Unit, onNext: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        FilledTonalIconButton(onClick = onPrevious, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous song", modifier = Modifier.size(30.dp))
        }
        FilledIconButton(onClick = onPlayPause, modifier = Modifier.size(72.dp)) {
            Icon(
                if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                modifier = Modifier.size(40.dp),
            )
        }
        FilledTonalIconButton(onClick = onNext, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Filled.SkipNext, contentDescription = "Next song", modifier = Modifier.size(30.dp))
        }
    }
}

/**
 * "Quieter/louder until the next song": one tap, resets automatically. On YouTube + only goes back up to
 * normal ([maxDb] 0), since YouTube's player can't go louder.
 */
@Composable
private fun ThisSongTrim(trimDb: Int, maxDb: Int, onNudge: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(12.dp), color = colors.surfaceContainerHigh) {
        Row(Modifier.height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onNudge(-3) }, enabled = trimDb > QueueController.MIN_TRIM_DB) {
                Icon(Icons.Filled.Remove, contentDescription = "This song quieter")
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(68.dp)) {
                Text("This song", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                Text(formatTrim(trimDb), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
            IconButton(onClick = { onNudge(3) }, enabled = trimDb < maxDb) {
                Icon(Icons.Filled.Add, contentDescription = "This song louder")
            }
        }
    }
}

/**
 * Always on for songs on the tablet; the light flashes green, like a computer's disk light, each time the limiter turns
 * a peak down: on at once, then a quick fade. [working] is a function, so a flash only redraws the light.
 */
@Composable
private fun LimiterIndicator(active: Boolean, working: () -> Boolean) {
    val colors = MaterialTheme.colorScheme
    val lit = active && working()
    val change: AnimationSpec<Color> = if (lit) snap() else tween(LIMITER_FADE_MS)
    val dot by animateColorAsState(
        when {
            !active -> colors.outline
            lit -> LimiterGreen
            else -> LimiterGreen.copy(alpha = 0.3f)
        },
        change,
        label = "limiter light",
    )
    val glow by animateColorAsState(LimiterGreen.copy(alpha = if (lit) 0.35f else 0f), change, label = "limiter glow")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(glow),
            )
            Box(
                Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(dot),
            )
        }
        Spacer(Modifier.width(4.dp))
        Text(
            if (active) "Limiter\non" else "No limiter\non YouTube",
            style = MaterialTheme.typography.labelMedium,
            color = if (active) colors.onSurface else colors.onSurfaceVariant,
        )
    }
}

/** A light's green, the same in the dark and light themes. */
private val LimiterGreen = Color(0xFF2BD94F)

private const val LIMITER_FADE_MS = 120

// ------------------------------------------------------------------ mixer: decade faders + master volume

@Composable
private fun MixerPanel(vm: AppViewModel, modifier: Modifier) {
    var showSave by remember { mutableStateOf(false) }
    var showGenres by remember { mutableStateOf(false) }
    var showMixes by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Panel(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("Mix")
            MixButton(vm.presetName ?: "Custom", onClick = { showMixes = true })
            // A dot on Save shows the faders or genres have been changed since the preset was chosen.
            // (Writing "(edited)" in the preset button squeezed the genres out of the row.)
            IconButton(onClick = { showSave = true }) {
                BadgedBox(badge = { if (vm.presetEdited) Badge(containerColor = colors.primary) }) {
                    Icon(
                        Icons.Filled.Save,
                        contentDescription = if (vm.presetEdited) "Mix changed. Save it as a preset" else "Save these faders as a preset",
                        tint = colors.primary,
                    )
                }
            }
            VerticalDivider(Modifier.height(32.dp))
            Spacer(Modifier.width(4.dp))
            SectionLabel("Genres")
            GenreSummaryButton(
                genres = vm.genres,
                skipped = vm.mix.skippedGenres,
                onClick = { showGenres = true },
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            Decade.entries.forEach { decade ->
                key(decade) {
                    // While a finger is on the fader only the fader moves. Up Next is rebuilt once, when it lifts,
                    // so dragging stays smooth.
                    var dragging by remember { mutableStateOf<Int?>(null) }
                    val percent = dragging ?: vm.mix.faders[decade] ?: 0
                    FaderStrip(
                        label = if (decade == Decade.UNKNOWN) "No year" else decade.label,
                        valueText = if (percent == 0) "Off" else "$percent%",
                        value = percent / 100f,
                        dimmed = percent == 0,
                        color = if (decade == Decade.UNKNOWN) colors.secondary else colors.primary,
                        contentDescription = "Amount of ${decade.label}",
                        onValueChange = { dragging = ((it * 20).roundToInt() * 5).coerceIn(0, 100) },
                        onValueChangeFinished = {
                            dragging?.let { vm.setFader(decade, it) }
                            dragging = null
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            VerticalDivider(Modifier.padding(horizontal = 8.dp))
            FaderStrip(
                label = "VOLUME",
                valueText = "${(vm.volume * 100).roundToInt()}%",
                value = vm.volume,
                dimmed = false,
                color = Color(0xFFFF8A3D),
                contentDescription = "Main volume",
                onValueChange = vm::changeVolume,
                modifier = Modifier.weight(1.3f),
            )
        }
    }
    if (showSave) {
        SavePresetDialog(
            vm = vm,
            onDone = { showSave = false },
        )
    }
    if (showMixes) MixDialog(vm, onDismiss = { showMixes = false })
    if (showGenres) {
        GenreDialog(
            genres = vm.genres,
            skipped = vm.mix.skippedGenres,
            onToggle = vm::toggleGenre,
            onPlayAll = vm::playAllGenres,
            onSkipAll = vm::skipAllGenres,
            onDismiss = { showGenres = false },
        )
    }
}

/** The mix in use. A long name is cut off, so the skipped genres beside it can still be read. */
@Composable
private fun MixButton(name: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        contentPadding = PaddingValues(start = 16.dp, end = 12.dp),
        modifier = Modifier.widthIn(max = 210.dp),
    ) {
        Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(4.dp))
        Icon(Icons.Filled.ArrowDropDown, contentDescription = "Show all mixes")
    }
}

private val MIX_ROW = 52.dp

/** The half row shows there are more. */
private const val MIX_ROWS_SHOWN = 8.5f

/** Every saved mix; one tap plays it. Opens on the left so Up Next stays in view. A drop-down covered the whole screen. */
@Composable
private fun MixDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    PanelDialog(
        title = "Mixes",
        icon = Icons.Filled.Tune,
        onDismiss = onDismiss,
        width = 480.dp,
        placement = DialogPlacement.Left,
        scrolls = false,
    ) {
        Text(
            if (vm.presets.isEmpty()) "No saved mixes yet. Set the sliders and genres, then tap the save icon beside the mix name."
            else "Tap a mix to use its sliders and genres.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
        // Opens at the mix in use, with a few above it.
        val before = (vm.presets.indexOfFirst { it.name == vm.presetName } - 3).coerceAtLeast(0)
        val list = rememberScrollState(with(LocalDensity.current) { (MIX_ROW * before).roundToPx() })
        Column(
            Modifier
                .weight(1f, fill = false)
                .heightIn(max = MIX_ROW * MIX_ROWS_SHOWN)
                .fadeWhileMoreBelow(list, colors.surfaceContainerHigh)
                .verticalScroll(list),
        ) {
            vm.presets.forEach { preset ->
                val inUse = preset.name == vm.presetName
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier
                            .weight(1f)
                            .heightIn(min = MIX_ROW)
                            .clip(RoundedCornerShape(8.dp))
                            .selectable(selected = inUse, role = Role.RadioButton) {
                                vm.applyPreset(preset)
                                onDismiss()
                            }
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(24.dp)) {
                            if (inUse) Icon(Icons.Filled.Check, contentDescription = null, tint = colors.primary)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                preset.name,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (inUse) FontWeight.Bold else null,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (inUse && vm.presetEdited) {
                                Text("Changed since. Tap to go back to it", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            }
                        }
                    }
                    Spacer(Modifier.width(16.dp))
                    // Deleting needs the owner PIN (the lock says so).
                    IconButton(onClick = {
                        onDismiss()
                        vm.deletePreset(preset.name)
                    }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = "Delete the preset ${preset.name}",
                                tint = colors.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                            if (!vm.isUnlocked) Icon(Icons.Filled.Lock, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(12.dp))
                        }
                    }
                }
            }
        }
    }
}

/** Anyone can save a new preset; replacing one needs the owner PIN, so the button says so. */
@Composable
private fun SavePresetDialog(vm: AppViewModel, onDone: () -> Unit) {
    val start = vm.presetName.orEmpty()
    var field by remember { mutableStateOf(TextFieldValue(start, TextRange(start.length))) }
    val name = field.text
    val exists = vm.presetExists(name)
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Save mix preset") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = field,
                    onValueChange = { field = it },
                    label = { Text("Preset name") },
                    singleLine = true,
                )
                Text(
                    if (exists) "A preset with this name exists. Replacing it needs the owner PIN; or type a new name."
                    else "Saved on this tablet for everyone to use.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    vm.savePreset(name)
                    onDone()
                },
                enabled = name.isNotBlank(),
            ) {
                if (exists && !vm.isUnlocked) {
                    Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(if (exists) "Replace" else "Save")
            }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
}

@Composable
private fun FaderStrip(
    label: String,
    valueText: String,
    value: Float,
    dimmed: Boolean,
    color: Color,
    contentDescription: String,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onValueChangeFinished: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
        // Shrinks to fit the column, so "No year" still fits when the tablet's text size is large.
        val labelStyle = MaterialTheme.typography.titleSmall
        BasicText(
            text = label,
            maxLines = 1,
            style = labelStyle.copy(
                fontWeight = FontWeight.Bold,
                color = if (dimmed) colors.onSurfaceVariant else colors.onSurface,
                textAlign = TextAlign.Center,
            ),
            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = labelStyle.fontSize),
            modifier = Modifier.fillMaxWidth(),
        )
        VerticalFader(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            contentDescription = contentDescription,
            color = color,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(vertical = 4.dp),
        )
        Text(
            valueText,
            style = MaterialTheme.typography.labelLarge,
            color = if (dimmed) colors.onSurfaceVariant else colors.onSurface,
        )
    }
}

/**
 * Says which genres are switched off. Tapping it opens [GenreDialog] with every genre at once:
 * a real library can have dozens, far more than fit in the mixer's header row.
 */
@Composable
private fun GenreSummaryButton(
    genres: List<String>,
    skipped: Set<String>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val good = genres.none { it in skipped } || playsOnlyAFew(genres, skipped)
    Box(modifier) {
        OutlinedButton(onClick = onClick, contentPadding = PaddingValues(start = 12.dp, end = 4.dp)) {
            Icon(
                if (good) Icons.Filled.Check else Icons.Filled.Block,
                contentDescription = null,
                tint = if (good) colors.secondary else colors.error,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                genreSummary(genres, skipped),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Icon(Icons.Filled.ArrowDropDown, contentDescription = "Show all genres")
        }
    }
}

/** A rock night: naming the few that play says more than the many that don't. */
private fun playsOnlyAFew(genres: List<String>, skipped: Set<String>): Boolean {
    val on = genres.count { it !in skipped }
    return on in 1..3 && genres.size - on > 3
}

internal fun genreSummary(genres: List<String>, skipped: Set<String>): String {
    val (off, on) = genres.partition { it in skipped }
    return when {
        off.isEmpty() -> "All playing"
        on.isEmpty() -> "All skipped"
        playsOnlyAFew(genres, skipped) -> "Only " + on.joinToString(", ")
        off.size == 1 -> "Skipping ${off.single()}"
        else -> "${off.size} skipped: " + off.joinToString(", ") // the count stays visible if the names are cut off
    }
}

/** Every genre at once, each tapped to play or skip it. Opens on the left so Up Next stays in view. */
@Composable
private fun GenreDialog(
    genres: List<String>,
    skipped: Set<String>,
    onToggle: (String) -> Unit,
    onPlayAll: () -> Unit,
    onSkipAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val off = genres.filter { it in skipped }
    PanelDialog(
        title = "Genres",
        icon = Icons.Filled.Category,
        onDismiss = onDismiss,
        width = 600.dp,
        placement = DialogPlacement.Left,
    ) {
        Text(
            if (off.size == genres.size) "Every genre is skipped. Tap the ones you want to hear."
            else "Tap a genre to play it or skip it. Up Next changes straight away.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            genres.forEach { genre ->
                val isSkipped = genre in skipped
                FilterChip(
                    selected = !isSkipped,
                    onClick = { onToggle(genre) },
                    label = { Text(genre, maxLines = 1) },
                    leadingIcon = {
                        Icon(
                            if (isSkipped) Icons.Filled.Block else Icons.Filled.Check,
                            contentDescription = if (isSkipped) "Skipped" else "Playing",
                            tint = if (isSkipped) colors.error else LocalContentColor.current,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onPlayAll, enabled = off.isNotEmpty()) { Text("Play all genres") }
            TextButton(onClick = onSkipAll, enabled = off.size < genres.size) { Text("Skip all") }
            Spacer(Modifier.weight(1f))
            Button(onClick = onDismiss) { Text("Done") }
        }
    }
}

// ------------------------------------------------------------------ up next

@Composable
private fun UpNextPanel(vm: AppViewModel, modifier: Modifier) {
    Panel(modifier) {
        // YouTube requires the player to be at least 200 × 200, so it goes here rather than in the deck.
        if (vm.youTubeShowing) {
            VideoSlotBox(
                Modifier
                    .fillMaxWidth()
                    .height(200.dp),
            )
            Spacer(Modifier.height(8.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("Source")
            Spacer(Modifier.width(12.dp))
            SourcePicker(vm, Modifier.weight(1f))
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("Up next")
            Spacer(Modifier.weight(1f))
            TextButton(onClick = vm::reshuffle) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Reshuffle")
            }
        }
        // No internet: the mix sticks to tablet songs and YouTube requests wait (decided 2026-12-23). On its own
        // line, since beside the heading it didn't fit at the tablet's text size.
        if (vm.offline) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 4.dp)) {
                Icon(
                    Icons.Filled.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "No internet: tablet songs only",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (vm.upNext.isEmpty()) {
            Text(
                when {
                    vm.loading -> "Loading…"
                    vm.library.isEmpty() -> "No songs yet."
                    else -> "Nothing matches the mix. Raise a fader or switch a genre back on."
                },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 24.dp),
            )
        }
        // A song put back at the top (Previous, Play next) would otherwise appear above the visible list.
        // Not when staff just dragged the top song further down: the list stays where they dropped it.
        val listState = rememberLazyListState()
        val firstKey = vm.upNext.firstOrNull()?.key
        var topDraggedAway by remember { mutableStateOf(false) }
        LaunchedEffect(firstKey) { if (topDraggedAway) topDraggedAway = false else listState.scrollToItem(0) }

        // While a row is dragged by its handle, the list shown is this copy; Up Next itself changes once,
        // when the finger lifts (decided 2026-12-21: a moved random song becomes a request).
        val reorder = rememberReorderState(listState)
        var dragOrder by remember { mutableStateOf<List<QueueItem>?>(null) }
        LaunchedEffect(vm.upNext) { if (reorder.draggingKey == null) dragOrder = null }
        reorder.onMove = { from, to ->
            dragOrder = (dragOrder ?: vm.upNext).toMutableList().apply { add(to, removeAt(from)) }
        }
        reorder.onDrop = { key, from, to ->
            topDraggedAway = from == 0 && to != 0
            if (from == to || !vm.moveInUpNext(key as Long, to)) {
                topDraggedAway = false
                dragOrder = null
            }
        }
        val shown = dragOrder ?: vm.upNext

        // Tapping a song shows its choices under it (decided 2026-12-23): one row open at a time, closed by a
        // choice, another tap, a drag, Back, or a touch anywhere outside the list (2026-12-28).
        var openKey by remember { mutableStateOf<Long?>(null) }
        LaunchedEffect(reorder.draggingKey) { if (reorder.draggingKey != null) openKey = null }
        BackHandler(enabled = openKey != null) { openKey = null }
        var listPlace by remember { mutableStateOf<LayoutCoordinates?>(null) }
        LocalScreenTouches.current.Listen(active = openKey != null) { root, at ->
            val place = listPlace?.takeIf { it.isAttached } ?: return@Listen
            val inList = place.localPositionOf(root, at)
            // A short list ends above the bottom of its space: the empty part counts as outside.
            val end = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.let { it.offset + it.size } ?: 0
            val inside = inList.x >= 0 && inList.x < place.size.width &&
                inList.y >= 0 && inList.y < minOf(end, place.size.height)
            if (!inside) openKey = null
        }
        LaunchedEffect(openKey) {
            val key = openKey ?: return@LaunchedEffect
            withFrameNanos { }
            val info = listState.layoutInfo
            val row = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return@LaunchedEffect
            val hidden = row.offset + row.size - info.viewportEndOffset
            if (hidden > 0) listState.animateScrollBy(hidden.toFloat())
        }

        LazyColumn(Modifier.weight(1f).onPlaced { listPlace = it }, state = listState) {
            itemsIndexed(shown, key = { _, item -> item.key }) { index, item ->
                val dragging = reorder.isDragging(item.key)
                UpNextRow(
                    number = index + 1,
                    item = item,
                    open = openKey == item.key,
                    onToggle = { openKey = if (openKey == item.key) null else item.key },
                    onPlayNow = {
                        openKey = null
                        vm.playFromUpNext(item.key)
                    },
                    // The first song is next already.
                    onPlayNext = if (index == 0) {
                        null
                    } else {
                        {
                            openKey = null
                            vm.playNextFromUpNext(item.key)
                        }
                    },
                    onRemoveForGood = {
                        openKey = null
                        vm.removeForGood(listOf(item.track))
                    },
                    onRemove = { vm.removeFromUpNext(item.key) },
                    onMoveToTop = { vm.moveInUpNext(item.key, 0) },
                    reorder = reorder,
                    lifted = dragging,
                    modifier = if (dragging) {
                        Modifier
                            .zIndex(1f)
                            .graphicsLayer { translationY = reorder.draggingOffset }
                    } else {
                        Modifier.animateItem()
                    },
                )
            }
        }
    }
}

/**
 * Where the mix picks songs from: everything, or one or more playlists together.
 * Ticking a playlist keeps the dialog open so several can be chosen, and Up Next updates straight away.
 */
@Composable
private fun SourcePicker(vm: AppViewModel, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }, contentPadding = PaddingValues(start = 12.dp, end = 4.dp)) {
            Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                vm.sourceName().replaceFirstChar { it.uppercase() },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Icon(Icons.Filled.ArrowDropDown, contentDescription = "Choose what to play")
        }
    }
    if (open) SourceDialog(vm, onDismiss = { open = false })
}

@Composable
private fun SourceDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    PanelDialog(
        title = "Play songs from",
        icon = Icons.AutoMirrored.Filled.QueueMusic,
        onDismiss = onDismiss,
        width = 480.dp,
        placement = DialogPlacement.Left,
    ) {
        Column {
            val everythingSize = remember { vm.everythingSize() }
            SourceRow(
                name = "Everything",
                // Phase 9: Everything is the song list (tablet copy, else YouTube) plus the tablet's other songs.
                note = if (vm.hasSongList) "The song list, plus the tablet's other songs" else null,
                count = everythingSize,
                selected = vm.shownSource == PlaySource.Everything,
                isCheckbox = false,
                onClick = {
                    vm.chooseSource(PlaySource.Everything, announce = false)
                    onDismiss()
                },
            )
            if (vm.playlists.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text(
                    "Or tick one or more playlists. Up Next changes straight away.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
                vm.playlists.forEach { playlist ->
                    SourceRow(
                        name = playlist.name,
                        count = playlist.trackIds.size,
                        selected = vm.isSourcePlaylist(playlist.id),
                        isCheckbox = true,
                        onClick = { vm.toggleSourcePlaylist(playlist.id) },
                        tag = { KeptOutTag(playlist, Modifier.padding(top = 2.dp, bottom = 4.dp)) },
                    )
                }
            }
        }
        Row {
            Spacer(Modifier.weight(1f))
            Button(onClick = onDismiss) { Text("Done") }
        }
    }
}

@Composable
private fun SourceRow(
    name: String,
    count: Int,
    selected: Boolean,
    isCheckbox: Boolean,
    onClick: () -> Unit,
    note: String? = null,
    tag: @Composable () -> Unit = {},
) {
    val rowModifier = if (isCheckbox) {
        Modifier.toggleable(value = selected, role = Role.Checkbox, onValueChange = { onClick() })
    } else {
        Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(8.dp))
            .then(rowModifier)
            .padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.padding(horizontal = 12.dp)) {
            if (isCheckbox) Checkbox(checked = selected, onCheckedChange = null) else RadioButton(selected = selected, onClick = null)
        }
        Column(Modifier.weight(1f)) {
            Text(
                name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // Under the name: beside it, the dialog's width squeezed the name to "Co…".
            tag()
            if (note != null) {
                Text(
                    note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
        }
        Text(
            if (count == 1) "1 song" else "$count songs",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

@Composable
private fun UpNextRow(
    number: Int,
    item: QueueItem,
    open: Boolean,
    onToggle: () -> Unit,
    onPlayNow: () -> Unit,
    onPlayNext: (() -> Unit)?,
    onRemoveForGood: () -> Unit,
    onRemove: () -> Unit,
    onMoveToTop: () -> Unit,
    reorder: ReorderState,
    lifted: Boolean,
    modifier: Modifier = Modifier,
) {
    val track = item.track
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier
            .fillMaxWidth()
            .then(
                when {
                    lifted -> Modifier.shadow(8.dp, shape).background(colors.surfaceContainerHighest, shape)
                    open -> Modifier.background(colors.surfaceContainerHigh, shape)
                    else -> Modifier
                },
            )
            // For TalkBack, which can't drag: the same as the phone's move-to-top.
            .semantics { customActions = listOf(CustomAccessibilityAction("Play next") { onMoveToTop(); true }) },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The number and the words open the choices; the grip and ✕ keep their own jobs.
            Row(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable(onClickLabel = if (open) "Hide the choices" else "Show choices for ${track.title}", onClick = onToggle),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "$number",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(32.dp),
                )
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        // "R" rather than "REQUEST", so more of the title fits (the deck above still says REQUEST).
                        if (item.isRequest) {
                            Tag(
                                "R",
                                colors.primary,
                                colors.onPrimary,
                                Modifier.semantics { contentDescription = "Request" },
                            )
                        }
                        if (track.isYouTube) Tag("YT", colors.tertiary, colors.onTertiary)
                        Text(
                            track.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        if (track.isYouTube) track.artist else "${track.artist} · ${shortYear(track)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            // Hold the grip and drag the song up or down (decided 2026-12-21).
            Box(
                Modifier
                    .dragHandle(reorder, item.key)
                    .size(48.dp)
                    .semantics { contentDescription = "Drag to move ${track.title}" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.DragHandle,
                    contentDescription = null,
                    tint = if (lifted) colors.primary else colors.onSurfaceVariant,
                )
            }
            IconButton(onClick = onRemove) {
                Icon(Icons.Filled.Close, contentDescription = "Remove ${track.title} from up next")
            }
        }
        if (open) {
            // On two lines at the tablet's text size.
            FlowRow(
                Modifier.padding(start = 32.dp, end = 8.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = onPlayNow, contentPadding = PaddingValues(horizontal = 14.dp)) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Play now", maxLines = 1)
                }
                if (onPlayNext != null) {
                    OutlinedButton(onClick = onPlayNext, contentPadding = PaddingValues(horizontal = 14.dp)) {
                        Icon(Icons.Filled.VerticalAlignTop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Play next", maxLines = 1)
                    }
                }
                TextButton(
                    onClick = onRemoveForGood,
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                ) {
                    Icon(Icons.Filled.Block, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Remove for good", maxLines = 1)
                }
            }
        }
    }
}
