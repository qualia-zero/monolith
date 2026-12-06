package com.monolith.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
fun monolithSelectedContainerColor(): Color =
    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)

@Composable
fun monolithSelectedDialogOptionColor(): Color =
    MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)

/**
 * Highlights a selected list row with a primary-tinted background,
 * a crisp start accent bar, and subtle top/bottom borders across all themes.
 */
fun Modifier.monolithSelectedRow(isSelected: Boolean): Modifier = composed {
    if (!isSelected) return@composed this
    val primary = MaterialTheme.colorScheme.primary
    val bgColor = primary.copy(alpha = 0.16f)
    val borderColor = primary.copy(alpha = 0.35f)
    this
        .background(bgColor)
        .drawBehind {
            val barWidth = 3.5.dp.toPx()
            val strokeHeight = 1.dp.toPx()
            drawRect(
                color = primary,
                topLeft = Offset.Zero,
                size = Size(width = barWidth, height = size.height),
            )
            drawRect(
                color = borderColor,
                topLeft = Offset.Zero,
                size = Size(width = size.width, height = strokeHeight),
            )
            drawRect(
                color = borderColor,
                topLeft = Offset(0f, size.height - strokeHeight),
                size = Size(width = size.width, height = strokeHeight),
            )
        }
}
