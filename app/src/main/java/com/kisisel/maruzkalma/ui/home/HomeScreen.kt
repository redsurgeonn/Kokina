package com.kisisel.maruzkalma.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kisisel.maruzkalma.domain.model.LogStatus
import com.kisisel.maruzkalma.ui.home.components.CompleteDialog
import com.kisisel.maruzkalma.ui.home.components.FocusTimerDialog
import com.kisisel.maruzkalma.ui.home.components.SkipDialog
import com.kisisel.maruzkalma.ui.home.components.StartExposureSheet
import com.kisisel.maruzkalma.ui.home.components.TaskCard
import com.kisisel.maruzkalma.ui.home.components.TaskEditorSheet
import com.kisisel.maruzkalma.ui.home.components.WeeklyFocusCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onNavigateToSettings: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.snackbarMessage) {
        val message = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.consumeSnackbar()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Maruz Kalma",
                            style = MaterialTheme.typography.titleLarge
                        )
                        if (state.currentDateKey.isNotEmpty()) {
                            Text(
                                text = state.currentDateKey,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    FilterChip(
                        selected = state.isOffDayMode,
                        onClick = { viewModel.toggleOffDayMode(!state.isOffDayMode) },
                        label = {
                            Text(
                                text = if (state.isOffDayMode) "Off-Day Açık" else "Off-Day Modu"
                            )
                        }
                    )
                    IconButton(onClick = onNavigateToSettings) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = "Ayarlar"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = viewModel::openCreateTaskEditor,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = "Yeni görev ekle"
                )
            }
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = 88.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (state.isOffDayMode) {
                item(key = "off_day_banner") {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Düşük enerji modu açık. Yalnızca hafif Off-Day görevleri gösteriliyor" +
                                if (state.hiddenHeavyTaskCount > 0) {
                                    " (${state.hiddenHeavyTaskCount} ağır görev sakince gizlendi)."
                                } else {
                                    "."
                                },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            val focusTask = state.weeklyFocusTask
            if (focusTask != null) {
                item(key = "weekly_focus_${focusTask.id}") {
                    WeeklyFocusCard(
                        task = focusTask,
                        todayLog = state.weeklyFocusTodayLog,
                        recentPreScores = state.weeklyFocusRecentPreScores,
                        onStartClick = { viewModel.openStartFlow(focusTask) },
                        onCompleteClick = { viewModel.openDirectComplete(focusTask) },
                        onSkipClick = { viewModel.openSkipFlow(focusTask) },
                        onEditClick = { viewModel.openEditTaskEditor(focusTask) }
                    )
                }
            }

            if (state.pendingTasks.isEmpty() && focusTask == null) {
                item(key = "empty_state") {
                    EmptyBoardState(isOffDayMode = state.isOffDayMode)
                }
            } else if (state.pendingTasks.isNotEmpty()) {
                item(key = "pending_header") {
                    Text(
                        text = "Bugünün Adımları",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                items(
                    items = state.pendingTasks,
                    key = { "task_${it.id}" }
                ) { task ->
                    TaskCard(
                        task = task,
                        onStartClick = { viewModel.openStartFlow(task) },
                        onCompleteClick = { viewModel.openDirectComplete(task) },
                        onSkipClick = { viewModel.openSkipFlow(task) },
                        onEditClick = { viewModel.openEditTaskEditor(task) }
                    )
                }
            }

            if (state.todayHandledTasks.isNotEmpty()) {
                item(key = "handled_header") {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Bugün Kaydedilenler (gece 00:00'da pano sıfırlanır)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                items(
                    items = state.todayHandledTasks,
                    key = { "handled_${it.task.id}" }
                ) { item ->
                    HandledTaskRow(item = item)
                }
            }
        }
    }

    state.startFlow?.let { flow ->
        StartExposureSheet(
            task = flow.task,
            onDismiss = viewModel::dismissStartFlow,
            onStartTimer = { preScore, minutes ->
                viewModel.startTimerFromSheet(flow.task, preScore, minutes)
            },
            onContinueWithoutTimer = { preScore ->
                viewModel.proceedWithoutTimerFromSheet(flow.task, preScore)
            }
        )
    }

    state.timerFlow?.let { flow ->
        FocusTimerDialog(
            flow = flow,
            onDismiss = viewModel::dismissTimerFlow,
            onCompleteClick = { viewModel.finishTimerToComplete(flow) },
            onSkipClick = { viewModel.finishTimerToSkip(flow) }
        )
    }

    state.completeFlow?.let { flow ->
        CompleteDialog(
            flow = flow,
            onDismiss = viewModel::dismissCompleteFlow,
            onConfirm = { preScore, postScore ->
                viewModel.confirmComplete(flow, preScore, postScore)
            }
        )
    }

    state.skipFlow?.let { flow ->
        SkipDialog(
            flow = flow,
            onDismiss = viewModel::dismissSkipFlow,
            onSelectReason = { reason ->
                viewModel.confirmSkip(flow, reason)
            }
        )
    }

    state.editorFlow?.let { flow ->
        TaskEditorSheet(
            editingTask = flow.editingTask,
            onDismiss = viewModel::dismissEditor,
            onSave = viewModel::saveTask,
            onArchive = viewModel::archiveTask
        )
    }
}

@Composable
private fun HandledTaskRow(item: TodayHandledTask) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.task.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val detail = when (item.log.status) {
                    LogStatus.COMPLETED -> {
                        val pre = item.log.preTensionScore
                        val post = item.log.postDifficultyScore
                        if (pre != null && post != null) {
                            "Tamamlandı · Öncesi $pre → Sonrası $post"
                        } else {
                            "Tamamlandı"
                        }
                    }
                    LogStatus.SKIPPED -> {
                        "Bugün pas · ${item.log.skipReason?.labelTr ?: ""}"
                    }
                }
                Text(
                    text = detail,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun EmptyBoardState(isOffDayMode: Boolean) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = if (isOffDayMode) {
                    "Off-Day için işaretli görev yok"
                } else {
                    "Bugün için sakin bir alan"
                },
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = if (isOffDayMode) {
                    "İstersen sağ alttan küçük bir Off-Day adımı ekleyebilir ya da Off-Day modunu kapatabilirsin."
                } else {
                    "Sağ alttaki + butonundan ilk tek seferlik görevini veya günlük rutinini ekleyebilirsin."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
