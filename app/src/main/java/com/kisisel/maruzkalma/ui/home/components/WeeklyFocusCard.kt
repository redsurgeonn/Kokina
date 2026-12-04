package com.kisisel.maruzkalma.ui.home.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kisisel.maruzkalma.data.local.entity.TaskEntity
import com.kisisel.maruzkalma.data.local.entity.TaskLogEntity
import com.kisisel.maruzkalma.ui.components.TactileButton
import com.kisisel.maruzkalma.ui.components.TactileButtonVariant
import com.kisisel.maruzkalma.ui.components.TactileCard
import com.kisisel.maruzkalma.ui.theme.LocalSemanticColors
import com.kisisel.maruzkalma.ui.theme.LocalTactileColors

@Composable
fun WeeklyFocusCard(
    task: TaskEntity,
    todayLog: TaskLogEntity?,
    recentPreScores: List<Int>,
    onStartClick: () -> Unit,
    onCompleteClick: () -> Unit,
    onSkipClick: () -> Unit,
    onEditClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tactile = LocalTactileColors.current
    val semantic = LocalSemanticColors.current

    TactileCard(
        onClick = onEditClick,
        modifier = modifier,
        borderColor = semantic.amberEdge,
        edgeColor = semantic.amberEdge
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CenterFocusStrong,
                        contentDescription = null,
                        tint = semantic.amberFill,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Haftanın Odağı",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = semantic.amberFill
                    )
                }

                CircularResistanceBadge(
                    score = task.resistanceScore,
                    size = 38.dp
                )
            }

            Text(
                text = task.title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = tactile.onSurface
            )

            if (!task.smallestFirstStep.isNullOrBlank()) {
                Text(
                    text = task.smallestFirstStep,
                    style = MaterialTheme.typography.bodyMedium,
                    color = tactile.onSurfaceVariant
                )
            }

            if (recentPreScores.isNotEmpty()) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = tactile.surfaceVariant
                ) {
                    Text(
                        text = "Son gerginlik: ${recentPreScores.joinToString(" → ")}",
                        style = MaterialTheme.typography.labelMedium,
                        color = tactile.onSurface,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            if (todayLog == null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TactileButton(
                        onClick = onStartClick,
                        variant = TactileButtonVariant.ACCENT,
                        accentFillOverride = semantic.amberFill,
                        accentEdgeOverride = semantic.amberEdge,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                        modifier = Modifier.weight(1.3f)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PlayArrow,
                            contentDescription = null,
                            tint = semantic.onAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Başla",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = semantic.onAmber
                        )
                    }

                    TactileButton(
                        onClick = onCompleteClick,
                        variant = TactileButtonVariant.SECONDARY,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Check,
                            contentDescription = null,
                            tint = tactile.onSurface,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Tik",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = tactile.onSurface
                        )
                    }

                    TactileButton(
                        onClick = onSkipClick,
                        variant = TactileButtonVariant.GHOST,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp)
                    ) {
                        Text(
                            text = "Pas",
                            style = MaterialTheme.typography.labelLarge,
                            color = tactile.onSurfaceVariant
                        )
                    }
                }
            } else {
                val statusLabel = todayLog.skipReason?.let {
                    "Bugün pas geçildi · ${it.labelTr}"
                } ?: "Bugün tamamlandı"
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = semantic.amberFill
                )
            }
        }
    }
}
