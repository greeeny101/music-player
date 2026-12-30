package io.github.greeeny101.musicplayer.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Where a [PanelDialog] opens. */
enum class DialogPlacement {
    Center,

    /** Over the left of the screen, so Up Next on the right stays in view while the dialog changes it. */
    Left,
}

/**
 * The app's pop-up panel, styled like the EQ dialog: a raised card with a title and a close button,
 * over a dimmed screen. It scrolls if the content is taller than the screen (the tablet uses large text).
 */
@Composable
fun PanelDialog(
    title: String,
    icon: ImageVector,
    onDismiss: () -> Unit,
    width: Dp,
    placement: DialogPlacement = DialogPlacement.Center,
    /** Drawn in the title row, before the close button (the EQ's This song / All songs switch). */
    headerExtra: @Composable RowScope.() -> Unit = {},
    /** False when the content has a list that scrolls by itself, so the title and buttons stay in view. */
    scrolls: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val card: @Composable (Modifier) -> Unit = { cardModifier ->
        Surface(shape = RoundedCornerShape(20.dp), color = colors.surfaceContainerHigh, modifier = cardModifier.width(width)) {
            Column(
                Modifier
                    .then(if (scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, contentDescription = null, tint = colors.primary)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    headerExtra()
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "Close") }
                }
                content()
            }
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        when (placement) {
            DialogPlacement.Center -> card(Modifier)
            // Compose always centres a dialog's content, so for Left the content fills the width and the card sits
            // at its left edge. Compose then can't tell a tap beside the card is "outside", so the layer behind
            // the card closes the dialog instead.
            DialogPlacement.Left -> Box(Modifier.fillMaxWidth()) {
                Spacer(
                    Modifier
                        .matchParentSize()
                        .clickable(interactionSource = null, indication = null, onClickLabel = "Close", onClick = onDismiss),
                )
                card(Modifier.padding(start = 24.dp))
            }
        }
    }
}

/** Fades the bottom edge into [background] while there's more to scroll to. */
fun Modifier.fadeWhileMoreBelow(state: ScrollState, background: Color) = drawWithContent {
    drawContent()
    if (state.canScrollForward) {
        val height = 40.dp.toPx()
        val top = size.height - height
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, background), startY = top, endY = size.height), Offset(0f, top), Size(size.width, height))
    }
}
