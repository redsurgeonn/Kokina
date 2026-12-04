package com.kisisel.maruzkalma.ui.home.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kisisel.maruzkalma.ui.home.ActiveTimerFlow
import kotlinx.coroutines.delay

@Composable
fun FocusTimerDialog(
    flow: ActiveTimerFlow,
    onDismiss: () -> Unit,
    onCompleteClick: () -> Unit,
    onSkipClick: () -> Unit
) {
    var remainingSeconds by remember(flow) { mutableIntStateOf(flow.durationMinutes * 60) }
    var isPaused by remember(flow) { mutableStateOf(false) }

    LaunchedEffect(flow, isPaused) {
        while (!isPaused && remainingSeconds > 0) {
            delay(1_000L)
            remainingSeconds -= 1
        }
    }

    val minutes = remainingSeconds / 60
    val seconds = remainingSeconds % 60
    val formattedTime = "%02d:%02d".format(minutes, seconds)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = "Sadece Başla (${flow.durationMinutes} dk)")
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = flow.task.title,
                    style = MaterialTheme.typography.titleMedium
                )
                if (!flow.task.smallestFirstStep.isNullOrBlank()) {
                    Text(
                        text = flow.task.smallestFirstStep,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = if (remainingSeconds == 0) "Süre doldu" else formattedTime,
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Öncesi gerginlik: ${flow.preTensionScore}/10",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (remainingSeconds > 0) {
                        OutlinedButton(onClick = { isPaused = !isPaused }) {
                            Text(if (isPaused) "Devam Et" else "Duraklat")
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
            TextButton(onClick = onDismiss) {
                Text("Kapat")
            }
        }
    )
}
