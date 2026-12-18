package io.github.greeeny101.musicplayer.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.min

/**
 * A mixing-desk style vertical fader. [value] runs 0..1 from bottom to top.
 * Touch anywhere on it to jump there, then drag. [bipolar] fills from the centre (for EQ).
 * [onValueChangeFinished] runs once when the finger lifts, for work too slow to do on every move.
 */
@Composable
fun VerticalFader(
    value: Float,
    onValueChange: (Float) -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    bipolar: Boolean = false,
    color: Color = MaterialTheme.colorScheme.primary,
    onValueChangeFinished: () -> Unit = {},
) {
    val onChange by rememberUpdatedState(onValueChange)
    val onFinished by rememberUpdatedState(onValueChangeFinished)
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val capColor = MaterialTheme.colorScheme.onSurface
    val tickColor = MaterialTheme.colorScheme.outline

    Canvas(
        modifier
            .semantics {
                this.contentDescription = contentDescription
                progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f)
                setProgress { target ->
                    onChange(target.coerceIn(0f, 1f))
                    onFinished()
                    true
                }
            }
            .pointerInput(Unit) {
                val capHalf = 10.dp.toPx()
                fun valueAt(y: Float): Float {
                    val usable = (size.height - 2 * capHalf).coerceAtLeast(1f)
                    return (1f - (y - capHalf) / usable).coerceIn(0f, 1f)
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    onChange(valueAt(down.position.y))
                    drag(down.id) { change ->
                        onChange(valueAt(change.position.y))
                        change.consume()
                    }
                    onFinished()
                }
            },
    ) {
        val capHalf = 10.dp.toPx()
        val cx = size.width / 2
        val top = capHalf
        val bottom = size.height - capHalf
        val trackWidth = 6.dp.toPx()
        val radius = CornerRadius(trackWidth / 2)

        drawRoundRect(
            color = trackColor,
            topLeft = Offset(cx - trackWidth / 2, top),
            size = Size(trackWidth, bottom - top),
            cornerRadius = radius,
        )

        // Scale ticks either side of the track, like a hardware fader.
        val tickLength = 6.dp.toPx()
        for (i in 0..10) {
            val y = bottom - i * (bottom - top) / 10
            val length = if (i % 5 == 0) tickLength * 1.6f else tickLength
            drawLine(tickColor, Offset(cx - trackWidth - length, y), Offset(cx - trackWidth, y), strokeWidth = 1.dp.toPx())
            drawLine(tickColor, Offset(cx + trackWidth, y), Offset(cx + trackWidth + length, y), strokeWidth = 1.dp.toPx())
        }

        val y = bottom - value * (bottom - top)
        val from = if (bipolar) (top + bottom) / 2 else bottom
        drawRoundRect(
            color = color,
            topLeft = Offset(cx - trackWidth / 2, min(y, from)),
            size = Size(trackWidth, abs(from - y)),
            cornerRadius = radius,
        )

        val capWidth = min(size.width - 4.dp.toPx(), 44.dp.toPx())
        drawRoundRect(
            color = capColor,
            topLeft = Offset(cx - capWidth / 2, y - capHalf),
            size = Size(capWidth, capHalf * 2),
            cornerRadius = CornerRadius(4.dp.toPx()),
        )
        drawLine(
            color = color,
            start = Offset(cx - capWidth / 2 + 5.dp.toPx(), y),
            end = Offset(cx + capWidth / 2 - 5.dp.toPx(), y),
            strokeWidth = 3.dp.toPx(),
        )
    }
}
