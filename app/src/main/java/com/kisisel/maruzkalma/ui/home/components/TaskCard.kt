package com.kisisel.maruzkalma.ui.home.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kisisel.maruzkalma.R
import com.kisisel.maruzkalma.data.local.entity.TaskEntity
import com.kisisel.maruzkalma.domain.model.TaskType
import com.kisisel.maruzkalma.ui.components.TactileButton
import com.kisisel.maruzkalma.ui.components.TactileButtonVariant
import com.kisisel.maruzkalma.ui.components.TactileCard
import com.kisisel.maruzkalma.ui.theme.LocalSemanticColors
import com.kisisel.maruzkalma.ui.theme.LocalTactileColors

@Composable
fun TaskCard(
    task: TaskEntity,
    onStartClick: () -> Unit,
    onCompleteClick: () -> Unit,
    onSkipClick: () -> Unit,
    onEditClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tactile = LocalTactileColors.current
    val semantic = LocalSemanticColors.current

    val (accentFill, accentEdge, onAccent) = when (task.type) {
        TaskType.ONE_TIME -> Triple(semantic.tasksFill, semantic.tasksEdge, semantic.onTasks)
        TaskType.DAILY_ROUTINE -> Triple(semantic.routinesFill, semantic.routinesEdge, semantic.onRoutines)
    }

    TactileCard(
        onClick = onEditClick,
        modifier = modifier
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = task.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = tactile.onSurface,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (task.isOffDayTask) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(semantic.offDay)
                                    .border(1.dp, semantic.offDayEdge, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_off_day_sleep),
                                    contentDescription = "Off-Day Görevi",
                                    tint = semantic.onOffDay,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                    }

                    if (!task.smallestFirstStep.isNullOrBlank()) {
                        Text(
                            text = task.smallestFirstStep,
                            style = MaterialTheme.typography.bodyMedium,
                            color = tactile.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularResistanceBadge(score = task.resistanceScore)
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 40.dp, minHeight = 40.dp)
                            .clickable(onClick = onSkipClick),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Pas",
                            style = MaterialTheme.typography.labelLarge,
                            color = tactile.onSurfaceVariant
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TactileButton(
                    onClick = onStartClick,
                    variant = TactileButtonVariant.ACCENT,
                    accentFillOverride = accentFill,
                    accentEdgeOverride = accentEdge,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PlayArrow,
                        contentDescription = null,
                        tint = onAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Başla",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = onAccent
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
            }
        }
    }
}
