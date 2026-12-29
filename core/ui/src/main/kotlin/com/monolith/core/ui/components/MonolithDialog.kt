package com.monolith.core.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.monolith.core.ui.theme.LocalMonolithButtonShape
import com.monolith.core.ui.theme.clearFocusOnTap

/**
 * Unified Monolith dialog with theme-matched cut-corner frame, subtle border,
 * and consistent bottom button alignment (dismiss left, confirm right).
 */
@Composable
fun MonolithDialog(
    onDismissRequest: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    wide: Boolean = false,
    dismissLabel: String? = null,
    onDismissClick: (() -> Unit)? = null,
    dismissEnabled: Boolean = true,
    confirmLabel: String? = null,
    onConfirmClick: (() -> Unit)? = null,
    confirmEnabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val maxDialogHeight = (LocalConfiguration.current.screenHeightDp * 0.85f).dp
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val enterAnim = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            enterAnim.animateTo(1f, tween(durationMillis = 150, easing = FastOutSlowInEasing))
        }
        Surface(
            modifier = modifier
                .fillMaxWidth(if (wide) 0.94f else 0.88f)
                .heightIn(max = maxDialogHeight)
                .clearFocusOnTap()
                .graphicsLayer {
                    val p = enterAnim.value
                    alpha = p
                    scaleX = 0.92f + 0.08f * p
                    scaleY = 0.92f + 0.08f * p
                },
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            tonalElevation = 8.dp,
            shadowElevation = 14.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    content = content,
                )

                if (dismissLabel != null || confirmLabel != null) {
                    val buttonBorderColor = MaterialTheme.colorScheme.outline
                    val disabledBorderColor = MaterialTheme.colorScheme.outlineVariant
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (confirmLabel != null && onConfirmClick != null) {
                            OutlinedButton(
                                onClick = onConfirmClick,
                                enabled = confirmEnabled,
                                modifier = Modifier.fillMaxWidth(),
                                shape = LocalMonolithButtonShape.current,
                                border = BorderStroke(
                                    1.dp,
                                    if (confirmEnabled) buttonBorderColor else disabledBorderColor,
                                ),
                            ) {
                                Text(
                                    text = confirmLabel,
                                    maxLines = 2,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                        if (dismissLabel != null && onDismissClick != null) {
                            OutlinedButton(
                                onClick = onDismissClick,
                                enabled = dismissEnabled,
                                modifier = Modifier.fillMaxWidth(),
                                shape = LocalMonolithButtonShape.current,
                                border = BorderStroke(
                                    1.dp,
                                    if (dismissEnabled) buttonBorderColor else disabledBorderColor,
                                ),
                            ) {
                                Text(
                                    text = dismissLabel,
                                    maxLines = 2,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Bordered selectable option row for use inside [MonolithDialog].
 */
@Composable
fun MonolithDialogOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    subtitleContent: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val primary = MaterialTheme.colorScheme.primary
    val outline = MaterialTheme.colorScheme.outlineVariant
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = CutCornerShape(8.dp),
        color = if (selected) {
            monolithSelectedDialogOptionColor()
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        border = BorderStroke(
            width = if (selected) 1.3.dp else 1.dp,
            color = if (selected) primary else outline,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(
                selected = selected,
                onClick = onClick,
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                )
                if (subtitleContent != null) {
                    subtitleContent()
                } else if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (trailing != null) {
                Box { trailing() }
            }
        }
    }
}
