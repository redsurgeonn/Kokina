package com.kisisel.maruzkalma.ui.home

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kisisel.maruzkalma.BuildConfig
import com.kisisel.maruzkalma.data.local.entity.TaskEntity
import com.kisisel.maruzkalma.data.local.entity.TaskLogEntity
import com.kisisel.maruzkalma.data.preferences.UserPreferences
import com.kisisel.maruzkalma.data.preferences.UserPreferencesRepository
import com.kisisel.maruzkalma.data.repository.ExposureRepository
import com.kisisel.maruzkalma.data.sync.KokinaSyncManager
import com.kisisel.maruzkalma.data.sync.SocialRepository
import com.kisisel.maruzkalma.data.update.GitHubUpdateChecker
import com.kisisel.maruzkalma.domain.evaluation.EvaluationFeedbackGenerator
import com.kisisel.maruzkalma.domain.focus.ActiveFocusSession
import com.kisisel.maruzkalma.domain.focus.FocusPhase
import com.kisisel.maruzkalma.domain.focus.FocusPreferences
import com.kisisel.maruzkalma.domain.focus.FocusScheduleCalculator
import com.kisisel.maruzkalma.domain.habit.HabitGraduationEvaluator
import com.kisisel.maruzkalma.domain.habit.HabitTrackingMode
import com.kisisel.maruzkalma.domain.model.LogStatus
import com.kisisel.maruzkalma.domain.model.SkipReason
import com.kisisel.maruzkalma.domain.model.TaskType
import com.kisisel.maruzkalma.domain.reminder.RoutineReminderConfig
import com.kisisel.maruzkalma.domain.score.ScoreCalculator
import com.kisisel.maruzkalma.domain.sync.ResolvedSharedItem
import com.kisisel.maruzkalma.domain.sync.SharedCompletionMatcher
import com.kisisel.maruzkalma.domain.sync.SocialCacheState
import com.kisisel.maruzkalma.domain.update.VersionComparator
import com.kisisel.maruzkalma.domain.util.DateKeyProvider
import com.kisisel.maruzkalma.timer.FocusAlarmScheduler
import com.kisisel.maruzkalma.timer.FocusAlarmSoundPlayer
import com.kisisel.maruzkalma.ui.home.components.IslandBanner
import com.kisisel.maruzkalma.worker.RoutineReminderScheduler
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val repository: ExposureRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val syncManager: KokinaSyncManager,
    private val socialRepository: SocialRepository,
    private val updateChecker: GitHubUpdateChecker
) : ViewModel() {

    private val currentDateKeyFlow = MutableStateFlow(DateKeyProvider.todayKey())
    private val selectedTabFlow = MutableStateFlow(HomeTab.TASKS)
    private val selectedFocusTaskIdFlow = MutableStateFlow<Long?>(null)
    private val dialogStateFlow = MutableStateFlow(DialogState())
    private val islandBannerFlow = MutableStateFlow<IslandBanner?>(null)
    private var bannerJob: Job? = null
    private var suppressQueueUntilResume: Boolean = false
    private var pendingQueueSessionTotal: Int = 0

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
        selectedFocusTaskIdFlow,
        islandBannerFlow,
        dialogStateFlow,
        socialRepository.socialState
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
        val selectedFocusId = values[7] as Long?
        val islandBanner = values[8] as IslandBanner?
        val dialogs = values[9] as DialogState
        val socialState = values[10] as SocialCacheState

        val myUid = prefs.supabaseConfig.userId
        val isSignedIn = prefs.supabaseConfig.isAuthenticated
        val tasksById = allActiveTasks.associateBy { it.id }
        val personalScore = ScoreCalculator.totalScoreForLogs(todayLogs, tasksById)
        val sharedScore = if (isSignedIn) {
            SharedCompletionMatcher.dailyScoreForMyCompletions(socialState, myUid, dateKey)
        } else {
            0
        }
        val todayScore = personalScore + sharedScore
        val latestLogByTaskId = todayLogs.associateBy { it.taskId }
        val isOffDay = prefs.isOffDayMode

        val visibleFocusTask = focusTask?.takeIf { !isOffDay || it.isOffDayTask }
        val focusTodayLog = visibleFocusTask?.let { latestLogByTaskId[it.id] }

        fun splitByType(type: TaskType): Triple<List<TaskEntity>, List<TodayHandledTask>, Int> {
            val typed = allActiveTasks.filter {
                it.type == type && it.id != visibleFocusTask?.id
            }
            val filtered = if (isOffDay) typed.filter { it.isOffDayTask } else typed
            val hidden = if (isOffDay) typed.count { !it.isOffDayTask } else 0
            val pending = mutableListOf<TaskEntity>()
            val handled = mutableListOf<TodayHandledTask>()
            filtered.forEach { task ->
                val log = latestLogByTaskId[task.id]
                if (log == null) pending += task else handled += TodayHandledTask(task, log)
            }
            return Triple(pending, handled, hidden)
        }

        val (pendingOneTime, handledOneTime, hiddenOneTime) = splitByType(TaskType.ONE_TIME)
        val (pendingRoutines, handledRoutines, hiddenRoutines) = splitByType(TaskType.DAILY_ROUTINE)

        val linkedFocusTask = (selectedFocusId ?: prefs.activeFocusSession?.taskId)?.let { tasksById[it] }

        val hasUpdate = VersionComparator.isNewer(
            candidateTag = prefs.updateCache.latestReleaseTag,
            currentVersion = BuildConfig.VERSION_NAME
        ) && prefs.updateCache.latestReleaseUrl.isNotBlank()

        val acceptedFriends = if (isSignedIn) {
            SharedCompletionMatcher.resolveAcceptedFriends(socialState, myUid)
        } else {
            emptyList()
        }
        val incomingRequests = if (isSignedIn) {
            SharedCompletionMatcher.resolveIncomingRequests(socialState, myUid)
        } else {
            emptyList()
        }
        val outgoingRequests = if (isSignedIn) {
            SharedCompletionMatcher.resolveOutgoingRequests(socialState, myUid)
        } else {
            emptyList()
        }
        val sharedTasks = if (isSignedIn) {
            SharedCompletionMatcher.resolveItems(
                state = socialState,
                myUserId = myUid,
                itemType = SharedCompletionMatcher.ITEM_TYPE_TASK,
                localTodayKey = dateKey
            )
        } else {
            emptyList()
        }
        val sharedRoutines = if (isSignedIn) {
            SharedCompletionMatcher.resolveItems(
                state = socialState,
                myUserId = myUid,
                itemType = SharedCompletionMatcher.ITEM_TYPE_ROUTINE,
                localTodayKey = dateKey
            )
        } else {
            emptyList()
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
            pendingOneTimeTasks = pendingOneTime,
            handledOneTimeTasks = handledOneTime,
            hiddenHeavyOneTimeCount = hiddenOneTime,
            pendingRoutineTasks = pendingRoutines,
            handledRoutineTasks = handledRoutines,
            hiddenHeavyRoutineCount = hiddenRoutines,
            selectedFocusTask = linkedFocusTask,
            activeFocusSession = prefs.activeFocusSession,
            focusPreferences = prefs.focusPreferences,
            islandBanner = islandBanner,
            completeFlow = dialogs.completeFlow,
            skipFlow = dialogs.skipFlow,
            editorFlow = dialogs.editorFlow,
            availableUpdateTag = if (hasUpdate) prefs.updateCache.latestReleaseTag else null,
            availableUpdateUrl = if (hasUpdate) prefs.updateCache.latestReleaseUrl else null,
            snackbarMessage = dialogs.snackbarMessage,
            mascotGravityEnabled = prefs.mascotGravityEnabled,
            winterSnowEnabled = prefs.winterSnowEnabled,
            isSignedIn = isSignedIn,
            myProfile = if (isSignedIn) socialState.myProfile else null,
            acceptedFriends = acceptedFriends,
            incomingFriendRequests = incomingRequests,
            outgoingFriendRequests = outgoingRequests,
            isSocialBusy = dialogs.isSocialBusy,
            sharedTasks = sharedTasks,
            sharedRoutines = sharedRoutines
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState(currentDateKey = currentDateKeyFlow.value)
    )

    init {
        viewModelScope.launch {
            syncManager.syncAppliedEvents.collect {
                reconcilePendingEvaluationDialogAfterSync()
            }
        }
        viewModelScope.launch {
            uiState
                .map { s -> ProfileSyncSnapshot(s.isSignedIn, s.todayScore, s.dailyScoreTarget, s.isOffDayMode, s.currentDateKey) }
                .distinctUntilChanged()
                .collect { snap ->
                    if (snap.isSignedIn && snap.dateKey.isNotBlank()) {
                        socialRepository.scheduleDebouncedProfileStatsSync(
                            dailyPoints = snap.todayScore,
                            dailyTarget = snap.dailyTarget,
                            isOffDay = snap.isOffDay,
                            statsDate = snap.dateKey
                        )
                    }
                }
        }
    }

    fun onAppStarted() {
        syncManager.onAppForegrounded()
        viewModelScope.launch {
            updateChecker.checkForUpdates(force = false)
        }
    }

    fun onAppStopped() {
        syncManager.onAppBackgrounded()
    }

    fun onForegroundPaused() {
        syncManager.onAppPaused()
    }

    fun onForegroundResumed() {
        suppressQueueUntilResume = false
        syncManager.onAppResumed()
        socialRepository.triggerRefreshAsync()
        socialRepository.touchLastActiveDebounced(force = true)
        viewModelScope.launch {
            val today = DateKeyProvider.todayKey()
            val rolledOver = repository.syncDayRolloverIfNeeded(today)
            currentDateKeyFlow.value = today
            if (rolledOver) {
                showSnackbar("Yeni gün temiz bir panoyla başladı.")
            }
            openNextPendingEvaluationIfNeeded(resetSessionTotal = true)
        }
    }

    fun selectTab(tab: HomeTab) {
        selectedTabFlow.value = tab
    }

    fun selectFocusTask(task: TaskEntity?) {
        selectedFocusTaskIdFlow.value = task?.id
    }

    fun toggleOffDayMode(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setOffDayMode(enabled)
            syncManager.scheduleDebouncedSync()
            if (enabled) {
                showIslandBanner(IslandBanner.OffDayActivated, 2_500L)
            }
        }
    }

    fun updateFocusPreferences(prefs: FocusPreferences) {
        viewModelScope.launch {
            preferencesRepository.setFocusPreferences(prefs)
            syncManager.scheduleDebouncedSync()
        }
    }

    fun startFocusFromOdakTab(
        context: Context,
        focusMinutes: Int,
        breakMinutes: Int,
        totalCycles: Int
    ) {
        val task = uiState.value.selectedFocusTask
        viewModelScope.launch {
            val session = FocusScheduleCalculator.startSession(
                nowMillis = System.currentTimeMillis(),
                focusMinutes = focusMinutes,
                breakMinutes = breakMinutes,
                totalCycles = totalCycles,
                taskId = task?.id,
                taskTitle = task?.title,
                smallestFirstStep = task?.smallestFirstStep,
                preTensionScore = task?.resistanceScore
            )
            preferencesRepository.setActiveFocusSession(session)
            FocusAlarmScheduler.scheduleAlarm(context, session.endTimeMillis)
            FocusAlarmScheduler.showOngoingNotification(context, session)
            socialRepository.syncFocusEndsAt(session.endTimeMillis)
        }
    }

    fun toggleTimerPause(context: Context) {
        viewModelScope.launch {
            val current = preferencesRepository.getPreferencesOnce().activeFocusSession ?: return@launch
            val now = System.currentTimeMillis()
            val updated = if (current.isPaused) {
                FocusScheduleCalculator.resume(current, now).also {
                    FocusAlarmScheduler.scheduleAlarm(context, it.endTimeMillis)
                }
            } else {
                FocusAlarmScheduler.cancelAlarm(context)
                FocusScheduleCalculator.pause(current, now)
            }
            preferencesRepository.setActiveFocusSession(updated)
            FocusAlarmScheduler.showOngoingNotification(context, updated)
            val focusEndsAt = if (!updated.isPaused && updated.phase == FocusPhase.FOCUS) {
                updated.endTimeMillis
            } else {
                null
            }
            socialRepository.syncFocusEndsAt(focusEndsAt)
        }
    }

    fun advanceFocusPhase(context: Context) {
        viewModelScope.launch {
            val current = preferencesRepository.getPreferencesOnce().activeFocusSession ?: return@launch
            val now = System.currentTimeMillis()
            val next = when {
                current.canTransitionToBreak -> FocusScheduleCalculator.advanceToBreak(current, now)
                current.canTransitionToNextCycle -> FocusScheduleCalculator.advanceToNextCycle(current, now)
                else -> null
            }
            if (next != null) {
                preferencesRepository.setActiveFocusSession(next)
                FocusAlarmScheduler.scheduleAlarm(context, next.endTimeMillis)
                FocusAlarmScheduler.showOngoingNotification(context, next)
                val focusEndsAt = if (next.phase == FocusPhase.FOCUS) next.endTimeMillis else null
                socialRepository.syncFocusEndsAt(focusEndsAt)
            } else {
                stopTimer(context)
            }
        }
    }

    fun stopTimer(context: Context) {
        viewModelScope.launch {
            FocusAlarmScheduler.cancelAlarm(context)
            FocusAlarmScheduler.cancelOngoingNotification(context)
            FocusAlarmScheduler.cancelAlarmNotification(context)
            FocusAlarmSoundPlayer.stop()
            preferencesRepository.setActiveFocusSession(null)
            socialRepository.syncFocusEndsAt(null)
        }
    }

    fun finishTimerToComplete(context: Context, session: ActiveFocusSession) {
        viewModelScope.launch {
            FocusAlarmScheduler.cancelAlarm(context)
            FocusAlarmScheduler.cancelOngoingNotification(context)
            FocusAlarmScheduler.cancelAlarmNotification(context)
            FocusAlarmSoundPlayer.stop()
            preferencesRepository.setActiveFocusSession(null)
            socialRepository.syncFocusEndsAt(null)
            selectedFocusTaskIdFlow.value = null

            val taskId = session.taskId ?: return@launch
            val task = repository.getTaskByIdOnce(taskId) ?: return@launch
            requestCompleteOrAutoGraduate(
                task = task,
                lockedPreResistance = session.preTensionScore ?: task.resistanceScore,
                usedTimerMinutes = session.focusMinutes
            )
        }
    }

    fun openCompleteFromNotification(context: Context) {
        viewModelScope.launch {
            val session = preferencesRepository.getPreferencesOnce().activeFocusSession ?: return@launch
            finishTimerToComplete(context, session)
        }
    }

    fun openCompleteFromFocusActivity(
        taskId: Long,
        preTensionScore: Int,
        durationMinutes: Int
    ) {
        viewModelScope.launch {
            val task = repository.getTaskByIdOnce(taskId) ?: return@launch
            selectedFocusTaskIdFlow.value = null
            requestCompleteOrAutoGraduate(
                task = task,
                lockedPreResistance = preTensionScore,
                usedTimerMinutes = durationMinutes
            )
        }
    }

    fun openDirectComplete(task: TaskEntity) {
        requestCompleteOrAutoGraduate(
            task = task,
            lockedPreResistance = task.resistanceScore,
            usedTimerMinutes = null
        )
    }

    fun dismissCompleteFlow() {
        val currentFlow = dialogStateFlow.value.completeFlow
        if (currentFlow?.pendingEvaluationItem != null) {
            suppressQueueUntilResume = true
        }
        dialogStateFlow.update { it.copy(completeFlow = null) }
    }

    fun confirmComplete(
        flow: ActiveCompleteFlow,
        postDifficultyScore: Int
    ) {
        val boundedPost = postDifficultyScore.coerceIn(1, 10)
        val lockedPre = flow.lockedPreResistance.coerceIn(1, 10)

        viewModelScope.launch {
            if (flow.pendingEvaluationItem != null) {
                repository.updatePendingEvaluationPostDifficulty(
                    item = flow.pendingEvaluationItem,
                    postDifficultyScore = boundedPost
                )
            } else {
                repository.completeTask(
                    task = flow.task,
                    preTensionScore = lockedPre,
                    postDifficultyScore = boundedPost,
                    usedTimerMinutes = flow.usedTimerMinutes,
                    dateKey = currentDateKeyFlow.value
                )
            }
            dialogStateFlow.update { it.copy(completeFlow = null) }
            socialRepository.touchLastActiveDebounced()

            val graduatedNow = checkFirstTimeGraduation(flow.task)
            if (graduatedNow) {
                showIslandBanner(IslandBanner.HabitGraduated, 4_500L)
            } else {
                val feedback = EvaluationFeedbackGenerator.buildFeedback(
                    preResistance = lockedPre,
                    postDifficulty = boundedPost
                )
                showIslandBanner(IslandBanner.Completed(feedback), 4_500L)
            }

            if (flow.pendingEvaluationItem != null) {
                openNextPendingEvaluationIfNeeded(resetSessionTotal = false)
            }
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
            socialRepository.touchLastActiveDebounced()
            showIslandBanner(
                IslandBanner.Skipped(showOffDayAction = !uiState.value.isOffDayMode),
                4_500L
            )
        }
    }

    fun openCreateTaskEditor(defaultType: TaskType = selectedTabFlow.value.taskType ?: TaskType.ONE_TIME) {
        dialogStateFlow.update {
            it.copy(
                editorFlow = ActiveEditorFlow(
                    editingTask = null,
                    defaultType = defaultType
                )
            )
        }
    }

    fun openEditTaskEditor(task: TaskEntity) {
        viewModelScope.launch {
            val prefs = preferencesRepository.getPreferencesOnce()
            val graduationStatus = if (task.type == TaskType.DAILY_ROUTINE) {
                val logs = repository.getCompletedLogsForTaskOnce(task.id)
                HabitGraduationEvaluator.evaluate(logs, task.resistanceScore)
            } else {
                null
            }
            val mode = prefs.routineTrackingModes[task.id] ?: HabitTrackingMode.AUTO
            val reminder = prefs.routineReminders[task.id] ?: RoutineReminderConfig()

            dialogStateFlow.update {
                it.copy(
                    editorFlow = ActiveEditorFlow(
                        editingTask = task,
                        defaultType = task.type,
                        graduationStatus = graduationStatus,
                        trackingMode = mode,
                        reminderConfig = reminder
                    )
                )
            }
        }
    }

    fun openEditSharedItemEditor(item: ResolvedSharedItem) {
        val defaultType = if (item.item.itemType == SharedCompletionMatcher.ITEM_TYPE_ROUTINE) {
            TaskType.DAILY_ROUTINE
        } else {
            TaskType.ONE_TIME
        }
        dialogStateFlow.update {
            it.copy(
                editorFlow = ActiveEditorFlow(
                    editingTask = null,
                    editingSharedItem = item,
                    defaultType = defaultType
                )
            )
        }
    }

    fun dismissEditor() {
        dialogStateFlow.update { it.copy(editorFlow = null) }
    }

    fun saveTask(
        context: Context,
        editingTaskId: Long?,
        title: String,
        type: TaskType,
        resistanceScore: Int,
        smallestFirstStep: String?,
        isOffDayTask: Boolean,
        isWeeklyFocus: Boolean,
        trackingMode: HabitTrackingMode,
        reminderConfig: RoutineReminderConfig
    ) {
        viewModelScope.launch {
            val savedId = repository.saveTask(
                editingTaskId = editingTaskId,
                title = title,
                type = type,
                resistanceScore = resistanceScore,
                smallestFirstStep = smallestFirstStep,
                isOffDayTask = isOffDayTask,
                isWeeklyFocus = isWeeklyFocus
            )
            if (type == TaskType.DAILY_ROUTINE) {
                preferencesRepository.setRoutineTrackingMode(savedId, trackingMode)
                preferencesRepository.setRoutineReminder(savedId, reminderConfig)
                if (reminderConfig.enabled) {
                    RoutineReminderScheduler.schedulePrimary(
                        context = context,
                        taskId = savedId,
                        config = reminderConfig
                    )
                } else {
                    RoutineReminderScheduler.cancelAllForTask(context, savedId)
                }
            } else {
                preferencesRepository.setRoutineReminder(savedId, null)
                RoutineReminderScheduler.cancelAllForTask(context, savedId)
            }
            dialogStateFlow.update { it.copy(editorFlow = null) }
            socialRepository.touchLastActiveDebounced()
        }
    }

    fun archiveTask(taskId: Long) {
        viewModelScope.launch {
            repository.archiveTask(taskId)
            if (selectedFocusTaskIdFlow.value == taskId) {
                selectedFocusTaskIdFlow.value = null
            }
            dialogStateFlow.update { it.copy(editorFlow = null) }
            socialRepository.touchLastActiveDebounced()
            showSnackbar("Görev arşivlendi; geçmiş kayıtları korundu.")
        }
    }

    fun createSharedItem(
        title: String,
        type: TaskType,
        partnerId: String,
        friendshipId: String
    ) {
        val cleaned = title.trim()
        if (cleaned.isEmpty()) return
        val itemType = if (type == TaskType.DAILY_ROUTINE) {
            SharedCompletionMatcher.ITEM_TYPE_ROUTINE
        } else {
            SharedCompletionMatcher.ITEM_TYPE_TASK
        }
        viewModelScope.launch {
            val res = socialRepository.createSharedItem(
                title = cleaned,
                itemType = itemType,
                partnerId = partnerId,
                friendshipId = friendshipId
            )
            dialogStateFlow.update { it.copy(editorFlow = null) }
            res.fold(
                onSuccess = {
                    socialRepository.touchLastActiveDebounced()
                    val label = if (type == TaskType.DAILY_ROUTINE) "Ortak rutin eklendi." else "Ortak görev eklendi."
                    showSnackbar(label)
                },
                onFailure = { err ->
                    showSnackbar(err.message ?: "Ortak öğe oluşturulamadı.")
                }
            )
        }
    }

    fun updateSharedItem(
        itemId: String,
        title: String,
        type: TaskType
    ) {
        val cleaned = title.trim()
        if (cleaned.isEmpty()) return
        val itemType = if (type == TaskType.DAILY_ROUTINE) {
            SharedCompletionMatcher.ITEM_TYPE_ROUTINE
        } else {
            SharedCompletionMatcher.ITEM_TYPE_TASK
        }
        viewModelScope.launch {
            val res = socialRepository.updateSharedItem(
                itemId = itemId,
                title = cleaned,
                itemType = itemType
            )
            dialogStateFlow.update { it.copy(editorFlow = null) }
            res.fold(
                onSuccess = {
                    socialRepository.touchLastActiveDebounced()
                    showSnackbar("Ortak öğe güncellendi.")
                },
                onFailure = { err ->
                    showSnackbar(err.message ?: "Ortak öğe güncellenemedi.")
                }
            )
        }
    }

    fun completeSharedItem(item: ResolvedSharedItem) {
        viewModelScope.launch {
            val res = socialRepository.setOwnCompletionStatus(
                itemId = item.item.id,
                itemType = item.item.itemType,
                localTodayKey = currentDateKeyFlow.value,
                status = SharedCompletionMatcher.STATUS_DONE
            )
            res.fold(
                onSuccess = {
                    socialRepository.touchLastActiveDebounced()
                    showIslandBanner(
                        IslandBanner.Completed("Tamamlandı • +${SharedCompletionMatcher.DEFAULT_SHARED_ITEM_SCORE}p"),
                        3_000L
                    )
                },
                onFailure = { err ->
                    showSnackbar(err.message ?: "Ortak öğe tamamlanamadı.")
                }
            )
        }
    }

    fun skipSharedItem(item: ResolvedSharedItem) {
        viewModelScope.launch {
            val res = socialRepository.setOwnCompletionStatus(
                itemId = item.item.id,
                itemType = item.item.itemType,
                localTodayKey = currentDateKeyFlow.value,
                status = SharedCompletionMatcher.STATUS_SKIPPED
            )
            res.fold(
                onSuccess = {
                    socialRepository.touchLastActiveDebounced()
                    showIslandBanner(
                        IslandBanner.Skipped(showOffDayAction = !uiState.value.isOffDayMode),
                        4_500L
                    )
                },
                onFailure = { err ->
                    showSnackbar(err.message ?: "Ortak öğe pas geçilemedi.")
                }
            )
        }
    }

    fun clearSharedItemStatus(item: ResolvedSharedItem) {
        viewModelScope.launch {
            val res = socialRepository.setOwnCompletionStatus(
                itemId = item.item.id,
                itemType = item.item.itemType,
                localTodayKey = currentDateKeyFlow.value,
                status = null
            )
            res.onSuccess {
                socialRepository.touchLastActiveDebounced()
            }.onFailure { err ->
                showSnackbar(err.message ?: "Durum geri alınamadı.")
            }
        }
    }

    fun sendFriendRequest(code: String) {
        viewModelScope.launch {
            dialogStateFlow.update { it.copy(isSocialBusy = true) }
            val res = socialRepository.sendFriendRequestByCode(code)
            val msg = res.fold(
                onSuccess = { it },
                onFailure = { it.message ?: "Arkadaş isteği gönderilemedi." }
            )
            dialogStateFlow.update { it.copy(isSocialBusy = false, snackbarMessage = msg) }
        }
    }

    fun acceptFriendRequest(friendshipId: String) {
        viewModelScope.launch {
            dialogStateFlow.update { it.copy(isSocialBusy = true) }
            val res = socialRepository.acceptFriendRequest(friendshipId)
            val msg = res.fold(
                onSuccess = { "Arkadaşlık isteği kabul edildi." },
                onFailure = { it.message ?: "İstek kabul edilemedi." }
            )
            dialogStateFlow.update { it.copy(isSocialBusy = false, snackbarMessage = msg) }
        }
    }

    fun removeOrRejectFriendship(friendshipId: String, isReject: Boolean) {
        viewModelScope.launch {
            dialogStateFlow.update { it.copy(isSocialBusy = true) }
            val res = socialRepository.removeOrRejectFriendship(friendshipId)
            val msg = res.fold(
                onSuccess = { if (isReject) "İstek reddedildi." else "Arkadaş listesinden çıkarıldı." },
                onFailure = { it.message ?: "İşlem tamamlanamadı." }
            )
            dialogStateFlow.update { it.copy(isSocialBusy = false, snackbarMessage = msg) }
        }
    }

    fun showMessage(message: String) {
        showSnackbar(message)
    }

    fun deleteSharedItem(itemId: String) {
        viewModelScope.launch {
            val res = socialRepository.deleteSharedItem(itemId)
            res.fold(
                onSuccess = {
                    socialRepository.touchLastActiveDebounced()
                    showSnackbar("Ortak öğe silindi.")
                },
                onFailure = { err -> showSnackbar(err.message ?: "Ortak öğe silinemedi.") }
            )
        }
    }

    fun consumeSnackbar() {
        dialogStateFlow.update { it.copy(snackbarMessage = null) }
    }

    private fun requestCompleteOrAutoGraduate(
        task: TaskEntity,
        lockedPreResistance: Int,
        usedTimerMinutes: Int?
    ) {
        val boundedPre = lockedPreResistance.coerceIn(1, 10)
        viewModelScope.launch {
            if (task.type == TaskType.DAILY_ROUTINE) {
                val prefs = preferencesRepository.getPreferencesOnce()
                val mode = prefs.routineTrackingModes[task.id] ?: HabitTrackingMode.AUTO
                val pastLogs = repository.getCompletedLogsForTaskOnce(task.id)
                val status = HabitGraduationEvaluator.evaluate(pastLogs, task.resistanceScore)
                if (!status.shouldAskDifficulty(mode)) {
                    val settledPost = status.settledDifficultyScore
                    repository.completeTask(
                        task = task,
                        preTensionScore = boundedPre,
                        postDifficultyScore = settledPost,
                        usedTimerMinutes = usedTimerMinutes,
                        dateKey = currentDateKeyFlow.value
                    )
                    val earned = ScoreCalculator.scoreForLog(
                        log = TaskLogEntity(
                            taskId = task.id,
                            taskTitleSnapshot = task.title,
                            taskTypeSnapshot = task.type,
                            dateKey = currentDateKeyFlow.value,
                            status = LogStatus.COMPLETED,
                            preTensionScore = boundedPre,
                            postDifficultyScore = settledPost,
                            loggedAt = 0L
                        ),
                        tasksById = mapOf(task.id to task)
                    )
                    showIslandBanner(IslandBanner.Completed("Tamamlandı • +${earned}p"), 3_000L)
                    socialRepository.touchLastActiveDebounced()
                    return@launch
                }
            }

            dialogStateFlow.update {
                it.copy(
                    completeFlow = ActiveCompleteFlow(
                        task = task,
                        lockedPreResistance = boundedPre,
                        usedTimerMinutes = usedTimerMinutes
                    )
                )
            }
        }
    }

    private suspend fun checkFirstTimeGraduation(task: TaskEntity): Boolean {
        if (task.type != TaskType.DAILY_ROUTINE) return false
        val prefs = preferencesRepository.getPreferencesOnce()
        val mode = prefs.routineTrackingModes[task.id] ?: HabitTrackingMode.AUTO
        if (mode != HabitTrackingMode.AUTO || task.id in prefs.graduatedNotifiedTaskIds) {
            return false
        }
        val logs = repository.getCompletedLogsForTaskOnce(task.id)
        val status = HabitGraduationEvaluator.evaluate(logs, task.resistanceScore)
        if (status.isAutoGraduated) {
            preferencesRepository.markRoutineGraduationNotified(task.id)
            return true
        }
        return false
    }

    private suspend fun reconcilePendingEvaluationDialogAfterSync() {
        val openFlow = dialogStateFlow.value.completeFlow
        if (openFlow != null) {
            val dateKey = openFlow.pendingEvaluationItem?.dateKey?.ifBlank { currentDateKeyFlow.value }
                ?: currentDateKeyFlow.value
            val task = repository.getTaskByIdOnce(openFlow.task.id)
            val log = repository.getLogForTaskOnDateOnce(openFlow.task.id, dateKey)
            val alreadyResolved = task == null || task.isArchived ||
                (log != null && (
                    log.status == LogStatus.SKIPPED ||
                        (log.status == LogStatus.COMPLETED && log.postDifficultyScore != null)
                    ))
            if (alreadyResolved) {
                dialogStateFlow.update { it.copy(completeFlow = null) }
            socialRepository.touchLastActiveDebounced()
                preferencesRepository.removePendingEvaluation(openFlow.task.id, dateKey)
                openNextPendingEvaluationIfNeeded(resetSessionTotal = false)
            }
        } else if (!suppressQueueUntilResume) {
            openNextPendingEvaluationIfNeeded(resetSessionTotal = false)
        }
    }

    private suspend fun openNextPendingEvaluationIfNeeded(resetSessionTotal: Boolean) {
        if (suppressQueueUntilResume) return
        if (dialogStateFlow.value.completeFlow != null) return

        while (true) {
            val queue = preferencesRepository.getPreferencesOnce().pendingEvaluations
            if (queue.isEmpty()) {
                pendingQueueSessionTotal = 0
                return
            }

            val head = queue.first()
            val task = repository.getTaskByIdOnce(head.taskId)
            val targetDateKey = head.dateKey.ifBlank { currentDateKeyFlow.value }
            val existingLog = repository.getLogForTaskOnDateOnce(head.taskId, targetDateKey)
            val alreadyResolved = existingLog != null && (
                existingLog.status == LogStatus.SKIPPED ||
                    (existingLog.status == LogStatus.COMPLETED && existingLog.postDifficultyScore != null)
                )
            if (task == null || task.isArchived || alreadyResolved) {
                preferencesRepository.removePendingEvaluationItem(head)
                continue
            }

            val remaining = queue.size
            if (resetSessionTotal || pendingQueueSessionTotal < remaining) {
                pendingQueueSessionTotal = remaining
            }
            val position = (pendingQueueSessionTotal - remaining + 1)
                .coerceIn(1, pendingQueueSessionTotal)

            dialogStateFlow.update {
                it.copy(
                    completeFlow = ActiveCompleteFlow(
                        task = task,
                        lockedPreResistance = head.preResistanceSnapshot.coerceIn(1, 10),
                        usedTimerMinutes = null,
                        pendingEvaluationItem = head,
                        queuePosition = position,
                        queueTotal = pendingQueueSessionTotal
                    )
                )
            }
            return
        }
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

    private data class ProfileSyncSnapshot(
        val isSignedIn: Boolean,
        val todayScore: Int,
        val dailyTarget: Int,
        val isOffDay: Boolean,
        val dateKey: String
    )

    private data class DialogState(
        val completeFlow: ActiveCompleteFlow? = null,
        val skipFlow: ActiveSkipFlow? = null,
        val editorFlow: ActiveEditorFlow? = null,
        val isSocialBusy: Boolean = false,
        val snackbarMessage: String? = null
    )
}
