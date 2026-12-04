package com.kisisel.maruzkalma.ui.home.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.kisisel.maruzkalma.data.local.entity.TaskEntity
import com.kisisel.maruzkalma.domain.model.TaskType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun TaskEditorSheet(
    editingTask: TaskEntity?,
    defaultType: TaskType = TaskType.ONE_TIME,
    onDismiss: () -> Unit,
    onSave: (
        editingTaskId: Long?,
        title: String,
        type: TaskType,
        resistanceScore: Int,
        smallestFirstStep: String?,
        isOffDayTask: Boolean,
        isWeeklyFocus: Boolean
    ) -> Unit,
    onArchive: (Long) -> Unit
) {
    var title by remember(editingTask) { mutableStateOf(editingTask?.title ?: "") }
    var type by remember(editingTask, defaultType) {
        mutableStateOf(editingTask?.type ?: defaultType)
    }
    var resistanceScore by remember(editingTask) {
        mutableIntStateOf((editingTask?.resistanceScore ?: 5).coerceIn(1, 10))
    }
    var smallestStep by remember(editingTask) {
        mutableStateOf(editingTask?.smallestFirstStep ?: "")
    }
    var isOffDayTask by remember(editingTask) {
        mutableStateOf(editingTask?.isOffDayTask ?: false)
    }
    var isWeeklyFocus by remember(editingTask) {
        mutableStateOf(editingTask?.isWeeklyFocus ?: false)
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val focusManager = LocalFocusManager.current
    val coroutineScope = rememberCoroutineScope()
    val stepBringIntoViewRequester = remember { BringIntoViewRequester() }
    val actionsBringIntoViewRequester = remember { BringIntoViewRequester() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (editingTask == null) "Yeni Görev Ekle" else "Görevi Düzenle",
                style = MaterialTheme.typography.titleLarge
            )

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Görev başlığı") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(
                    onNext = { focusManager.moveFocus(FocusDirection.Down) }
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Görev türü",
                    style = MaterialTheme.typography.labelLarge
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TaskType.entries.forEach { taskType ->
                        FilterChip(
                            selected = type == taskType,
                            onClick = { type = taskType },
                            label = { Text(taskType.labelTr) }
                        )
                    }
                }
            }

            CircularResistanceDial(
                score = resistanceScore,
                onScoreChange = { resistanceScore = it }
            )

            OutlinedTextField(
                value = smallestStep,
                onValueChange = { smallestStep = it },
                label = { Text("En küçük ilk adım (opsiyonel)") },
                placeholder = { Text("Örn. Sadece belgeyi aç, 1 satır yaz") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onDone = { focusManager.clearFocus() }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .bringIntoViewRequester(stepBringIntoViewRequester)
                    .onFocusEvent { focusState ->
                        if (focusState.isFocused) {
                            coroutineScope.launch {
                                delay(180)
                                stepBringIntoViewRequester.bringIntoView()
                                actionsBringIntoViewRequester.bringIntoView()
                            }
                        }
                    }
            )

            EditorSwitchRow(
                title = "Off-Day Görevi",
                subtitle = "Düşük enerjili günlerde görünür kalsın",
                checked = isOffDayTask,
                onCheckedChange = { isOffDayTask = it }
            )

            EditorSwitchRow(
                title = "Haftanın Odak Maruz Bırakması",
                subtitle = "Ana ekranın en üstünde sabit kart olarak durur",
                checked = isWeeklyFocus,
                onCheckedChange = { isWeeklyFocus = it }
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .bringIntoViewRequester(actionsBringIntoViewRequester),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (editingTask != null) {
                    OutlinedButton(
                        onClick = { onArchive(editingTask.id) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Arşivle")
                    }
                }

                Button(
                    onClick = {
                        onSave(
                            editingTask?.id,
                            title,
                            type,
                            resistanceScore,
                            smallestStep,
                            isOffDayTask,
                            isWeeklyFocus
                        )
                    },
                    enabled = title.trim().isNotEmpty(),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (editingTask == null) "Ekle" else "Kaydet")
                }
            }
        }
    }
}

@Composable
private fun EditorSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
