package com.kisisel.maruzkalma.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kisisel.maruzkalma.ui.theme.LocalTactileColors

@Composable
fun TactileCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    containerColor: Color = LocalTactileColors.current.cardBackground,
    borderColor: Color = LocalTactileColors.current.cardBorder,
    edgeColor: Color = LocalTactileColors.current.cardEdge,
    cornerRadius: Dp = 18.dp,
    edgeDepth: Dp = 4.dp,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val shape: Shape = RoundedCornerShape(cornerRadius)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressOffset = if (onClick != null && isPressed) 2.dp else 0.dp
    val bottomPadding = if (onClick != null && isPressed) 1.dp else edgeDepth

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
                .padding(bottom = bottomPadding)
                .offset(y = pressOffset)
                .then(
                    if (onClick != null) {
                        Modifier.clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = onClick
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
    cornerRadius: Dp = 14.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    content: @Composable RowScope.() -> Unit
) {
    val tactile = LocalTactileColors.current
    val shape = RoundedCornerShape(cornerRadius)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val (fillColor, edgeColor, borderColor) = when (variant) {
        TactileButtonVariant.ACCENT -> Triple(
            if (enabled) tactile.accentFill else tactile.mutedFill,
            if (enabled) tactile.accentEdge else tactile.mutedEdge,
            if (enabled) tactile.accentEdge else tactile.cardBorder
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
    val edgeHeight = if (pressed) 1.dp else 3.5.dp
    val shiftY = if (pressed) 2.5.dp else 0.dp

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .padding(top = 3.5.dp)
                .clip(shape)
                .background(edgeColor)
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = edgeHeight)
                .offset(y = shiftY)
                .clip(shape)
                .background(fillColor)
                .border(1.5.dp, borderColor, shape)
                .clickable(
                    enabled = enabled,
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick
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
fun <T> TactileSegmentedControl(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    labelProvider: (T) -> String,
    modifier: Modifier = Modifier
) {
    val tactile = LocalTactileColors.current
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
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .then(
                            if (isSelected) {
                                Modifier
                                    .clip(itemShape)
                                    .background(tactile.accentFill)
                                    .border(1.5.dp, tactile.accentEdge, itemShape)
                            } else {
                                Modifier
                                    .clip(itemShape)
                                    .background(Color.Transparent)
                            }
                        )
                        .clickable { onSelect(option) }
                        .padding(vertical = 10.dp, horizontal = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = labelProvider(option),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) tactile.onAccent else tactile.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
