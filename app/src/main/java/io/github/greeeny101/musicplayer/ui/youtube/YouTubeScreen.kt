package io.github.greeeny101.musicplayer.ui.youtube

import android.content.ClipboardManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.foundation.shape.RoundedCornerShape
import io.github.greeeny101.musicplayer.youtube.YouTubeLinks
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.greeeny101.musicplayer.model.Track
import io.github.greeeny101.musicplayer.model.YouTubeVideo
import io.github.greeeny101.musicplayer.model.formatDuration
import io.github.greeeny101.musicplayer.ui.AppViewModel
import io.github.greeeny101.musicplayer.ui.playlists.KeptOutSongTag
import io.github.greeeny101.musicplayer.playback.RequestAction
import io.github.greeeny101.musicplayer.ui.TabletOffer
import io.github.greeeny101.musicplayer.model.Decade
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tablet
import io.github.greeeny101.musicplayer.ui.components.PanelDialog
import io.github.greeeny101.musicplayer.ui.components.ArtworkTile
import io.github.greeeny101.musicplayer.ui.components.EmptyState
import io.github.greeeny101.musicplayer.ui.components.Panel
import io.github.greeeny101.musicplayer.ui.components.SectionLabel
import io.github.greeeny101.musicplayer.ui.playlists.AddToPlaylistItem
import io.github.greeeny101.musicplayer.youtube.YouTubeApi.LinkCheck

/**
 * Customer requests from YouTube. The box takes a search or a link (pasted, or with Paste link): a link is
 * checked straight away and uses none of the daily search allowance. Songs on the tablet that match what's
 * typed come first; then the recent YouTube requests (typing filters them), or the search results.
 * Choosing a YouTube video whose song is on the tablet asks which to play (decided 2026-12-20).
 */
@Composable
fun YouTubeScreen(vm: AppViewModel) {
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    val focus = remember { FocusRequester() }
    val search = {
        keyboard?.hide()
        vm.searchYouTube()
    }
    // A YouTube video is checked against the tablet first; a tablet song is requested straight away.
    val choose: (Track, RequestAction) -> Unit = { track, action ->
        if (track.isYouTube) vm.chooseYouTube(track, action) else vm.request(track, action)
    }
    Column(
        Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = vm.youTubeQuery,
                onValueChange = vm::changeYouTubeQuery,
                placeholder = { Text("Search YouTube, or paste a link", maxLines = 1) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (vm.youTubeQuery.isNotEmpty()) {
                        IconButton(onClick = vm::clearYouTubeQuery) { Icon(Icons.Filled.Close, contentDescription = "Clear") }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }),
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focus),
            )
            Button(onClick = search, enabled = vm.youTubeLink == null && vm.youTubePlaylistLink == null && !vm.searching, modifier = Modifier.height(56.dp)) {
                if (vm.searching) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text("Search")
            }
            OutlinedButton(
                onClick = {
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    val copied = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
                    if (vm.pasteLink(copied)) keyboard?.hide() else focus.requestFocus()
                },
                modifier = Modifier.height(56.dp),
            ) {
                Icon(Icons.Filled.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Paste link", maxLines = 1)
            }
            OutlinedButton(onClick = vm::openNumberOnes, modifier = Modifier.height(56.dp)) {
                Icon(Icons.Filled.EmojiEvents, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Number 1s", maxLines = 1)
            }
        }
        if (vm.numberOnesShown) NumberOnesDialog(vm)
        // Google's day may have ended since the count was last looked at.
        LaunchedEffect(Unit) { vm.refreshSearchesLeft() }
        Panel(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
            padding = 8.dp,
        ) {
            val link = vm.youTubeLink
            val list = vm.youTubePlaylistLink
            Box(Modifier.weight(1f)) {
                when {
                    link != null -> Column {
                        // A video inside a playlist: play the video, or import the playlist (decided 2026-12-21).
                        if (list != null && YouTubeLinks.cannotImport(list) == null) PlaylistBanner(vm, list, withVideo = true)
                        LinkCard(vm, link, vm.linkCheck, choose)
                    }
                    list != null -> PlaylistBanner(vm, list, withVideo = false)
                    else -> Lists(vm, choose)
                }
            }
            AllowanceLine(vm)
        }
    }
    vm.tabletOffer?.let { TabletOfferDialog(it, onAnswer = vm::answerTabletOffer, onDismiss = vm::dismissTabletOffer) }
}

