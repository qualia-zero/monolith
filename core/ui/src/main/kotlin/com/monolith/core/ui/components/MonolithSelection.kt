package com.monolith.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableChipElevation
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.monolith.core.ui.theme.LocalMonolithButtonShape

@Composable
fun monolithSelectedContainerColor(): Color =
    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)

@Composable
fun monolithSelectedDialogOptionColor(): Color =
    MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)

/**
 * High-contrast FilterChip that keeps a visible border on both selected and
 * unselected states, using solid primary fill for selected chips so the active
 * choice is always unmistakable across all Monolith themes.
 */
@Composable
fun MonolithFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    shape: Shape = LocalMonolithButtonShape.current,
    elevation: SelectableChipElevation? = FilterChipDefaults.filterChipElevation(),
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = label,
        modifier = modifier,
        enabled = enabled,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        shape = shape,
        elevation = elevation,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Color.Transparent,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedLeadingIconColor = MaterialTheme.colorScheme.primary,
            selectedTrailingIconColor = MaterialTheme.colorScheme.primary,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = enabled,
            selected = selected,
            borderColor = MaterialTheme.colorScheme.outline,
            selectedBorderColor = MaterialTheme.colorScheme.outline,
            borderWidth = 1.dp,
            selectedBorderWidth = 1.dp,
        ),
    )
}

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
