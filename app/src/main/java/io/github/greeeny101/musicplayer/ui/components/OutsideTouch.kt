package io.github.greeeny101.musicplayer.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced

/**
 * Tells an open menu that isn't a pop-up (Up Next's choices) when a finger goes down anywhere in the app. It only
 * listens: the button or video that was touched still gets the touch.
 */
class ScreenTouches {
    private val listeners = mutableListOf<(LayoutCoordinates, Offset) -> Unit>()
    private var root: LayoutCoordinates? = null

    /** For the app's root, so it sees every touch before the parts of the screen do. */
    val watch: Modifier = Modifier
        .onPlaced { root = it }
        .pointerInput(this) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val from = root
                    if (event.type == PointerEventType.Press && from != null && from.isAttached) {
                        listeners.toList().forEach { it(from, event.changes.last().position) }
                    }
                }
            }
        }

    /** Calls [onTouch] with the app's root and where in it the finger went down, while [active]. */
    @Composable
    fun Listen(active: Boolean, onTouch: (LayoutCoordinates, Offset) -> Unit) {
        val latest by rememberUpdatedState(onTouch)
        DisposableEffect(this, active) {
            val listener: (LayoutCoordinates, Offset) -> Unit = { root, at -> latest(root, at) }
            if (active) listeners += listener
            onDispose { listeners -= listener }
        }
    }
}

val LocalScreenTouches = staticCompositionLocalOf { ScreenTouches() }
