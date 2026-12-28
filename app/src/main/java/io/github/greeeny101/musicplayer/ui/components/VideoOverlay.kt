package io.github.greeeny101.musicplayer.ui.components

import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.listeners.YouTubePlayerListener
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.options.IFramePlayerOptions
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.views.YouTubePlayerView
import kotlin.math.roundToInt

/** Where Now Playing wants the video (the top of Up Next), in the window's coordinates; null on other screens. */
@Stable
class VideoSlot {
    var bounds by mutableStateOf<Rect?>(null)
}

val LocalVideoSlot = staticCompositionLocalOf { VideoSlot() }

/** The space the video fills on Now Playing. The video itself is drawn over it by [VideoOverlay]. */
@Composable
fun VideoSlotBox(modifier: Modifier = Modifier) {
    val slot = LocalVideoSlot.current
    Box(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color.Black)
            .onGloballyPositioned { slot.bounds = it.boundsInRoot() },
    )
    DisposableEffect(slot) { onDispose { slot.bounds = null } }
}

/** YouTube requires embedded players to be at least 200 × 200 (decided 2026-12-20: about 356 × 200). */
val FLOATING_VIDEO_WIDTH = 356.dp
val FLOATING_VIDEO_HEIGHT = 200.dp
private val FLOATING_BAR_HEIGHT = 48.dp
private val MARGIN = 16.dp

/**
 * The one YouTube player, kept in the same place in the app so it isn't reloaded when screens change:
 * - on Now Playing, over its slot at the top of Up Next;
 * - on other screens, floating in a corner with the song's title and a Back button; dragging the title bar
 *   moves it to another corner, which is remembered;
 * - filling the small window over other apps ([FloatingWindow]);
 * - out of sight while a YouTube song is only next, so it's ready when its turn comes.
 *
 * [topInset] keeps the floating video below the app's top bar.
 */
@Composable
fun VideoOverlay(
    needed: Boolean,
    showing: Boolean,
    title: String,
    corner: Int,
    onCornerChange: (Int) -> Unit,
    onBack: () -> Unit,
    playerListener: YouTubePlayerListener,
    onPlayerGone: () -> Unit,
    topInset: Dp,
    /** In the small window over other apps: the video fills it. */
    fillWindow: Boolean = false,
    onBoundsChange: (Rect?) -> Unit = {},
) {
    DisposableEffect(needed, showing) { onDispose { onBoundsChange(null) } }
    if (!needed) return
    val slot = LocalVideoSlot.current
    val density = LocalDensity.current
    var drag by remember { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth
        val height = maxHeight
        val bounds = slot.bounds
        val floating = showing && bounds == null && !fillWindow
        fun cornerOffset(c: Int): Offset = with(density) {
            val x = if (c % 2 == 0) MARGIN else width - MARGIN - FLOATING_VIDEO_WIDTH
            val y = if (c < 2) topInset + MARGIN else height - MARGIN - FLOATING_VIDEO_HEIGHT - FLOATING_BAR_HEIGHT
            Offset(x.toPx(), y.toPx())
        }

        // Where the video goes, in pixels.
        val videoRect: Rect = with(density) {
            when {
                !showing -> Rect(Offset(-4 * width.toPx(), 0f), androidx.compose.ui.geometry.Size(FLOATING_VIDEO_WIDTH.toPx(), FLOATING_VIDEO_HEIGHT.toPx()))
                fillWindow -> Rect(0f, 0f, width.toPx(), height.toPx())
                bounds != null -> bounds
                else -> Rect(cornerOffset(corner) + drag, androidx.compose.ui.geometry.Size(FLOATING_VIDEO_WIDTH.toPx(), FLOATING_VIDEO_HEIGHT.toPx()))
            }
        }

        if (showing && !fillWindow) SideEffect { onBoundsChange(videoRect) }

        if (floating) {
            // The title bar under the video: drag it to move the video, or go back to Now Playing.
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                shape = RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp),
                shadowElevation = 8.dp,
                modifier = Modifier
                    .offset { IntOffset(videoRect.left.roundToInt(), videoRect.bottom.roundToInt()) }
                    .size(FLOATING_VIDEO_WIDTH, FLOATING_BAR_HEIGHT)
                    .pointerInput(corner) {
                        detectDragGestures(
                            onDragEnd = {
                                val centre = cornerOffset(corner) + drag +
                                    Offset(FLOATING_VIDEO_WIDTH.toPx() / 2, FLOATING_VIDEO_HEIGHT.toPx() / 2)
                                val right = centre.x > width.toPx() / 2
                                val bottom = centre.y > height.toPx() / 2
                                drag = Offset.Zero
                                onCornerChange((if (bottom) 2 else 0) + if (right) 1 else 0)
                            },
                            onDragCancel = { drag = Offset.Zero },
                        ) { change, amount ->
                            change.consume()
                            drag += amount
                        }
                    },
            ) {
                Row(Modifier.padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.DragIndicator,
                        contentDescription = "Drag to move the video",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        title,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(onClick = onBack, modifier = Modifier.height(40.dp)) {
                        Icon(Icons.Filled.OpenInFull, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Back", maxLines = 1)
                    }
                }
            }
        }

        YouTubeVideo(
            playerListener = playerListener,
            onPlayerGone = onPlayerGone,
            modifier = with(density) {
                Modifier
                    .offset { IntOffset(videoRect.left.roundToInt(), videoRect.top.roundToInt()) }
                    .size(videoRect.width.toDp(), videoRect.height.toDp())
                    .background(Color.Black)
            },
        )
    }
}

/** YouTube's own player in a web view, without YouTube's controls: the deck's buttons drive it. */
@Composable
private fun YouTubeVideo(playerListener: YouTubePlayerListener, onPlayerGone: () -> Unit, modifier: Modifier) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    AndroidView(
        factory = { context ->
            YouTubePlayerView(context).apply {
                // Fill the space given rather than working out its own 16:9 height.
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                enableAutomaticInitialization = false
                // Pauses when the app leaves the screen (YouTube must be visible while it plays).
                lifecycle.addObserver(this)
                val options = IFramePlayerOptions.Builder(context)
                    .controls(0)
                    .rel(0)
                    .ivLoadPolicy(3)
                    .fullscreen(0)
                    .build()
                initialize(playerListener, true, options)
            }
        },
        onRelease = { view ->
            lifecycle.removeObserver(view)
            runCatching { view.release() } // already released if the app closed
            onPlayerGone()
        },
        modifier = modifier,
    )
}
