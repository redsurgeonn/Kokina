package com.kisisel.maruzkalma.ui.home.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kisisel.maruzkalma.domain.model.SkipReason
import com.kisisel.maruzkalma.ui.home.ActiveSkipFlow

@Composable
fun SkipDialog(
    flow: ActiveSkipFlow,
    onDismiss: () -> Unit,
    onSelectReason: (SkipReason) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "Bugün Pas Geç") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = flow.task.title,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "Bugün olmaması sorun değil. Sadece gelecek haftaki örüntüyü görmek için bir neden seç:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SkipReason.entries.forEach { reason ->
                    FilledTonalButton(
                        onClick = { onSelectReason(reason) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(text = reason.labelTr)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("İptal")
            }
        }
    )
}
