package com.kisisel.maruzkalma.ui.home

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kisisel.maruzkalma.data.local.entity.TaskEntity
import com.kisisel.maruzkalma.data.local.entity.TaskLogEntity
import com.kisisel.maruzkalma.data.preferences.UserPreferences
import com.kisisel.maruzkalma.data.preferences.UserPreferencesRepository
import com.kisisel.maruzkalma.data.repository.ExposureRepository
import com.kisisel.maruzkalma.domain.model.LogStatus
import com.kisisel.maruzkalma.domain.model.SkipReason
import com.kisisel.maruzkalma.domain.model.TaskType
import com.kisisel.maruzkalma.domain.score.ScoreCalculator
import com.kisisel.maruzkalma.domain.util.DateKeyProvider
import com.kisisel.maruzkalma.timer.FocusTimerService
import com.kisisel.maruzkalma.timer.FocusTimerStateHolder
import com.kisisel.maruzkalma.timer.RunningFocusTimer
import com.kisisel.maruzkalma.ui.home.components.IslandBanner
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val repository: ExposureRepository,
    private val preferencesRepository: UserPreferencesRepository
) : ViewModel() {

    private val currentDateKeyFlow = MutableStateFlow(DateKeyProvider.todayKey())
    private val selectedTabFlow = MutableStateFlow(HomeTab.TASKS)
    private val dialogStateFlow = MutableStateFlow(DialogState())
    private val islandBannerFlow = MutableStateFlow<IslandBanner?>(null)
    private var bannerJob: Job? = null

    private val todayLogsFlow = currentDateKeyFlow.flatMapLatest { dateKey ->
        repository.observeLogsForDate(dateKey)
    }

    private val weeklyFocusTaskFlow = repository.observeWeeklyFocusTask()

    private val weeklyFocusScoresFlow = weeklyFocusTaskFlow.flatMapLatest { focusTask ->
        if (focusTask == null) {
            flowOf(emptyList())
        } else {
            repository.observeRecentFocusPreScores(focusTask.id, limit = 5)
        }
    }

    val uiState: StateFlow<HomeUiState> = combine(
        currentDateKeyFlow,
        selectedTabFlow,
        preferencesRepository.preferencesFlow,
        repository.observeActiveTasks(),
        weeklyFocusTaskFlow,
        weeklyFocusScoresFlow,
        todayLogsFlow,
        FocusTimerStateHolder.state,
        islandBannerFlow,
        dialogStateFlow
    ) { values ->
        val dateKey = values[0] as String
        val selectedTab = values[1] as HomeTab
        val prefs = values[2] as UserPreferences
        @Suppress("UNCHECKED_CAST")
        val allActiveTasks = values[3] as List<TaskEntity>
        val focusTask = values[4] as TaskEntity?
        @Suppress("UNCHECKED_CAST")
        val focusRecentScores = values[5] as List<Int>
        @Suppress("UNCHECKED_CAST")
        val todayLogs = values[6] as List<TaskLogEntity>
        val runningTimer = values[7] as RunningFocusTimer?
        val islandBanner = values[8] as IslandBanner?
        val dialogs = values[9] as DialogState

        val tasksById = allActiveTasks.associateBy { it.id }
        val todayScore = ScoreCalculator.totalScoreForLogs(todayLogs, tasksById)
        val latestLogByTaskId = todayLogs.associateBy { it.taskId }
        val isOffDay = prefs.isOffDayMode

        val visibleFocusTask = focusTask?.takeIf { !isOffDay || it.isOffDayTask }
        val focusTodayLog = visibleFocusTask?.let { latestLogByTaskId[it.id] }

        val tabTasks = allActiveTasks.filter {
            it.type == selectedTab.taskType && it.id != visibleFocusTask?.id
        }
        val offDayFiltered = if (isOffDay) {
            tabTasks.filter { it.isOffDayTask }
        } else {
            tabTasks
        }
        val hiddenCount = if (isOffDay) {
            tabTasks.count { !it.isOffDayTask }
        } else {
            0
        }

        val pending = mutableListOf<TaskEntity>()
        val handled = mutableListOf<TodayHandledTask>()

        offDayFiltered.forEach { task ->
            val log = latestLogByTaskId[task.id]
            if (log == null) {
                pending += task
            } else {
                handled += TodayHandledTask(task = task, log = log)
            }
        }

        HomeUiState(
            currentDateKey = dateKey,
            selectedTab = selectedTab,
            isOffDayMode = isOffDay,
            todayScore = todayScore,
            dailyScoreTarget = prefs.dailyScoreTarget,
            weeklyFocusTask = visibleFocusTask,
            weeklyFocusTodayLog = focusTodayLog,
            weeklyFocusRecentPreScores = focusRecentScores,
            pendingTasks = pending,
            todayHandledTasks = handled,
            hiddenHeavyTaskCount = hiddenCount,
            runningTimer = runningTimer,
            islandBanner = islandBanner,
            startFlow = dialogs.startFlow,
            completeFlow = dialogs.completeFlow,
            skipFlow = dialogs.skipFlow,
            editorFlow = dialogs.editorFlow,
            snackbarMessage = dialogs.snackbarMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState(currentDateKey = currentDateKeyFlow.value)
    )

    fun onForegroundResumed() {
        viewModelScope.launch {
            val today = DateKeyProvider.todayKey()
            val rolledOver = repository.syncDayRolloverIfNeeded(today)
            currentDateKeyFlow.value = today
            if (rolledOver) {
                showSnackbar("Yeni gün temiz bir panoyla başladı.")
            }
        }
    }

    fun selectTab(tab: HomeTab) {
        selectedTabFlow.value = tab
    }

    fun toggleOffDayMode(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setOffDayMode(enabled)
            if (enabled) {
                showIslandBanner(IslandBanner.OffDayActivated, 2_500L)
            }
        }
    }

    fun openStartFlow(task: TaskEntity) {
        dialogStateFlow.update { it.copy(startFlow = ActiveStartFlow(task)) }
    }

    fun dismissStartFlow() {
        dialogStateFlow.update { it.copy(startFlow = null) }
    }

    fun startTimerFromSheet(
        context: Context,
        task: TaskEntity,
        preTensionScore: Int,
        durationMinutes: Int
    ) {
        dialogStateFlow.update { it.copy(startFlow = null) }
        FocusTimerService.start(
            context = context,
            taskId = task.id,
            taskTitle = task.title,
            smallestFirstStep = task.smallestFirstStep,
            preTensionScore = preTensionScore,
            durationMinutes = durationMinutes
        )
    }

    fun proceedWithoutTimerFromSheet(
        task: TaskEntity,
        preTensionScore: Int
    ) {
        dialogStateFlow.update {
            it.copy(
                startFlow = null,
                completeFlow = ActiveCompleteFlow(
                    task = task,
                    preTensionFromStart = preTensionScore,
                    usedTimerMinutes = null
                )
            )
        }
    }

    fun toggleTimerPause(context: Context) {
        FocusTimerService.togglePause(context)
    }

    fun minimizeTimer() {
        FocusTimerStateHolder.setMinimized(true)
    }

    fun expandTimer() {
        FocusTimerStateHolder.setMinimized(false)
    }

    fun stopTimer(context: Context) {
        FocusTimerService.stop(context)
    }

    fun finishTimerToComplete(context: Context, timer: RunningFocusTimer) {
        FocusTimerService.stop(context)
        val task = findTaskById(timer.taskId) ?: return
        dialogStateFlow.update {
            it.copy(
                completeFlow = ActiveCompleteFlow(
                    task = task,
                    preTensionFromStart = timer.preTensionScore,
                    usedTimerMinutes = timer.durationMinutes
                )
            )
        }
    }

    fun finishTimerToSkip(context: Context, timer: RunningFocusTimer) {
        FocusTimerService.stop(context)
        val task = findTaskById(timer.taskId) ?: return
        dialogStateFlow.update {
            it.copy(
                skipFlow = ActiveSkipFlow(
                    task = task,
                    preTensionFromStart = timer.preTensionScore
                )
            )
        }
    }

    fun openCompleteFromNotification(context: Context) {
        val timer = FocusTimerStateHolder.state.value ?: return
        finishTimerToComplete(context, timer)
    }

    fun openDirectComplete(task: TaskEntity) {
        dialogStateFlow.update {
            it.copy(
                completeFlow = ActiveCompleteFlow(
                    task = task,
                    preTensionFromStart = null,
                    usedTimerMinutes = null
                )
            )
        }
    }

    fun dismissCompleteFlow() {
        dialogStateFlow.update { it.copy(completeFlow = null) }
    }

    fun confirmComplete(
        flow: ActiveCompleteFlow,
        preTensionScore: Int,
        postDifficultyScore: Int
    ) {
        viewModelScope.launch {
            repository.completeTask(
                task = flow.task,
                preTensionScore = preTensionScore,
                postDifficultyScore = postDifficultyScore,
                usedTimerMinutes = flow.usedTimerMinutes,
                dateKey = currentDateKeyFlow.value
            )
            dialogStateFlow.update { it.copy(completeFlow = null) }

            val earned = ScoreCalculator.scoreForLog(
                log = TaskLogEntity(
                    taskId = flow.task.id,
                    taskTitleSnapshot = flow.task.title,
                    taskTypeSnapshot = flow.task.type,
                    dateKey = currentDateKeyFlow.value,
                    status = LogStatus.COMPLETED,
                    preTensionScore = preTensionScore,
                    postDifficultyScore = postDifficultyScore,
                    loggedAt = 0L
                ),
                tasksById = mapOf(flow.task.id to flow.task)
            )
            val islandText = when {
                postDifficultyScore < preTensionScore -> {
                    val diff = preTensionScore - postDifficultyScore
                    "Önce $preTensionScore → Sonra $postDifficultyScore (-$diff) • +${earned}p"
                }
                preTensionScore >= 7 -> "Zorladı ama bitti • +${earned}p"
                else -> "Tamamlandı • +${earned}p"
            }
            showIslandBanner(IslandBanner.Completed(islandText), 3_500L)
        }
    }

    fun openSkipFlow(task: TaskEntity) {
        dialogStateFlow.update {
            it.copy(
                skipFlow = ActiveSkipFlow(
                    task = task,
                    preTensionFromStart = null
                )
            )
        }
    }

    fun dismissSkipFlow() {
        dialogStateFlow.update { it.copy(skipFlow = null) }
    }

    fun confirmSkip(flow: ActiveSkipFlow, reason: SkipReason) {
        viewModelScope.launch {
            repository.skipTask(
                task = flow.task,
                reason = reason,
                preTensionScore = flow.preTensionFromStart,
                dateKey = currentDateKeyFlow.value
            )
            dialogStateFlow.update { it.copy(skipFlow = null) }
            showIslandBanner(
                IslandBanner.Skipped(showOffDayAction = !uiState.value.isOffDayMode),
                4_500L
            )
        }
    }

    fun openCreateTaskEditor() {
        dialogStateFlow.update {
            it.copy(
                editorFlow = ActiveEditorFlow(
                    editingTask = null,
                    defaultType = selectedTabFlow.value.taskType
                )
            )
        }
    }

    fun openEditTaskEditor(task: TaskEntity) {
        dialogStateFlow.update {
            it.copy(
                editorFlow = ActiveEditorFlow(
                    editingTask = task,
                    defaultType = task.type
                )
            )
        }
    }

    fun dismissEditor() {
        dialogStateFlow.update { it.copy(editorFlow = null) }
    }

    fun saveTask(
        editingTaskId: Long?,
        title: String,
        type: TaskType,
        resistanceScore: Int,
        smallestFirstStep: String?,
        isOffDayTask: Boolean,
        isWeeklyFocus: Boolean
    ) {
        viewModelScope.launch {
            repository.saveTask(
                editingTaskId = editingTaskId,
                title = title,
                type = type,
                resistanceScore = resistanceScore,
                smallestFirstStep = smallestFirstStep,
                isOffDayTask = isOffDayTask,
                isWeeklyFocus = isWeeklyFocus
            )
            dialogStateFlow.update { it.copy(editorFlow = null) }
        }
    }

    fun archiveTask(taskId: Long) {
        viewModelScope.launch {
            repository.archiveTask(taskId)
            dialogStateFlow.update { it.copy(editorFlow = null) }
            showSnackbar("Görev arşivlendi; geçmiş kayıtları korundu.")
        }
    }

    fun consumeSnackbar() {
        dialogStateFlow.update { it.copy(snackbarMessage = null) }
    }

    private fun findTaskById(taskId: Long): TaskEntity? {
        val current = uiState.value
        if (current.weeklyFocusTask?.id == taskId) return current.weeklyFocusTask
        current.pendingTasks.firstOrNull { it.id == taskId }?.let { return it }
        current.todayHandledTasks.firstOrNull { it.task.id == taskId }?.let { return it.task }
        return null
    }

    private fun showIslandBanner(banner: IslandBanner, durationMs: Long) {
        bannerJob?.cancel()
        islandBannerFlow.value = banner
        bannerJob = viewModelScope.launch {
            delay(durationMs)
            islandBannerFlow.value = null
        }
    }

    private fun showSnackbar(message: String) {
        dialogStateFlow.update { it.copy(snackbarMessage = message) }
    }

    private data class DialogState(
        val startFlow: ActiveStartFlow? = null,
        val completeFlow: ActiveCompleteFlow? = null,
        val skipFlow: ActiveSkipFlow? = null,
        val editorFlow: ActiveEditorFlow? = null,
        val snackbarMessage: String? = null
    )
}
