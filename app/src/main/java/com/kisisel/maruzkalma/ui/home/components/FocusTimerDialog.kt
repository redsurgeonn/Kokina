package com.kisisel.maruzkalma.ui.home.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kisisel.maruzkalma.timer.RunningFocusTimer
import com.kisisel.maruzkalma.ui.components.DoableFrogMascot
import com.kisisel.maruzkalma.ui.components.FrogMood
import com.kisisel.maruzkalma.ui.theme.LocalSemanticColors
import com.kisisel.maruzkalma.ui.theme.LocalTactileColors

@Composable
fun FocusTimerDialog(
    timer: RunningFocusTimer,
    onTogglePause: () -> Unit,
    onMinimize: () -> Unit,
    onStop: () -> Unit,
    onCompleteClick: () -> Unit,
    onSkipClick: () -> Unit
) {
    val tactile = LocalTactileColors.current
    val semantic = LocalSemanticColors.current

    val remaining = timer.remainingSeconds.coerceAtLeast(0)
    val formattedTime = "%02d:%02d".format(remaining / 60, remaining % 60)

    AlertDialog(
        onDismissRequest = onMinimize,
        title = {
            Text(text = "Sadece Başla (${timer.durationMinutes} dk)")
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = timer.taskTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = tactile.onSurface
                )
                if (!timer.smallestFirstStep.isNullOrBlank()) {
                    Text(
                        text = timer.smallestFirstStep,
                        style = MaterialTheme.typography.bodyMedium,
                        color = tactile.onSurfaceVariant
                    )
                }
                DoableFrogMascot(
                    mood = FrogMood.FOCUSED,
                    modifier = Modifier.size(56.dp)
                )
                Text(
                    text = if (remaining == 0) "Süre doldu" else formattedTime,
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = semantic.amberFill
                )
                Text(
                    text = "Öncesi gerginlik: ${timer.preTensionScore}/10",
                    style = MaterialTheme.typography.labelMedium,
                    color = tactile.onSurfaceVariant
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (remaining > 0) {
                        OutlinedButton(onClick = onTogglePause) {
                            Text(if (timer.isPaused) "Devam Et" else "Duraklat")
                        }
                    }
                    TextButton(onClick = onSkipClick) {
                        Text("Bugün Pas")
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onCompleteClick) {
                Text("Tamamla")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onStop) {
                    Text("Durdur")
                }
                TextButton(onClick = onMinimize) {
                    Text("Küçült")
                }
            }
        }
    )
}
