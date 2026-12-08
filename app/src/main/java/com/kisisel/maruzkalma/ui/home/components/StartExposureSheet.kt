package com.kisisel.maruzkalma.ui.home.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kisisel.maruzkalma.data.local.entity.TaskEntity

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StartExposureSheet(
    task: TaskEntity,
    onDismiss: () -> Unit,
    onStartTimer: (preTensionScore: Int, durationMinutes: Int) -> Unit,
    onOpenCustomFocus: (preTensionScore: Int) -> Unit,
    onContinueWithoutTimer: (preTensionScore: Int) -> Unit
) {
    var preTension by remember(task.id) {
        mutableIntStateOf(task.resistanceScore.coerceIn(1, 10))
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = task.title,
                style = MaterialTheme.typography.titleLarge
            )

            if (!task.smallestFirstStep.isNullOrBlank()) {
                Text(
                    text = "En küçük ilk adım: ${task.smallestFirstStep}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            ScoreSelector(
                label = "Şu anki gerginlik / direnç",
                score = preTension,
                onScoreChange = { preTension = it },
                helperText = "Başlamadan önce zihninde hissettiğin direnci işaretle."
            )

            Text(
                text = "İstersen \"Sadece Başla\" sayacı aç; süre dolunca durabilir veya devam edebilirsin.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { onStartTimer(preTension, 2) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("2 dk Başla")
                }
                FilledTonalButton(
                    onClick = { onStartTimer(preTension, 5) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("5 dk Başla")
                }
            }

            FilledTonalButton(
                onClick = { onOpenCustomFocus(preTension) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Özel Odak Modu (Süre / Mola / Ses)")
            }

            TextButton(
                onClick = { onContinueWithoutTimer(preTension) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Sayaçsız devam et ve tamamla")
            }
        }
    }
}
