package com.kisisel.maruzkalma.ui.home.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kisisel.maruzkalma.ui.home.ActiveCompleteFlow

@Composable
fun CompleteDialog(
    flow: ActiveCompleteFlow,
    onDismiss: () -> Unit,
    onConfirm: (preTensionScore: Int, postDifficultyScore: Int) -> Unit
) {
    val initialPre = (flow.preTensionFromStart ?: flow.task.resistanceScore).coerceIn(1, 10)
    var preScore by remember(flow) { mutableIntStateOf(initialPre) }
    var postScore by remember(flow) {
        mutableIntStateOf((initialPre - 2).coerceIn(1, 10))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "Beklenti İhlali Kaydı") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = flow.task.title,
                    style = MaterialTheme.typography.titleMedium
                )

                if (flow.preTensionFromStart == null) {
                    ScoreSelector(
                        label = "Öncesi gerginlik / direnç",
                        score = preScore,
                        onScoreChange = { preScore = it },
                        helperText = "Başlamadan önce tahmin ettiğin direnç (varsayılan görev puanı)."
                    )
                } else {
                    Text(
                        text = "Öncesi gerginlik: ${flow.preTensionFromStart}/10" +
                            (flow.usedTimerMinutes?.let { " · Sayaç: $it dk" } ?: ""),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                ScoreSelector(
                    label = "Aslında ne kadar zorladı?",
                    score = postScore,
                    onScoreChange = { postScore = it },
                    helperText = "Gerçekleşen zorluk beklentinden farklıysa zihin bunu öğrenir."
                )
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(preScore, postScore) }) {
                Text("Kaydet")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Vazgeç")
            }
        }
    )
}
