package com.kisisel.maruzkalma.ui.home

import com.kisisel.maruzkalma.data.local.entity.TaskEntity
import com.kisisel.maruzkalma.data.local.entity.TaskLogEntity

data class TodayHandledTask(
    val task: TaskEntity,
    val log: TaskLogEntity
)

data class ActiveStartFlow(
    val task: TaskEntity
)

data class ActiveTimerFlow(
    val task: TaskEntity,
    val preTensionScore: Int,
    val durationMinutes: Int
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
    val editingTask: TaskEntity?
)

data class HomeUiState(
    val currentDateKey: String = "",
    val isOffDayMode: Boolean = false,
    val weeklyFocusTask: TaskEntity? = null,
    val weeklyFocusTodayLog: TaskLogEntity? = null,
    val weeklyFocusRecentPreScores: List<Int> = emptyList(),
    val pendingTasks: List<TaskEntity> = emptyList(),
    val todayHandledTasks: List<TodayHandledTask> = emptyList(),
    val hiddenHeavyTaskCount: Int = 0,
    val startFlow: ActiveStartFlow? = null,
    val timerFlow: ActiveTimerFlow? = null,
    val completeFlow: ActiveCompleteFlow? = null,
    val skipFlow: ActiveSkipFlow? = null,
    val editorFlow: ActiveEditorFlow? = null,
    val snackbarMessage: String? = null
)