/** Tablet songs matching what's typed, then the search results or the recent YouTube requests. */
@Composable
private fun Lists(vm: AppViewModel, choose: (Track, RequestAction) -> Unit) {
    val tablet = vm.tabletShown
    val results = vm.youTubeResults
    val saved = vm.savedShown
    val recent = vm.recentShown.filterNot { r -> saved.any { it.track.id == r.id } }
    if (tablet.isEmpty() && saved.isEmpty() && results.isEmpty() && recent.isEmpty()) {
        if (vm.youTubeQuery.isBlank()) {
            EmptyState(
                Icons.Filled.OndemandVideo,
                "Search for a customer's request, or paste a YouTube link.\nIt plays in the video at the top of Up Next, then the mix carries on.",
            )
        } else {
            EmptyState(
                Icons.Filled.Search,
                if (vm.hasYouTubeKey) {
                    "Nothing on the tablet, in its playlists or in recent requests matches. Press Search to look on YouTube."
                } else {
                    "Nothing on the tablet, in its playlists or in recent requests matches. Paste a YouTube link instead."
                },
            )
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        if (tablet.isNotEmpty()) {
            item(key = "tablet") { ListHeader(Icons.Filled.Tablet, "On this tablet") }
            items(tablet, key = { "t" + it.id }) { track ->
                SongRow(track, tabletSubtitle(track) + removedNote(vm, track), choose, keptOut = track.id in vm.keptOutSongs)
                HorizontalDivider()
            }
        }
        if (saved.isNotEmpty()) {
            item(key = "saved") { ListHeader(Icons.AutoMirrored.Filled.PlaylistPlay, "YouTube songs in your playlists") }
            items(saved, key = { "s" + it.track.id }) { (track, playlist) ->
                SongRow(track, "${track.artist} · in $playlist" + removedNote(vm, track), choose, onAddToPlaylist = vm::askPlaylist)
                HorizontalDivider()
            }
        }
        if (results.isNotEmpty()) {
            item(key = "results") { ListHeader(Icons.Filled.OndemandVideo, "On YouTube") }
            items(results, key = { "r" + it.id }) { track ->
                SongRow(track, "${track.artist} · ${formatDuration(track.durationSec)}" + removedNote(vm, track), choose)
                HorizontalDivider()
            }
        } else if (recent.isNotEmpty()) {
            item(key = "recent") { ListHeader(Icons.Filled.History, "Recent YouTube requests") }
            items(recent, key = { "y" + it.id }) { track ->
                val length = track.durationSec.takeIf { it > 0 }?.let { " · ${formatDuration(it)}" }.orEmpty()
                SongRow(track, track.artist + length + removedNote(vm, track), choose, onAddToPlaylist = vm::askPlaylist)
                HorizontalDivider()
            }
        }
    }
}

/** "Searches left today: about 92", or why search is off. Links never use any. */
@Composable
private fun AllowanceLine(vm: AppViewModel) {
    val text = when {
        !vm.hasYouTubeKey -> "Search is off until the owner adds a YouTube key in Settings. Pasted links work without one."
        vm.searchesLeft == 0 -> "Today's searches are used up until ${vm.resetTime()}. Pasted links and tablet songs still work."
        else -> "Searches left today: about ${vm.searchesLeft}. Links and tablet songs don't use any."
    }
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 8.dp, top = 4.dp),
    )
}

@Composable
private fun ListHeader(icon: ImageVector, text: String) {
    Row(Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        SectionLabel(text)
    }
}

/** Choosing a song that was removed for good asks first, so its row says so. */
private fun removedNote(vm: AppViewModel, track: Track): String = if (vm.isRemoved(track)) " · removed for good" else ""

/** "The Killers · 2004 · 3:42", and whether the mix skips it. */
private fun tabletSubtitle(track: Track): String =
    listOfNotNull(
        track.artist,
        track.year?.toString() ?: track.decade.takeIf { it != Decade.UNKNOWN }?.label,
        formatDuration(track.durationSec),
        "hidden from the mix".takeIf { track.hidden },
    ).joinToString(" · ")

/**
 * "Already on this tablet": the YouTube video chosen, and the tablet's copy, which is the main choice
 * (auto-level, EQ and limiter work on it, and it needs no internet).
 */
