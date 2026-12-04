package com.kisisel.maruzkalma.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kisisel.maruzkalma.data.local.entity.TaskEntity
import com.kisisel.maruzkalma.data.local.entity.TaskLogEntity
import com.kisisel.maruzkalma.data.preferences.UserPreferences
import com.kisisel.maruzkalma.data.preferences.UserPreferencesRepository
import com.kisisel.maruzkalma.data.repository.ExposureRepository
import com.kisisel.maruzkalma.domain.model.SkipReason
import com.kisisel.maruzkalma.domain.model.TaskType
import com.kisisel.maruzkalma.domain.score.ScoreCalculator
import com.kisisel.maruzkalma.domain.util.DateKeyProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
        val dialogs = values[7] as DialogState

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
            startFlow = dialogs.startFlow,
            timerFlow = dialogs.timerFlow,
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
        }
    }

    fun openStartFlow(task: TaskEntity) {
        dialogStateFlow.update { it.copy(startFlow = ActiveStartFlow(task)) }
    }

    fun dismissStartFlow() {
        dialogStateFlow.update { it.copy(startFlow = null) }
    }

    fun startTimerFromSheet(
        task: TaskEntity,
        preTensionScore: Int,
        durationMinutes: Int
    ) {
        dialogStateFlow.update {
            it.copy(
                startFlow = null,
                timerFlow = ActiveTimerFlow(
                    task = task,
                    preTensionScore = preTensionScore,
                    durationMinutes = durationMinutes
                )
            )
        }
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

    fun finishTimerToComplete(timerFlow: ActiveTimerFlow) {
        dialogStateFlow.update {
            it.copy(
                timerFlow = null,
                completeFlow = ActiveCompleteFlow(
                    task = timerFlow.task,
                    preTensionFromStart = timerFlow.preTensionScore,
                    usedTimerMinutes = timerFlow.durationMinutes
                )
            )
        }
    }

    fun finishTimerToSkip(timerFlow: ActiveTimerFlow) {
        dialogStateFlow.update {
            it.copy(
                timerFlow = null,
                skipFlow = ActiveSkipFlow(
                    task = timerFlow.task,
                    preTensionFromStart = timerFlow.preTensionScore
                )
            )
        }
    }

    fun dismissTimerFlow() {
        dialogStateFlow.update { it.copy(timerFlow = null) }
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
            showSnackbar("Adım kaydedildi.")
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
            showSnackbar("Bugün pas geçildi; yargı yok, yarın temiz devam eder.")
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

    private fun showSnackbar(message: String) {
        dialogStateFlow.update { it.copy(snackbarMessage = message) }
    }

    private data class DialogState(
        val startFlow: ActiveStartFlow? = null,
        val timerFlow: ActiveTimerFlow? = null,
        val completeFlow: ActiveCompleteFlow? = null,
        val skipFlow: ActiveSkipFlow? = null,
        val editorFlow: ActiveEditorFlow? = null,
        val snackbarMessage: String? = null
    )
}
