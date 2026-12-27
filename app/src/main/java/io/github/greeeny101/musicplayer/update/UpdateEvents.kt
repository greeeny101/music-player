package io.github.greeeny101.musicplayer.update

import kotlinx.coroutines.flow.MutableSharedFlow

/** Tells [Updates] that [UpdateReceiver] wrote something down. */
internal object UpdateEvents {
    val changed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
}