@Composable
private fun TabletOfferDialog(offer: TabletOffer, onAnswer: (Boolean) -> Unit, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val verb = when (offer.action) {
        RequestAction.PLAY_NOW -> "Play"
        RequestAction.NEXT -> "Play next:"
        RequestAction.QUEUE -> "Queue"
    }
    PanelDialog(title = "Already on this tablet", icon = Icons.Filled.Tablet, onDismiss = onDismiss, width = 680.dp) {
        Text("You picked this YouTube video:", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            offer.video.video?.let { Thumbnail(it, offer.video.id) }
            Column(Modifier.weight(1f)) {
                Text(offer.video.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(offer.video.artist, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, maxLines = 1)
            }
        }
        HorizontalDivider()
        Text("The same song is on the tablet:", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        val copy = offer.tabletCopy
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ArtworkTile(seed = copy.album ?: copy.title, modifier = Modifier.size(68.dp), artUri = copy.uri, coverUrl = copy.coverUrl)
            Column(Modifier.weight(1f)) {
                Text(copy.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(copy.artist, copy.album).joinToString(" · ") + " · " + tabletSubtitle(copy).substringAfter(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "Sounds better here: auto-level, EQ and limiter work on it, and it needs no internet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { onAnswer(false) }) { Text("$verb YouTube anyway", maxLines = 1) }
            Spacer(Modifier.weight(1f))
            Button(onClick = { onAnswer(true) }, modifier = Modifier.height(52.dp)) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("$verb the tablet's copy", maxLines = 1)
            }
        }
    }
}

/** A playlist link (step 6d): Import, or why it can't be imported. With [withVideo], the video is shown below. */
@Composable
private fun PlaylistBanner(vm: AppViewModel, listId: String, withVideo: Boolean) {
    val colors = MaterialTheme.colorScheme
    val problem = YouTubeLinks.cannotImport(listId)
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (withVideo) colors.secondaryContainer else colors.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .padding(8.dp),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = null, modifier = Modifier.size(32.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (withVideo) "This video is part of a playlist" else "A YouTube playlist",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    problem ?: if (withVideo) {
                        "Play the video below, or import the whole playlist onto the tablet."
                    } else {
                        "Import it onto the tablet as a playlist. Songs already on the tablet play from here, the rest from YouTube."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
            if (problem == null) {
                Button(onClick = { vm.importYouTubePlaylist(vm.youTubeQuery) }, enabled = !vm.readingYouTubePlaylist, modifier = Modifier.height(52.dp)) {
                    if (vm.readingYouTubePlaylist) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Importing…", maxLines = 1)
                    } else {
                        Text("Import the playlist", maxLines = 1)
                    }
                }
            }
        }
    }
}

/** The pasted link: checking, ready to play, or why it can't play here. */
@Composable
private fun LinkCard(vm: AppViewModel, video: YouTubeVideo, check: LinkCheck?, choose: (Track, RequestAction) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val uriHandler = LocalUriHandler.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (check) {
            null -> Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Thumbnail(video, "")
                CircularProgressIndicator(Modifier.size(24.dp))
                Text("Checking the link…", style = MaterialTheme.typography.titleMedium)
            }
            is LinkCheck.Playable -> SongRow(check.track, check.track.artist + removedNote(vm, check.track), choose)
            is LinkCheck.Unchecked -> SongRow(check.track, "Couldn't check it (no internet?). It's checked again when it plays.", choose)
            is LinkCheck.NotEmbeddable -> Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Thumbnail(video, "")
                Column(Modifier.weight(1f)) {
                    Text("This video can't play in other apps", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Its owner only allows it on YouTube itself. Play it in the YouTube app, or search for another version.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
                Button(onClick = { uriHandler.openUri(video.watchUrl) }) { Text("Open in YouTube") }
            }
            is LinkCheck.NotFound -> Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Icon(Icons.Filled.Block, contentDescription = null, tint = colors.error, modifier = Modifier.size(32.dp))
                Column(Modifier.weight(1f)) {
                    Text("Video not found", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "It may be private or removed, or the link was cut short.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun Thumbnail(video: YouTubeVideo, seed: String) {
    ArtworkTile(
        seed = seed.ifEmpty { video.id },
        modifier = Modifier
            .width(120.dp)
            .height(68.dp),
        coverUrl = video.thumbnailUrl,
        artSizePx = 240,
    )
}

/** A YouTube video (picture 16:9) or a tablet song (square cover), with Play now / Next / Queue, and ⋮ with [onAddToPlaylist]. */
@Composable
private fun SongRow(
    track: Track,
    subtitle: String,
    choose: (Track, RequestAction) -> Unit,
    keptOut: Boolean = false,
    onAddToPlaylist: ((Track) -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val video = track.video
        if (video != null) {
            Thumbnail(video, track.id)
        } else {
            Box(Modifier.width(120.dp), contentAlignment = Alignment.Center) {
                ArtworkTile(seed = track.album ?: track.title, modifier = Modifier.size(68.dp), artUri = track.uri, coverUrl = track.coverUrl)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (keptOut) KeptOutSongTag(Modifier.padding(top = 4.dp))
        }
        Button(onClick = { choose(track, RequestAction.PLAY_NOW) }) { Text("Play now", maxLines = 1) }
        OutlinedButton(onClick = { choose(track, RequestAction.NEXT) }) { Text("Next", maxLines = 1) }
        OutlinedButton(onClick = { choose(track, RequestAction.QUEUE) }) { Text("Queue", maxLines = 1) }
        if (onAddToPlaylist != null) RowMenu(track, onAddToPlaylist)
    }
}

@Composable
private fun RowMenu(track: Track, onAddToPlaylist: (Track) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    Box {
        IconButton(
            onClick = {
                focus.clearFocus() // as in the Library: the keyboard would leave the menu too little room
                open = true
            },
        ) { Icon(Icons.Filled.MoreVert, contentDescription = "More for ${track.title}") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            AddToPlaylistItem(youTube = track.isYouTube) {
                open = false
                onAddToPlaylist(track)
            }
        }
    }
}
