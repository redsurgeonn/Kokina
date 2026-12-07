package com.kisisel.maruzkalma.ui.home.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.kisisel.maruzkalma.ui.components.TactileButton
import com.kisisel.maruzkalma.ui.components.TactileButtonVariant
import com.kisisel.maruzkalma.ui.components.TactileCard
import com.kisisel.maruzkalma.ui.home.ActiveCompleteFlow
import com.kisisel.maruzkalma.ui.theme.LocalSemanticColors
import com.kisisel.maruzkalma.ui.theme.LocalTactileColors

@Composable
fun CompleteDialog(
    flow: ActiveCompleteFlow,
    onDismiss: () -> Unit,
    onConfirm: (postDifficultyScore: Int) -> Unit
) {
    val tactile = LocalTactileColors.current
    val semantic = LocalSemanticColors.current
    // Çıpalama yanlılığını önlemek için nötr 5 ile başlar; önceki direnç gösterilmez.
    var postScore by remember(flow.task.id, flow.pendingEvaluationItem?.completedAtMillis) {
        mutableIntStateOf(5)
    }

    Dialog(onDismissRequest = onDismiss) {
        TactileCard(
            modifier = Modifier.fillMaxWidth(),
            borderColor = semantic.amberEdge,
            edgeColor = semantic.amberEdge,
            contentPadding = PaddingValues(20.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Aslında ne kadar zordu?",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = tactile.onSurface
                    )

                    if (flow.queuePosition != null && flow.queueTotal != null && flow.queueTotal > 0) {
                        val badgeShape = RoundedCornerShape(8.dp)
                        Box(
                            modifier = Modifier
                                .clip(badgeShape)
                                .background(semantic.amberFill)
                                .border(1.5.dp, semantic.amberEdge, badgeShape)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "${flow.queuePosition} / ${flow.queueTotal}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = semantic.onAmber
                            )
                        }
                    }
                }

                Text(
                    text = flow.task.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = tactile.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )

                CircularResistanceDial(
                    score = postScore,
                    onScoreChange = { postScore = it },
                    label = null
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TactileButton(
                        onClick = onDismiss,
                        variant = TactileButtonVariant.SECONDARY,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = if (flow.pendingEvaluationItem != null) "Sonra" else "Vazgeç",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = tactile.onSurface
                        )
                    }

                    TactileButton(
                        onClick = { onConfirm(postScore) },
                        variant = TactileButtonVariant.ACCENT,
                        accentFillOverride = semantic.amberFill,
                        accentEdgeOverride = semantic.amberEdge,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "Onayla",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = semantic.onAmber
                        )
                    }
                }
            }
        }
    }
}
