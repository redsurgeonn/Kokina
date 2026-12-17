package com.kisisel.maruzkalma.ui.home.components

import android.Manifest
import android.app.TimePickerDialog
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.kisisel.maruzkalma.data.local.entity.TaskEntity
import com.kisisel.maruzkalma.domain.habit.HabitGraduationStatus
import com.kisisel.maruzkalma.domain.habit.HabitTrackingMode
import com.kisisel.maruzkalma.domain.model.TaskType
import com.kisisel.maruzkalma.domain.reminder.RoutineReminderConfig
import com.kisisel.maruzkalma.domain.sync.ResolvedFriend
import com.kisisel.maruzkalma.domain.sync.ResolvedSharedItem
import com.kisisel.maruzkalma.domain.sync.SharedCompletionMatcher
import com.kisisel.maruzkalma.ui.components.TactileCard
import com.kisisel.maruzkalma.ui.components.TactileSegmentedControl
import com.kisisel.maruzkalma.ui.theme.LocalSemanticColors
import com.kisisel.maruzkalma.ui.theme.LocalTactileColors
import com.kisisel.maruzkalma.worker.NotificationHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
    ExperimentalLayoutApi::class
)
@Composable
fun TaskEditorSheet(
    editingTask: TaskEntity?,
    editingSharedItem: ResolvedSharedItem? = null,
    defaultType: TaskType = TaskType.ONE_TIME,
    graduationStatus: HabitGraduationStatus? = null,
    initialTrackingMode: HabitTrackingMode = HabitTrackingMode.AUTO,
    initialReminderConfig: RoutineReminderConfig = RoutineReminderConfig(),
    isSignedIn: Boolean = false,
    acceptedFriends: List<ResolvedFriend> = emptyList(),
    onDismiss: () -> Unit,
    onSave: (
        editingTaskId: Long?,
        title: String,
        type: TaskType,
        resistanceScore: Int,
        smallestFirstStep: String?,
        isOffDayTask: Boolean,
        isWeeklyFocus: Boolean,
        trackingMode: HabitTrackingMode,
        reminderConfig: RoutineReminderConfig
    ) -> Unit,
    onSaveShared: (
        title: String,
        type: TaskType,
        partnerId: String,
        friendshipId: String
    ) -> Unit = { _, _, _, _ -> },
    onUpdateShared: (
        itemId: String,
        title: String,
        type: TaskType
    ) -> Unit = { _, _, _ -> },
    onDeleteShared: (String) -> Unit = {},
    onArchive: (Long) -> Unit
) {
    val context = LocalContext.current
    val tactile = LocalTactileColors.current
    val semantic = LocalSemanticColors.current

    val isEditingShared = editingSharedItem != null
    val sharedInitialType = if (editingSharedItem?.item?.itemType == SharedCompletionMatcher.ITEM_TYPE_ROUTINE) {
        TaskType.DAILY_ROUTINE
    } else {
        TaskType.ONE_TIME
    }

    var title by remember(editingTask, editingSharedItem) {
        mutableStateOf(editingTask?.title ?: editingSharedItem?.item?.title ?: "")
    }
    var type by remember(editingTask, editingSharedItem, defaultType) {
        mutableStateOf(
            editingTask?.type
                ?: editingSharedItem?.let { sharedInitialType }
                ?: defaultType
        )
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
    var trackingMode by remember(editingTask, initialTrackingMode) {
        mutableStateOf(initialTrackingMode)
    }
    var reminderEnabled by remember(editingTask, initialReminderConfig) {
        mutableStateOf(initialReminderConfig.enabled)
    }
    var reminderHour by remember(editingTask, initialReminderConfig) {
        mutableIntStateOf(initialReminderConfig.hour.coerceIn(0, 23))
    }
    var reminderMinute by remember(editingTask, initialReminderConfig) {
        mutableIntStateOf(initialReminderConfig.minute.coerceIn(0, 59))
    }
    var followUpOffsetHours by remember(editingTask, initialReminderConfig) {
        mutableIntStateOf(initialReminderConfig.followUpOffsetHours.coerceIn(0, 4))
    }
    var selectedFriend by remember(editingTask) {
        mutableStateOf<ResolvedFriend?>(null)
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            reminderEnabled = true
        }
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
                text = when {
                    isEditingShared -> "Ortak Öğeyi Düzenle"
                    editingTask == null -> "Yeni Görev Ekle"
                    else -> "Görevi Düzenle"
                },
                style = MaterialTheme.typography.titleLarge
            )

            if (editingSharedItem != null) {
                Text(
                    text = "Ortak: ${editingSharedItem.partnerDisplayName}",
                    style = MaterialTheme.typography.labelLarge,
                    color = tactile.onSurfaceVariant
                )
            }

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

            if (!isEditingShared && editingTask == null && isSignedIn) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Paylaşım",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = selectedFriend == null,
                            onClick = { selectedFriend = null },
                            label = { Text("Sadece Ben") }
                        )
                        acceptedFriends.forEach { friend ->
                            FilterChip(
                                selected = selectedFriend?.partnerId == friend.partnerId,
                                onClick = { selectedFriend = friend },
                                label = { Text(friend.displayName) }
                            )
                        }
                    }
                }
            }

            if (!isEditingShared) {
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

                if (type == TaskType.DAILY_ROUTINE) {
                TactileCard(
                    cornerRadius = 14.dp,
                    contentPadding = PaddingValues(12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Zorluk Takibi",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = tactile.onSurface
                        )
                        if (graduationStatus != null) {
                            Text(
                                text = graduationStatus.progressSummaryTr(),
                                style = MaterialTheme.typography.labelMedium,
                                color = tactile.onSurfaceVariant
                            )
                        }
                        TactileSegmentedControl(
                            options = HabitTrackingMode.entries,
                            selected = trackingMode,
                            onSelect = { trackingMode = it },
                            labelProvider = { it.labelTr },
                            activeFillProvider = { semantic.routinesFill },
                            activeEdgeProvider = { semantic.routinesEdge },
                            onActiveProvider = { semantic.onRoutines }
                        )
                    }
                }

                TactileCard(
                    cornerRadius = 14.dp,
                    contentPadding = PaddingValues(12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        EditorSwitchRow(
                            title = "Hatırlatıcı",
                            subtitle = "Başlangıç ve takip kontrol bildirimi",
                            checked = reminderEnabled,
                            onCheckedChange = { enabled ->
                                if (enabled &&
                                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    !NotificationHelper.hasNotificationPermission(context)
                                ) {
                                    notificationPermissionLauncher.launch(
                                        Manifest.permission.POST_NOTIFICATIONS
                                    )
                                } else {
                                    reminderEnabled = enabled
                                }
                            }
                        )

                        if (reminderEnabled) {
                            val timeShape = RoundedCornerShape(10.dp)
                            val formattedTime = "%02d:%02d".format(reminderHour, reminderMinute)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Ana hatırlatma saati",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = tactile.onSurfaceVariant
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(timeShape)
                                        .background(tactile.surfaceVariant)
                                        .border(1.5.dp, semantic.routinesEdge, timeShape)
                                        .clickable {
                                            TimePickerDialog(
                                                context,
                                                { _, h, m ->
                                                    reminderHour = h
                                                    reminderMinute = m
                                                },
                                                reminderHour,
                                                reminderMinute,
                                                true
                                            ).show()
                                        }
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = formattedTime,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = tactile.onSurface
                                    )
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Takip kontrolü (yapılmadıysa)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = tactile.onSurfaceVariant
                                )
                                val offsetOptions = listOf(
                                    0 to "Kapalı",
                                    1 to "+1 saat",
                                    2 to "+2 saat",
                                    3 to "+3 saat",
                                    4 to "+4 saat"
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    offsetOptions.forEach { (hours, label) ->
                                        val selected = followUpOffsetHours == hours
                                        val chipShape = RoundedCornerShape(10.dp)
                                        Box(
                                            modifier = Modifier
                                                .clip(chipShape)
                                                .background(
                                                    if (selected) semantic.routinesFill else tactile.surfaceVariant
                                                )
                                                .border(
                                                    width = 1.5.dp,
                                                    color = if (selected) semantic.routinesEdge else tactile.cardBorder,
                                                    shape = chipShape
                                                )
                                                .clickable { followUpOffsetHours = hours }
                                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                        ) {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (selected) semantic.onRoutines else tactile.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .bringIntoViewRequester(actionsBringIntoViewRequester),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (editingSharedItem != null) {
                    OutlinedButton(
                        onClick = { onDeleteShared(editingSharedItem.item.id) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Sil")
                    }
                } else if (editingTask != null) {
                    OutlinedButton(
                        onClick = { onArchive(editingTask.id) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Arşivle")
                    }
                }

                Button(
                    onClick = {
                        val sharedTarget = editingSharedItem
                        val partner = selectedFriend
                        if (sharedTarget != null) {
                            onUpdateShared(sharedTarget.item.id, title, type)
                        } else if (editingTask == null && partner != null) {
                            onSaveShared(
                                title,
                                type,
                                partner.partnerId,
                                partner.friendshipId
                            )
                        } else {
                            onSave(
                                editingTask?.id,
                                title,
                                type,
                                resistanceScore,
                                smallestStep,
                                isOffDayTask,
                                isWeeklyFocus,
                                trackingMode,
                                RoutineReminderConfig(
                                    enabled = reminderEnabled,
                                    hour = reminderHour,
                                    minute = reminderMinute,
                                    followUpOffsetHours = followUpOffsetHours
                                )
                            )
                        }
                    },
                    enabled = title.trim().isNotEmpty(),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (editingTask == null && !isEditingShared) "Ekle" else "Kaydet")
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
