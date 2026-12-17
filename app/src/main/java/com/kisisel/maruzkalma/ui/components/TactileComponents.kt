package com.kisisel.maruzkalma.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kisisel.maruzkalma.ui.theme.LocalSemanticColors
import com.kisisel.maruzkalma.ui.theme.LocalTactileColors

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TactileCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    containerColor: Color = LocalTactileColors.current.cardBackground,
    borderColor: Color = LocalTactileColors.current.cardBorder,
    edgeColor: Color = LocalTactileColors.current.cardEdge,
    cornerRadius: Dp = 18.dp,
    edgeDepth: Dp = 3.5.dp,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val view = LocalView.current
    val shape: Shape = RoundedCornerShape(cornerRadius)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val interactive = onClick != null || onLongClick != null
    val pressProgress by animateFloatAsState(
        targetValue = if (interactive && isPressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium),
        label = "tactile_card_press"
    )

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .padding(top = edgeDepth)
                .clip(shape)
                .background(edgeColor)
        )

        Surface(
            shape = shape,
            color = containerColor,
            border = BorderStroke(1.5.dp, borderColor),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = edgeDepth)
                .graphicsLayer { translationY = pressProgress * 2.dp.toPx() }
                .then(
                    if (interactive) {
                        Modifier.combinedClickable(
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = { onClick?.invoke() },
                            onLongClick = onLongClick?.let { longAction ->
                                {
                                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                    longAction()
                                }
                            }
                        )
                    } else {
                        Modifier
                    }
                )
        ) {
            Column(
                modifier = Modifier.padding(contentPadding),
                content = content
            )
        }
    }
}

enum class TactileButtonVariant {
    ACCENT,
    SECONDARY,
    GHOST
}

@Composable
fun TactileButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    variant: TactileButtonVariant = TactileButtonVariant.ACCENT,
    accentFillOverride: Color? = null,
    accentEdgeOverride: Color? = null,
    cornerRadius: Dp = 14.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    content: @Composable RowScope.() -> Unit
) {
    val tactile = LocalTactileColors.current
    val view = LocalView.current
    val shape = RoundedCornerShape(cornerRadius)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val resolvedAccentFill = accentFillOverride ?: tactile.accentFill
    val resolvedAccentEdge = accentEdgeOverride ?: tactile.accentEdge

    val (fillColor, edgeColor, borderColor) = when (variant) {
        TactileButtonVariant.ACCENT -> Triple(
            if (enabled) resolvedAccentFill else tactile.mutedFill,
            if (enabled) resolvedAccentEdge else tactile.mutedEdge,
            if (enabled) resolvedAccentEdge else tactile.cardBorder
        )
        TactileButtonVariant.SECONDARY -> Triple(
            tactile.mutedFill,
            tactile.mutedEdge,
            tactile.cardBorder
        )
        TactileButtonVariant.GHOST -> Triple(
            tactile.cardBackground,
            tactile.cardEdge,
            tactile.cardBorder
        )
    }

    val pressed = enabled && isPressed
    val pressProgress by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium),
        label = "tactile_button_press"
    )

    Box(
        modifier = modifier,
        propagateMinConstraints = true
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .padding(top = 3.5.dp)
                .clip(shape)
                .background(edgeColor)
        )

        Box(
            modifier = Modifier
                .padding(bottom = 3.5.dp)
                .graphicsLayer { translationY = pressProgress * 2.5.dp.toPx() }
                .clip(shape)
                .background(fillColor)
                .border(1.5.dp, borderColor, shape)
                .clickable(
                    enabled = enabled,
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        onClick()
                    }
                )
                .padding(contentPadding),
            contentAlignment = Alignment.Center
        ) {
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }
    }
}

@Composable
fun TactileFab(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val semantic = LocalSemanticColors.current
    val view = LocalView.current
    val shape = RoundedCornerShape(16.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val edgeHeight = if (isPressed) 1.dp else 3.5.dp
    val shiftY = if (isPressed) 2.5.dp else 0.dp

    Box(modifier = modifier.size(width = 58.dp, height = 60.dp)) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .padding(top = 3.5.dp)
                .clip(shape)
                .background(semantic.amberEdge)
        )

        Box(
            modifier = Modifier
                .matchParentSize()
                .padding(bottom = edgeHeight)
                .offset(y = shiftY)
                .clip(shape)
                .background(semantic.amberFill)
                .border(1.5.dp, semantic.amberEdge, shape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        onClick()
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            content()
        }
    }
}

@Composable
fun <T> TactileSegmentedControl(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    labelProvider: (T) -> String,
    modifier: Modifier = Modifier,
    activeFillProvider: ((T) -> Color)? = null,
    activeEdgeProvider: ((T) -> Color)? = null,
    onActiveProvider: ((T) -> Color)? = null
) {
    val tactile = LocalTactileColors.current
    val view = LocalView.current
    val outerShape = RoundedCornerShape(16.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(outerShape)
            .background(tactile.surfaceVariant)
            .border(1.5.dp, tactile.cardBorder, outerShape)
            .padding(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            options.forEach { option ->
                val isSelected = option == selected
                val itemShape = RoundedCornerShape(12.dp)
                val activeFill = activeFillProvider?.invoke(option) ?: tactile.accentFill
                val activeEdge = activeEdgeProvider?.invoke(option) ?: tactile.accentEdge
                val onActive = onActiveProvider?.invoke(option) ?: tactile.onAccent

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .then(
                            if (isSelected) {
                                Modifier
                                    .clip(itemShape)
                                    .background(activeFill)
                                    .border(1.5.dp, activeEdge, itemShape)
                            } else {
                                Modifier
                                    .clip(itemShape)
                                    .background(Color.Transparent)
                            }
                        )
                        .clickable {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            onSelect(option)
                        }
                        .padding(vertical = 10.dp, horizontal = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = labelProvider(option),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) onActive else tactile.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
