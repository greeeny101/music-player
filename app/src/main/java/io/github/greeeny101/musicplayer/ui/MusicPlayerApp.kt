package io.github.greeeny101.musicplayer.ui

import android.app.Activity
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalUriHandler
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import io.github.greeeny101.musicplayer.ui.components.FloatingSong
import io.github.greeeny101.musicplayer.ui.components.LocalScreenTouches
import io.github.greeeny101.musicplayer.ui.components.LocalVideoSlot
import io.github.greeeny101.musicplayer.ui.components.ScreenTouches
import io.github.greeeny101.musicplayer.ui.components.VideoOverlay
import io.github.greeeny101.musicplayer.ui.components.VideoSlot
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.greeeny101.musicplayer.ui.components.TabletStatus
import io.github.greeeny101.musicplayer.ui.fixinfo.FixInfoScreen
import io.github.greeeny101.musicplayer.ui.library.LibraryScreen
import io.github.greeeny101.musicplayer.ui.library.RemovedAskDialog
import io.github.greeeny101.musicplayer.ui.library.RemovedScreen
import io.github.greeeny101.musicplayer.ui.nowplaying.NowPlayingScreen
import io.github.greeeny101.musicplayer.ui.pin.PinDialog
import io.github.greeeny101.musicplayer.ui.playlists.PlaylistsScreen
import io.github.greeeny101.musicplayer.ui.playlists.AddToPlaylistDialog
import io.github.greeeny101.musicplayer.ui.playlists.ImportDialogs
import io.github.greeeny101.musicplayer.ui.playlists.KeptOutDeleteDialog
import io.github.greeeny101.musicplayer.ui.settings.BatteryDialog
import io.github.greeeny101.musicplayer.ui.settings.SettingsScreen
import io.github.greeeny101.musicplayer.ui.settings.UpdateDialog
import io.github.greeeny101.musicplayer.ui.theme.MusicPlayerTheme
import io.github.greeeny101.musicplayer.ui.youtube.YouTubeScreen

@Composable
fun MusicPlayerApp(vm: AppViewModel = viewModel()) {
    MusicPlayerTheme(darkTheme = vm.darkTheme) {
        SystemBarsMatchTheme(vm.darkTheme)

        val snackbarHostState = remember { SnackbarHostState() }
        val message = vm.shownMessage
        val uriHandler = LocalUriHandler.current
        LaunchedEffect(message) {
            if (message != null) {
                val button = when {
                    message.undo != null || message.undoDelete != null -> "Undo"
                    message.video != null -> "Open in YouTube"
                    else -> null
                }
                val result = snackbarHostState.showSnackbar(
                    message.text,
                    actionLabel = button,
                    // Long is 10 seconds.
                    duration = if (button != null) SnackbarDuration.Long else SnackbarDuration.Short,
                )
                vm.consumeMessage()
                if (result == SnackbarResult.ActionPerformed) {
                    if (button == "Undo") vm.undo(message) else message.video?.let { uriHandler.openUri(it.watchUrl) }
                }
            }
        }
        BackHandler(enabled = vm.screen != Screen.NOW_PLAYING) { vm.back() } // closes an open playlist first

        // The owner may allow or remove the music permission in Android's settings while the app is open.
        LifecycleResumeEffect(Unit) {
            vm.refreshPermission()
            onPauseOrDispose { }
        }
        // YouTube only plays while the app can be seen.
        LifecycleStartEffect(Unit) {
            vm.setAppOnScreen(true)
            onStopOrDispose { vm.setAppOnScreen(false) }
        }

        // Android's own "Allow MusicPlayer to delete these songs?" question.
        val deleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            vm.onDeleteAnswered(result.resultCode == Activity.RESULT_OK)
        }
        LaunchedEffect(vm.pendingDelete) {
            vm.pendingDelete?.let { deleteLauncher.launch(IntentSenderRequest.Builder(it.intentSender).build()) }
        }

        // Google's own screens: which account, and may MusicPlayer see its playlists (step 6e).
        val signInLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { vm.onSignInAnswered(it.data) }
        LaunchedEffect(vm.pendingSignIn) {
            vm.pendingSignIn?.let { signInLauncher.launch(IntentSenderRequest.Builder(it.intentSender).build()) }
        }

        val screens = rememberSaveableStateHolder()
        val videoSlot = remember { VideoSlot() }
        val touches = remember { ScreenTouches() }
        CompositionLocalProvider(LocalVideoSlot provides videoSlot, LocalScreenTouches provides touches) {
            Box(Modifier.fillMaxSize().then(touches.watch)) {
                // The small window over other apps only has room for the video or the song. The screens come back as
                // they were (lists where they'd been scrolled to).
                if (vm.inFloatingWindow) {
                    FloatingSong(vm.current?.track)
                } else {
                    screens.SaveableStateProvider("screens") {
                        Scaffold(
                            containerColor = MaterialTheme.colorScheme.background,
                            topBar = { TopBar(vm) },
                        ) { padding ->
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .padding(padding),
                            ) {
                                when {
                                    !vm.hasMusicPermission && vm.screen != Screen.SETTINGS ->
                                        PermissionScreen(vm.musicPermission, onResult = vm::refreshPermission)
                                    else -> AppScreen(vm)
                                }
                            }
                        }
                    }
                }
                VideoOverlay(
                    needed = vm.youTubeNeeded,
                    showing = vm.youTubeShowing,
                    title = vm.current?.track?.title.orEmpty(),
                    corner = vm.videoCorner,
                    onCornerChange = vm::chooseVideoCorner,
                    onBack = { vm.open(Screen.NOW_PLAYING) },
                    playerListener = vm.youTubePlayerListener,
                    onPlayerGone = vm::youTubePlayerGone,
                    // On the YouTube screen the top corners sit below the search box, so the video can't cover it
                    // (a tap on the video's title opens YouTube outside the app).
                    topInset = TOP_BAR_HEIGHT + if (vm.screen == Screen.YOUTUBE) YOUTUBE_SEARCH_ROW else 0.dp,
                    fillWindow = vm.inFloatingWindow,
                    onBoundsChange = { vm.videoBounds = it },
                )
                // Above the floating video, so messages are never hidden behind it.
                if (!vm.inFloatingWindow) SnackbarHost(
                    snackbarHostState,
                    Modifier
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.safeDrawing),
                )
            }
        }

        if (vm.inFloatingWindow) return@MusicPlayerTheme
        ImportDialogs(vm)
        if (vm.updateShown) UpdateDialog(vm)
        if (vm.batteryShown) BatteryDialog(vm.battery, onDismiss = { vm.batteryShown = false })
        vm.playlistAsk?.let { AddToPlaylistDialog(vm, it) }
        vm.removedAsk?.let { RemovedAskDialog(it, onAnswer = vm::answerRemovedAsk, onDismiss = vm::dismissRemovedAsk) }
        vm.keptOutDelete?.let { KeptOutDeleteDialog(it, onAnswer = vm::answerKeptOutDelete, onKeep = vm::keepPlaylist) }
        vm.pinRequest?.let { request ->
            PinDialog(reason = request.reason, onSubmit = vm::submitPin, onDismiss = vm::cancelPin)
        }
    }
}

