package com.kisisel.maruzkalma.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Battery2Bar
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kisisel.maruzkalma.domain.model.LogStatus
import com.kisisel.maruzkalma.ui.components.TactileCard
import com.kisisel.maruzkalma.ui.components.TactileSegmentedControl
import com.kisisel.maruzkalma.ui.home.components.CompleteDialog
import com.kisisel.maruzkalma.ui.home.components.FocusTimerDialog
import com.kisisel.maruzkalma.ui.home.components.SkipDialog
import com.kisisel.maruzkalma.ui.home.components.StartExposureSheet
import com.kisisel.maruzkalma.ui.home.components.TaskCard
import com.kisisel.maruzkalma.ui.home.components.TaskEditorSheet
import com.kisisel.maruzkalma.ui.home.components.WeeklyFocusCard
import com.kisisel.maruzkalma.ui.theme.LocalTactileColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onNavigateToPerformance: () -> Unit,
    onNavigateToSettings: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val tactile = LocalTactileColors.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.snackbarMessage) {
        val message = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.consumeSnackbar()
    }

    Scaffold(
        containerColor = tactile.background,
        topBar = {
            TopAppBar(
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Doable",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = tactile.onSurface
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(tactile.surfaceVariant)
                                .border(1.dp, tactile.cardBorder, RoundedCornerShape(8.dp))
                                .clickable(onClick = onNavigateToPerformance)
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Bolt,
                                contentDescription = "Günlük Puan",
                                tint = tactile.accentFill,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "${state.todayScore} / ${state.dailyScoreTarget}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = tactile.onSurface
                            )
                        }
                    }
                },
                actions = {
                    val offDayShape = RoundedCornerShape(12.dp)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .clip(offDayShape)
                            .background(
                                if (state.isOffDayMode) tactile.accentFill else tactile.surfaceVariant
                            )
                            .border(
                                width = 1.5.dp,
                                color = if (state.isOffDayMode) tactile.accentEdge else tactile.cardBorder,
                                shape = offDayShape
                            )
                            .clickable { viewModel.toggleOffDayMode(!state.isOffDayMode) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Battery2Bar,
                            contentDescription = "Off-Day Modu",
                            tint = if (state.isOffDayMode) tactile.onAccent else tactile.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Off-Day",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (state.isOffDayMode) tactile.onAccent else tactile.onSurfaceVariant
                        )
                    }

                    IconButton(onClick = onNavigateToPerformance) {
                        Icon(
                            imageVector = Icons.Outlined.BarChart,
                            contentDescription = "Performans",
                            tint = tactile.onSurface
                        )
                    }

                    IconButton(onClick = onNavigateToSettings) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = "Ayarlar",
                            tint = tactile.onSurface
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = tactile.background
                )
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = viewModel::openCreateTaskEditor,
                containerColor = tactile.accentFill,
                contentColor = tactile.onAccent
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = "Yeni ekle"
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
                bottom = 92.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "home_tabs") {
                TactileSegmentedControl(
                    options = HomeTab.entries,
                    selected = state.selectedTab,
                    onSelect = viewModel::selectTab,
                    labelProvider = { it.labelTr }
                )
            }

            if (state.isOffDayMode) {
                item(key = "off_day_banner") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = tactile.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Düşük enerji modu açık · Yalnızca hafif Off-Day adımları gösteriliyor" +
                                if (state.hiddenHeavyTaskCount > 0) {
                                    " (${state.hiddenHeavyTaskCount} ağır adım gizli)."
                                } else {
                                    "."
                                },
                            style = MaterialTheme.typography.bodyMedium,
                            color = tactile.onSurfaceVariant,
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

            if (state.pendingTasks.isEmpty() && focusTask == null && state.todayHandledTasks.isEmpty()) {
                item(key = "empty_state") {
                    EmptyBoardState(
                        tab = state.selectedTab,
                        isOffDayMode = state.isOffDayMode
                    )
                }
            } else if (state.pendingTasks.isNotEmpty()) {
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
                        text = "Bugün Kaydedilenler",
                        style = MaterialTheme.typography.labelLarge,
                        color = tactile.onSurfaceVariant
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
            defaultType = flow.defaultType,
            onDismiss = viewModel::dismissEditor,
            onSave = viewModel::saveTask,
            onArchive = viewModel::archiveTask
        )
    }
}

@Composable
private fun HandledTaskRow(item: TodayHandledTask) {
    val tactile = LocalTactileColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = tactile.surfaceVariant.copy(alpha = 0.7f),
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
                    color = tactile.onSurfaceVariant
                )
                val detail = when (item.log.status) {
                    LogStatus.COMPLETED -> {
                        val pre = item.log.preTensionScore
                        val post = item.log.postDifficultyScore
                        if (pre != null && post != null) {
                            "Tamamlandı · Önce $pre → Sonra $post"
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
                    color = tactile.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun EmptyBoardState(
    tab: HomeTab,
    isOffDayMode: Boolean
) {
    val tactile = LocalTactileColors.current
    TactileCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = if (isOffDayMode) {
                    "Off-Day için işaretli ${tab.labelTr.lowercase()} yok"
                } else {
                    "Bugün için sakin bir alan"
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = tactile.onSurface
            )
            Text(
                text = if (isOffDayMode) {
                    "Sağ alttan hafif bir adım ekleyebilir veya Off-Day modunu kapatabilirsin."
                } else {
                    "Sağ alttaki + butonundan yeni ${if (tab == HomeTab.TASKS) "görev" else "günlük rutin"} ekleyebilirsin."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = tactile.onSurfaceVariant
            )
        }
    }
}
