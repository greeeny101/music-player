package io.github.greeeny101.musicplayer.ui.components

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Dragging rows of a LazyColumn into a new order by a handle, written here rather than added as a library
 * (decided 2026-12-21). While the finger moves, [onMove] swaps rows in the screen's own copy of the list, so
 * the other rows slide aside; when it lifts, [onDrop] is called once with where the row started and ended.
 * Dragging near the top or bottom edge scrolls the list.
 *
 * The rows must have keys, and the dragged row should be drawn [draggingOffset] lower than its place
 * (see [isDragging]).
 */
class ReorderState(private val listState: LazyListState, private val scope: CoroutineScope) {

    var onMove: (from: Int, to: Int) -> Unit = { _, _ -> }
    var onDrop: (key: Any, from: Int, to: Int) -> Unit = { _, _, _ -> }

    /** The key of the row being dragged, or null. */
    var draggingKey by mutableStateOf<Any?>(null)
        private set
    private var draggingIndex by mutableIntStateOf(-1)
    private var startIndex = -1
    private var startOffset = 0
    private var dragged by mutableFloatStateOf(0f)
    private var autoScroll: Job? = null

    private val draggingInfo: LazyListItemInfo?
        get() = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == draggingIndex }

    fun isDragging(key: Any) = draggingKey == key

    /** How far below its place in the list the dragged row is drawn, so it stays under the finger. */
    val draggingOffset: Float
        get() = draggingInfo?.let { startOffset + dragged - it.offset } ?: 0f

    fun start(key: Any) {
        val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return
        draggingKey = key
        draggingIndex = info.index
        startIndex = info.index
        startOffset = info.offset
        dragged = 0f
    }

    fun drag(dy: Float) {
        if (draggingKey == null) return
        dragged += dy
        val item = draggingInfo ?: return
        val middle = item.offset + draggingOffset + item.size / 2f
        val target = listState.layoutInfo.visibleItemsInfo.firstOrNull {
            it.index != item.index && middle.toInt() in it.offset..(it.offset + it.size)
        }
        if (target != null) {
            // The list keeps its first visible row in view by key, so moving that row would scroll the list
            // along with it (pushing the dragged row out of view, which ends the drag). Asking for the same
            // position at the next layout keeps the list still.
            val firstIndex = listState.firstVisibleItemIndex
            if (item.index == firstIndex || target.index == firstIndex) {
                listState.requestScrollToItem(firstIndex, listState.firstVisibleItemScrollOffset)
            }
            onMove(item.index, target.index)
            draggingIndex = target.index
        }
        startAutoScroll()
    }

    fun end() {
        val key = draggingKey ?: return
        val from = startIndex
        val to = draggingIndex
        autoScroll?.cancel()
        draggingKey = null
        draggingIndex = -1
        dragged = 0f
        onDrop(key, from, to)
    }

    /** How far the dragged row sticks out past the top (negative) or bottom (positive) of the list. */
    private fun beyondEdge(): Float {
        val item = draggingInfo ?: return 0f
        val top = item.offset + draggingOffset
        val bottom = top + item.size
        val info = listState.layoutInfo
        return when {
            bottom > info.viewportEndOffset -> bottom - info.viewportEndOffset
            top < info.viewportStartOffset -> top - info.viewportStartOffset
            else -> 0f
        }
    }

    private fun startAutoScroll() {
        if (autoScroll?.isActive == true || beyondEdge() == 0f) return
        autoScroll = scope.launch {
            while (draggingKey != null) {
                val beyond = beyondEdge()
                if (beyond == 0f) break
                // Faster the further past the edge, gently at first.
                listState.scrollBy((beyond / 4f).coerceIn(-MAX_SCROLL_PX, MAX_SCROLL_PX))
                drag(0f)
                delay(16)
            }
        }
    }

    private companion object {
        const val MAX_SCROLL_PX = 24f
    }
}

@Composable
fun rememberReorderState(listState: LazyListState): ReorderState {
    val scope = rememberCoroutineScope()
    return remember(listState) { ReorderState(listState, scope) }
}

/** Makes this (a row's handle) start dragging the row with [key]. */
fun Modifier.dragHandle(state: ReorderState, key: Any): Modifier = pointerInput(state, key) {
    detectDragGestures(
        onDragStart = { state.start(key) },
        onDragEnd = { state.end() },
        onDragCancel = { state.end() },
    ) { change, amount ->
        change.consume()
        state.drag(amount.y)
    }
}
