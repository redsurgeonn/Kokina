package com.kisisel.maruzkalma.ui.home

import com.kisisel.maruzkalma.data.local.entity.TaskEntity
import com.kisisel.maruzkalma.data.local.entity.TaskLogEntity
import com.kisisel.maruzkalma.domain.evaluation.PendingEvaluationItem
import com.kisisel.maruzkalma.domain.focus.ActiveFocusSession
import com.kisisel.maruzkalma.domain.focus.FocusPreferences
import com.kisisel.maruzkalma.domain.habit.HabitGraduationStatus
import com.kisisel.maruzkalma.domain.habit.HabitTrackingMode
import com.kisisel.maruzkalma.domain.model.TaskType
import com.kisisel.maruzkalma.domain.reminder.RoutineReminderConfig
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

data class ActiveFocusModeFlow(
    val linkedTask: TaskEntity? = null,
    val preTensionScore: Int? = null
)

data class ActiveCompleteFlow(
    val task: TaskEntity,
    val lockedPreResistance: Int,
    val usedTimerMinutes: Int?,
    val pendingEvaluationItem: PendingEvaluationItem? = null,
    val queuePosition: Int? = null,
    val queueTotal: Int? = null
)

data class ActiveSkipFlow(
    val task: TaskEntity,
    val preTensionFromStart: Int?
)

data class ActiveEditorFlow(
    val editingTask: TaskEntity?,
    val defaultType: TaskType,
    val graduationStatus: HabitGraduationStatus? = null,
    val trackingMode: HabitTrackingMode = HabitTrackingMode.AUTO,
    val reminderConfig: RoutineReminderConfig = RoutineReminderConfig()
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
    val activeFocusSession: ActiveFocusSession? = null,
    val focusPreferences: FocusPreferences = FocusPreferences(),
    val islandBanner: IslandBanner? = null,
    val startFlow: ActiveStartFlow? = null,
    val focusModeFlow: ActiveFocusModeFlow? = null,
    val completeFlow: ActiveCompleteFlow? = null,
    val skipFlow: ActiveSkipFlow? = null,
    val editorFlow: ActiveEditorFlow? = null,
    val availableUpdateTag: String? = null,
    val availableUpdateUrl: String? = null,
    val snackbarMessage: String? = null
)
