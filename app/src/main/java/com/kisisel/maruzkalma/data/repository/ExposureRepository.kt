package com.kisisel.maruzkalma.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.kisisel.maruzkalma.data.local.AppDatabase
import com.kisisel.maruzkalma.data.local.entity.TaskEntity
import com.kisisel.maruzkalma.data.local.entity.TaskLogEntity
import com.kisisel.maruzkalma.data.preferences.UserPreferencesRepository
import com.kisisel.maruzkalma.domain.evaluation.PendingEvaluationItem
import com.kisisel.maruzkalma.domain.habit.HabitGraduationEvaluator
import com.kisisel.maruzkalma.domain.habit.HabitTrackingMode
import com.kisisel.maruzkalma.domain.model.LogStatus
import com.kisisel.maruzkalma.domain.model.SkipReason
import com.kisisel.maruzkalma.domain.model.TaskType
import com.kisisel.maruzkalma.domain.report.WeeklyReportFormatter
import com.kisisel.maruzkalma.domain.sync.KokinaSyncMerger
import com.kisisel.maruzkalma.domain.util.DateKeyProvider
import com.kisisel.maruzkalma.widget.WidgetUpdater
import com.kisisel.maruzkalma.worker.RoutineReminderScheduler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ExposureRepository(
    private val appContext: Context,
    private val database: AppDatabase,
    private val preferencesRepository: UserPreferencesRepository,
    private val onLocalDataMutated: () -> Unit = {}
) {
    private val taskDao = database.taskDao()
    private val taskLogDao = database.taskLogDao()

    fun observeActiveTasks(): Flow<List<TaskEntity>> = taskDao.observeActiveTasks()

    fun observeAllTasks(): Flow<List<TaskEntity>> = taskDao.observeAllTasks()

    fun observeAllLogs(): Flow<List<TaskLogEntity>> = taskLogDao.observeAllLogs()

    fun observeWeeklyFocusTask(): Flow<TaskEntity?> = taskDao.observeWeeklyFocusTask()

    fun observeLogsForDate(dateKey: String): Flow<List<TaskLogEntity>> =
        taskLogDao.observeLogsForDate(dateKey)

    fun observeRecentFocusPreScores(taskId: Long, limit: Int = 5): Flow<List<Int>> =
        taskLogDao.observeRecentCompletedPreScores(taskId, limit).map { it.reversed() }

    suspend fun saveTask(
        editingTaskId: Long? = null,
        title: String,
        type: TaskType,
        resistanceScore: Int,
        smallestFirstStep: String?,
        isOffDayTask: Boolean,
        isWeeklyFocus: Boolean
    ): Long {
        val cleanTitle = title.trim()
        require(cleanTitle.isNotEmpty()) { "Görev başlığı boş olamaz." }

        val cleanStep = smallestFirstStep?.trim()?.takeIf { it.isNotEmpty() }
        val boundedScore = resistanceScore.coerceIn(1, 10)
        val now = System.currentTimeMillis()

        return database.withTransaction {
            val existing = editingTaskId?.let { taskDao.getTaskById(it) }
            if (isWeeklyFocus) {
                taskDao.clearAllWeeklyFocus(now)
            }
            val entity = TaskEntity(
                id = existing?.id ?: 0L,
                title = cleanTitle,
                type = type,
                resistanceScore = boundedScore,
                smallestFirstStep = cleanStep,
                isOffDayTask = isOffDayTask,
                isWeeklyFocus = isWeeklyFocus,
                isArchived = existing?.isArchived ?: false,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now
            )
            val savedId = taskDao.upsert(entity)
            if (savedId > 0L) savedId else entity.id
        }.also { savedId ->
            preferencesRepository.recordItemUpdatedAt(KokinaSyncMerger.taskKey(savedId), now)
            WidgetUpdater.refreshAll(appContext)
            onLocalDataMutated()
        }
    }

    suspend fun archiveTask(taskId: Long) {
        taskDao.archiveTask(taskId = taskId, updatedAt = System.currentTimeMillis())
        RoutineReminderScheduler.cancelAllForTask(appContext, taskId)
        preferencesRepository.cleanupTaskPreferences(taskId)
        WidgetUpdater.refreshAll(appContext)
        onLocalDataMutated()
    }

    suspend fun getTaskByIdOnce(taskId: Long): TaskEntity? = taskDao.getTaskById(taskId)

    suspend fun getLogForTaskOnDateOnce(taskId: Long, dateKey: String): TaskLogEntity? =
        taskLogDao.getLogsForDateOnce(dateKey)
            .filter { it.taskId == taskId }
            .maxByOrNull { it.loggedAt }

    suspend fun getActiveTasksOnce(): List<TaskEntity> =
        taskDao.getActiveTasksByTypeOnce(TaskType.DAILY_ROUTINE) +
            taskDao.getActiveTasksByTypeOnce(TaskType.ONE_TIME)

    suspend fun getCompletedLogsForTaskOnce(taskId: Long): List<TaskLogEntity> =
        taskLogDao.getCompletedLogsForTaskOnce(taskId)

    suspend fun isTaskHandledOnDate(
        taskId: Long,
        dateKey: String = DateKeyProvider.todayKey()
    ): Boolean {
        val todayLogs = taskLogDao.getLogsForDateOnce(dateKey)
        return todayLogs.any { it.taskId == taskId }
    }

    suspend fun completeTask(
        task: TaskEntity,
        preTensionScore: Int,
        postDifficultyScore: Int,
        usedTimerMinutes: Int? = null,
        dateKey: String = DateKeyProvider.todayKey()
    ) {
        val now = System.currentTimeMillis()
        val log = TaskLogEntity(
            taskId = task.id,
            taskTitleSnapshot = task.title,
            taskTypeSnapshot = task.type,
            dateKey = dateKey,
            status = LogStatus.COMPLETED,
            preTensionScore = preTensionScore.coerceIn(1, 10),
            postDifficultyScore = postDifficultyScore.coerceIn(1, 10),
            usedTimerMinutes = usedTimerMinutes,
            skipReason = null,
            loggedAt = now
        )
        taskLogDao.insert(log)
        taskDao.touchUpdatedAt(task.id, now)
        preferencesRepository.recordItemsUpdatedAt(
            listOf(
                KokinaSyncMerger.taskKey(task.id),
                KokinaSyncMerger.logKey(task.id, dateKey),
                KokinaSyncMerger.evalKey(task.id, dateKey)
            ),
            now
        )
        RoutineReminderScheduler.cancelFollowUp(appContext, task.id)
        preferencesRepository.removePendingEvaluation(task.id, dateKey)
        WidgetUpdater.refreshAll(appContext)
        onLocalDataMutated()
    }

    suspend fun skipTask(
        task: TaskEntity,
        reason: SkipReason,
        preTensionScore: Int? = null,
        dateKey: String = DateKeyProvider.todayKey()
    ) {
        val now = System.currentTimeMillis()
        val log = TaskLogEntity(
            taskId = task.id,
            taskTitleSnapshot = task.title,
            taskTypeSnapshot = task.type,
            dateKey = dateKey,
            status = LogStatus.SKIPPED,
            preTensionScore = preTensionScore?.coerceIn(1, 10),
            postDifficultyScore = null,
            usedTimerMinutes = null,
            skipReason = reason,
            loggedAt = now
        )
        taskLogDao.insert(log)
        taskDao.touchUpdatedAt(task.id, now)
        preferencesRepository.recordItemsUpdatedAt(
            listOf(
                KokinaSyncMerger.taskKey(task.id),
                KokinaSyncMerger.logKey(task.id, dateKey),
                KokinaSyncMerger.evalKey(task.id, dateKey)
            ),
            now
        )
        RoutineReminderScheduler.cancelFollowUp(appContext, task.id)
        preferencesRepository.removePendingEvaluation(task.id, dateKey)
        WidgetUpdater.refreshAll(appContext)
        onLocalDataMutated()
    }

    suspend fun toggleQuickCompleteFromWidget(
        taskId: Long,
        dateKey: String = DateKeyProvider.todayKey()
    ) {
        val task = taskDao.getTaskById(taskId) ?: return
        val todayLogs = taskLogDao.getLogsForDateOnce(dateKey)
        val hasCompletedToday = todayLogs.any {
            it.taskId == taskId && it.status == LogStatus.COMPLETED
        }
        if (hasCompletedToday) {
            taskLogDao.deleteCompletedLogsForTaskOnDate(taskId = taskId, dateKey = dateKey)
            preferencesRepository.removePendingEvaluation(taskId = taskId, dateKey = dateKey)
        } else {
            completeExternallyInternal(task = task, dateKey = dateKey)
        }
        WidgetUpdater.refreshAll(appContext)
    }

    suspend fun completeTaskFromExternal(
        taskId: Long,
        dateKey: String = DateKeyProvider.todayKey()
    ) {
        val task = taskDao.getTaskById(taskId) ?: return
        val todayLogs = taskLogDao.getLogsForDateOnce(dateKey)
        val alreadyCompleted = todayLogs.any {
            it.taskId == taskId && it.status == LogStatus.COMPLETED
        }
        if (!alreadyCompleted) {
            completeExternallyInternal(task = task, dateKey = dateKey)
            WidgetUpdater.refreshAll(appContext)
        }
    }

    private suspend fun completeExternallyInternal(
        task: TaskEntity,
        dateKey: String
    ) {
        val now = System.currentTimeMillis()
        val preScore = task.resistanceScore.coerceIn(1, 10)
        val prefs = preferencesRepository.getPreferencesOnce()

        var shouldEnqueue = true
        var postScore: Int? = null

        if (task.type == TaskType.DAILY_ROUTINE) {
            val mode = prefs.routineTrackingModes[task.id] ?: HabitTrackingMode.AUTO
            val pastLogs = taskLogDao.getCompletedLogsForTaskOnce(task.id)
            val status = HabitGraduationEvaluator.evaluate(
                logs = pastLogs,
                fallbackResistance = preScore
            )
            if (!status.shouldAskDifficulty(mode)) {
                shouldEnqueue = false
                postScore = status.settledDifficultyScore
            }
        }

        val log = TaskLogEntity(
            taskId = task.id,
            taskTitleSnapshot = task.title,
            taskTypeSnapshot = task.type,
            dateKey = dateKey,
            status = LogStatus.COMPLETED,
            preTensionScore = preScore,
            postDifficultyScore = postScore,
            usedTimerMinutes = null,
            skipReason = null,
            loggedAt = now
        )
        taskLogDao.insert(log)
        taskDao.touchUpdatedAt(task.id, now)
        val keysToTouch = buildList {
            add(KokinaSyncMerger.taskKey(task.id))
            add(KokinaSyncMerger.logKey(task.id, dateKey))
            if (!shouldEnqueue) {
                add(KokinaSyncMerger.evalKey(task.id, dateKey))
            }
        }
        preferencesRepository.recordItemsUpdatedAt(keysToTouch, now)
        RoutineReminderScheduler.cancelFollowUp(appContext, task.id)

        if (shouldEnqueue) {
            preferencesRepository.enqueuePendingEvaluation(
                PendingEvaluationItem(
                    taskId = task.id,
                    completedAtMillis = now,
                    preResistanceSnapshot = preScore,
                    dateKey = dateKey
                )
            )
        }
    }

    suspend fun updatePendingEvaluationPostDifficulty(
        item: PendingEvaluationItem,
        postDifficultyScore: Int
    ) {
        val now = System.currentTimeMillis()
        val targetDateKey = item.dateKey.ifBlank { DateKeyProvider.todayKey() }
        val dayLogs = taskLogDao.getLogsForDateOnce(targetDateKey)
        val matchingLog = dayLogs.firstOrNull {
            it.taskId == item.taskId && it.status == LogStatus.COMPLETED
        }
        if (matchingLog != null) {
            taskLogDao.updatePostDifficultyById(
                logId = matchingLog.id,
                postDifficultyScore = postDifficultyScore.coerceIn(1, 10),
                loggedAt = now
            )
            taskDao.touchUpdatedAt(item.taskId, now)
            preferencesRepository.recordItemsUpdatedAt(
                listOf(
                    KokinaSyncMerger.taskKey(item.taskId),
                    KokinaSyncMerger.logKey(item.taskId, targetDateKey),
                    KokinaSyncMerger.evalKey(item.taskId, targetDateKey)
                ),
                now
            )
        }
        preferencesRepository.removePendingEvaluationItem(item)
        WidgetUpdater.refreshAll(appContext)
        onLocalDataMutated()
    }

    /**
     * Gece 00:00 geçtiğinde önceki günlerden kalan COMPLETED durumundaki ONE_TIME görevleri
     * otomatik arşivler; günlük rutinler yeni günün boş loglarıyla temiz başlar.
     *
     * @return Gün değişimi gerçekleştiyse true.
     */
    suspend fun syncDayRolloverIfNeeded(
        currentDateKey: String = DateKeyProvider.todayKey()
    ): Boolean {
        val prefs = preferencesRepository.getPreferencesOnce()
        return DayRolloverLogic.execute(
            lastActiveDateKey = prefs.lastActiveDateKey,
            currentDateKey = currentDateKey,
            archiveCompletedOneTime = { dateKey, updatedAt ->
                database.withTransaction {
                    taskDao.archiveCompletedOneTimeTasksBeforeDate(
                        currentDateKey = dateKey,
                        updatedAt = updatedAt
                    )
                }
            },
            disableOffDayMode = { preferencesRepository.setOffDayMode(false) },
            saveLastActiveDateKey = { preferencesRepository.setLastActiveDateKey(it) },
            refreshWidgets = { WidgetUpdater.refreshAll(appContext) }
        )
    }

    suspend fun closeDayManually(
        currentDateKey: String = DateKeyProvider.todayKey()
    ) {
        val now = System.currentTimeMillis()
        database.withTransaction {
            taskDao.archiveCompletedOneTimeTasksOnOrBeforeDate(
                dateKey = currentDateKey,
                updatedAt = now
            )
        }
        preferencesRepository.setLastActiveDateKey(currentDateKey)
        WidgetUpdater.refreshAll(appContext)
    }

    suspend fun buildLast7DaysReport(): String {
        val endDateKey = DateKeyProvider.todayKey()
        val startDateKey = DateKeyProvider.daysAgoKey(6)
        val logs = taskLogDao.getLogsSinceDate(startDateKey)
        return WeeklyReportFormatter.format(
            startDateKey = startDateKey,
            endDateKey = endDateKey,
            logs = logs
        )
    }
}

internal object DayRolloverLogic {
    suspend fun execute(
        lastActiveDateKey: String?,
        currentDateKey: String,
        archiveCompletedOneTime: suspend (currentDateKey: String, updatedAt: Long) -> Unit,
        disableOffDayMode: suspend () -> Unit,
        saveLastActiveDateKey: suspend (String) -> Unit,
        refreshWidgets: () -> Unit,
        nowMillis: () -> Long = { System.currentTimeMillis() }
    ): Boolean {
        if (lastActiveDateKey.isNullOrBlank()) {
            saveLastActiveDateKey(currentDateKey)
            return false
        }
        if (lastActiveDateKey >= currentDateKey) {
            return false
        }

        archiveCompletedOneTime(currentDateKey, nowMillis())
        disableOffDayMode()
        saveLastActiveDateKey(currentDateKey)
        refreshWidgets()
        return true
    }
}