@Composable
private fun AppScreen(vm: AppViewModel) {
    when (vm.screen) {
        Screen.NOW_PLAYING -> NowPlayingScreen(vm)
        Screen.LIBRARY -> LibraryScreen(vm)
        Screen.FIX_INFO -> FixInfoScreen(vm)
        Screen.REMOVED -> RemovedScreen(vm)
        Screen.PLAYLISTS -> PlaylistsScreen(vm)
        Screen.YOUTUBE -> YouTubeScreen(vm)
        Screen.SETTINGS -> SettingsScreen(vm)
    }
}

@Composable
private fun TopBar(vm: AppViewModel) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surfaceContainerLow) {
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .height(TOP_BAR_HEIGHT)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.MusicNote, contentDescription = null, tint = colors.primary, modifier = Modifier.size(30.dp))
            Spacer(Modifier.width(6.dp))
            Text("MusicPlayer", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(28.dp))
            NavTab("Now Playing", Icons.Filled.PlayCircle, vm.screen == Screen.NOW_PLAYING) { vm.open(Screen.NOW_PLAYING) }
            NavTab("Library", Icons.Filled.LibraryMusic, vm.screen in LIBRARY_SCREENS) {
                vm.open(Screen.LIBRARY)
            }
            NavTab("Playlists", Icons.AutoMirrored.Filled.QueueMusic, vm.screen == Screen.PLAYLISTS) { vm.open(Screen.PLAYLISTS) }
            NavTab("YouTube", Icons.Filled.OndemandVideo, vm.screen == Screen.YOUTUBE) { vm.open(Screen.YOUTUBE) }
            Spacer(Modifier.weight(1f))
            // Before the update's sign: there's only room for one, and a flat battery stops the music.
            if (vm.batteryLosing) {
                Button(
                    onClick = { vm.batteryShown = true },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                ) {
                    Icon(Icons.Filled.BatteryAlert, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (vm.isUnlocked) "Battery" else "Not charging", maxLines = 1)
                }
            } else if (vm.updateStatus.showSign) {
                FilledTonalButton(onClick = vm::showUpdate, contentPadding = PaddingValues(horizontal = 14.dp)) {
                    Icon(Icons.Filled.SystemUpdate, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    // With the padlock beside it there's no room for more.
                    Text(if (vm.isUnlocked) "Update" else "Update ready", maxLines = 1)
                }
            }
            // Only while unlocked: locked, whatever needs the PIN asks for it by itself (decided 2026-12-27).
            if (vm.isUnlocked) {
                IconButton(onClick = vm::lockNow) {
                    Icon(Icons.Filled.LockOpen, contentDescription = "Unlocked: tap to lock now", tint = colors.primary)
                }
            }
            IconButton(onClick = { vm.open(Screen.SETTINGS) }) {
                Icon(
                    Icons.Filled.Settings,
                    contentDescription = "Settings",
                    tint = if (vm.screen == Screen.SETTINGS) colors.primary else colors.onSurfaceVariant,
                )
            }
            TabletStatus(vm.battery, Modifier.padding(start = 8.dp))
        }
    }
}

/** Fix song info and Removed for good open from the Library. */
private val LIBRARY_SCREENS = setOf(Screen.LIBRARY, Screen.FIX_INFO, Screen.REMOVED)

private val TOP_BAR_HEIGHT = 68.dp
private val YOUTUBE_SEARCH_ROW = 92.dp

@Composable
private fun NavTab(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) colors.primaryContainer else Color.Transparent,
        contentColor = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 2.dp),
    ) {
        Row(
            Modifier
                .height(48.dp)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            )
        }
    }
}

/** Keeps the status/navigation bar icons readable when the in-app theme switches. */
@Composable
private fun SystemBarsMatchTheme(dark: Boolean) {
    val activity = LocalActivity.current as? ComponentActivity
    LaunchedEffect(activity, dark) {
        val transparent = android.graphics.Color.TRANSPARENT
        val style = if (dark) SystemBarStyle.dark(transparent) else SystemBarStyle.light(transparent, transparent)
        activity?.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }
}
