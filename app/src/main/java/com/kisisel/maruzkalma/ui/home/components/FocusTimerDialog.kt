package com.kisisel.maruzkalma.ui.home.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.kisisel.maruzkalma.domain.focus.ActiveFocusSession
import com.kisisel.maruzkalma.domain.focus.FocusPhase
import com.kisisel.maruzkalma.ui.components.KokinaMascot
import com.kisisel.maruzkalma.ui.components.KokinaMood
import com.kisisel.maruzkalma.ui.components.TactileButton
import com.kisisel.maruzkalma.ui.components.TactileButtonVariant
import com.kisisel.maruzkalma.ui.components.TactileCard
import com.kisisel.maruzkalma.ui.theme.LocalSemanticColors
import com.kisisel.maruzkalma.ui.theme.LocalTactileColors
import kotlinx.coroutines.delay

@Composable
fun FocusTimerDialog(
    session: ActiveFocusSession,
    onTogglePause: () -> Unit,
    onMinimize: () -> Unit,
    onStop: () -> Unit,
    onCompleteClick: () -> Unit,
    onSkipClick: () -> Unit
) {
    val tactile = LocalTactileColors.current
    val semantic = LocalSemanticColors.current

    // Yalnızca diyalog ekranda görünürken görsel saati yeniler; arka planda sıfır döngü.
    var nowMillis by remember(session.endTimeMillis, session.isPaused) {
        mutableLongStateOf(System.currentTimeMillis())
    }
    LaunchedEffect(session.endTimeMillis, session.isPaused) {
        while (!session.isPaused) {
            nowMillis = System.currentTimeMillis()
            if (nowMillis >= session.endTimeMillis) break
            delay(1_000L)
        }
    }

    val remaining = session.remainingSecondsAt(nowMillis)
    val formattedTime = "%02d:%02d".format(remaining / 60, remaining % 60)
    val headerLabel = if (session.phase == FocusPhase.BREAK) {
        "Mola (${session.breakMinutes} dk)"
    } else {
        val cycleText = if (session.totalCycles > 1) {
            " • ${session.currentCycle}/${session.totalCycles}"
        } else {
            ""
        }
        "Odak (${session.focusMinutes} dk)$cycleText"
    }

    Dialog(onDismissRequest = onMinimize) {
        TactileCard(
            modifier = Modifier.fillMaxWidth(),
            borderColor = semantic.amberEdge,
            edgeColor = semantic.amberEdge,
            contentPadding = PaddingValues(20.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = headerLabel,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = tactile.onSurface
                )

                if (!session.taskTitle.isNullOrBlank()) {
                    Text(
                        text = session.taskTitle,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = tactile.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }

                if (!session.smallestFirstStep.isNullOrBlank()) {
                    Text(
                        text = session.smallestFirstStep,
                        style = MaterialTheme.typography.bodyMedium,
                        color = tactile.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }

                KokinaMascot(
                    mood = if (remaining == 0) KokinaMood.PROUD else KokinaMood.FOCUSED,
                    modifier = Modifier.size(64.dp)
                )

                Text(
                    text = if (remaining == 0) "Süre doldu" else formattedTime,
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = semantic.amberFill
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (remaining > 0) {
                        TactileButton(
                            onClick = onTogglePause,
                            variant = TactileButtonVariant.SECONDARY
                        ) {
                            Text(
                                text = if (session.isPaused) "Devam Et" else "Duraklat",
                                style = MaterialTheme.typography.labelLarge,
                                color = tactile.onSurface
                            )
                        }
                    }
                    if (session.taskId != null) {
                        TextButton(onClick = onSkipClick) {
                            Text("Bugün Pas")
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TactileButton(
                        onClick = onStop,
                        variant = TactileButtonVariant.GHOST,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "Durdur",
                            style = MaterialTheme.typography.labelLarge,
                            color = tactile.onSurfaceVariant
                        )
                    }
                    TactileButton(
                        onClick = onMinimize,
                        variant = TactileButtonVariant.SECONDARY,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "Küçült",
                            style = MaterialTheme.typography.labelLarge,
                            color = tactile.onSurface
                        )
                    }
                }

                if (session.taskId != null) {
                    TactileButton(
                        onClick = onCompleteClick,
                        variant = TactileButtonVariant.ACCENT,
                        accentFillOverride = semantic.amberFill,
                        accentEdgeOverride = semantic.amberEdge,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Görevi Tamamla",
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
