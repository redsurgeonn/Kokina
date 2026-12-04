package com.kisisel.maruzkalma.ui.home

import com.kisisel.maruzkalma.data.local.entity.TaskEntity
import com.kisisel.maruzkalma.data.local.entity.TaskLogEntity
import com.kisisel.maruzkalma.domain.model.TaskType
import com.kisisel.maruzkalma.timer.RunningFocusTimer
import com.kisisel.maruzkalma.ui.home.components.IslandBanner

enum class HomeTab(val labelTr: String, val taskType: TaskType) {
    TASKS("Görevler", TaskType.ONE_TIME),
    ROUTINES("Rutinler", TaskType.DAILY_ROUTINE)
}

data class TodayHandledTask(
    val task: TaskEntity,
    val log: TaskLogEntity
)

data class ActiveStartFlow(
    val task: TaskEntity
)

data class ActiveCompleteFlow(
    val task: TaskEntity,
    val preTensionFromStart: Int?,
    val usedTimerMinutes: Int?
)

data class ActiveSkipFlow(
    val task: TaskEntity,
    val preTensionFromStart: Int?
)

data class ActiveEditorFlow(
    val editingTask: TaskEntity?,
    val defaultType: TaskType
)

data class HomeUiState(
    val currentDateKey: String = "",
    val selectedTab: HomeTab = HomeTab.TASKS,
    val isOffDayMode: Boolean = false,
    val todayScore: Int = 0,
    val dailyScoreTarget: Int = 150,
    val weeklyFocusTask: TaskEntity? = null,
    val weeklyFocusTodayLog: TaskLogEntity? = null,
    val weeklyFocusRecentPreScores: List<Int> = emptyList(),
    val pendingTasks: List<TaskEntity> = emptyList(),
    val todayHandledTasks: List<TodayHandledTask> = emptyList(),
    val hiddenHeavyTaskCount: Int = 0,
    val runningTimer: RunningFocusTimer? = null,
    val islandBanner: IslandBanner? = null,
    val startFlow: ActiveStartFlow? = null,
    val completeFlow: ActiveCompleteFlow? = null,
    val skipFlow: ActiveSkipFlow? = null,
    val editorFlow: ActiveEditorFlow? = null,
    val snackbarMessage: String? = null
)
