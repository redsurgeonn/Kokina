package com.kisisel.maruzkalma.ui.home

import com.kisisel.maruzkalma.data.local.entity.TaskEntity
import com.kisisel.maruzkalma.data.local.entity.TaskLogEntity
import com.kisisel.maruzkalma.domain.evaluation.PendingEvaluationItem
import com.kisisel.maruzkalma.domain.focus.ActiveFocusSession
import com.kisisel.maruzkalma.domain.focus.FocusPreferences
import com.kisisel.maruzkalma.domain.habit.HabitGraduationStatus
import com.kisisel.maruzkalma.domain.habit.HabitTrackingMode
import com.kisisel.maruzkalma.domain.mascot.WinterSeasonHelper
import com.kisisel.maruzkalma.domain.model.TaskType
import com.kisisel.maruzkalma.domain.reminder.RoutineReminderConfig
import com.kisisel.maruzkalma.domain.sync.ResolvedFriend
import com.kisisel.maruzkalma.domain.sync.ResolvedSharedItem
import com.kisisel.maruzkalma.domain.sync.UserProfile
import com.kisisel.maruzkalma.ui.home.components.IslandBanner
import java.time.LocalDate

enum class HomeTab(val labelTr: String, val taskType: TaskType?) {
    TASKS("Görevler", TaskType.ONE_TIME),
    ROUTINES("Rutinler", TaskType.DAILY_ROUTINE),
    FOCUS("Odak", null),
    FRIENDS("Arkadaşlar", null)
}

data class TodayHandledTask(
    val task: TaskEntity,
    val log: TaskLogEntity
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
    val editingSharedItem: ResolvedSharedItem? = null,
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
    val pendingOneTimeTasks: List<TaskEntity> = emptyList(),
    val handledOneTimeTasks: List<TodayHandledTask> = emptyList(),
    val hiddenHeavyOneTimeCount: Int = 0,
    val pendingRoutineTasks: List<TaskEntity> = emptyList(),
    val handledRoutineTasks: List<TodayHandledTask> = emptyList(),
    val hiddenHeavyRoutineCount: Int = 0,
    val selectedFocusTask: TaskEntity? = null,
    val activeFocusSession: ActiveFocusSession? = null,
    val focusPreferences: FocusPreferences = FocusPreferences(),
    val islandBanner: IslandBanner? = null,
    val completeFlow: ActiveCompleteFlow? = null,
    val skipFlow: ActiveSkipFlow? = null,
    val editorFlow: ActiveEditorFlow? = null,
    val availableUpdateTag: String? = null,
    val availableUpdateUrl: String? = null,
    val snackbarMessage: String? = null,
    val mascotGravityEnabled: Boolean = true,
    val winterSnowEnabled: Boolean = WinterSeasonHelper.isWinterMonth(LocalDate.now().monthValue),
    val isSignedIn: Boolean = false,
    val myProfile: UserProfile? = null,
    val acceptedFriends: List<ResolvedFriend> = emptyList(),
    val incomingFriendRequests: List<ResolvedFriend> = emptyList(),
    val outgoingFriendRequests: List<ResolvedFriend> = emptyList(),
    val isSocialBusy: Boolean = false,
    val sharedTasks: List<ResolvedSharedItem> = emptyList(),
    val sharedRoutines: List<ResolvedSharedItem> = emptyList()
)
