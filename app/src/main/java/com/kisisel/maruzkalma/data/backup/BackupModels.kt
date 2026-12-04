package com.kisisel.maruzkalma.data.backup

import com.kisisel.maruzkalma.data.local.entity.TaskEntity
import com.kisisel.maruzkalma.data.local.entity.TaskLogEntity
import com.kisisel.maruzkalma.domain.model.LogStatus
import com.kisisel.maruzkalma.domain.model.SkipReason
import com.kisisel.maruzkalma.domain.model.TaskType
import kotlinx.serialization.Serializable

@Serializable
data class BackupPayload(
    val schemaVersion: Int,
    val exportedAtEpochMs: Long,
    val appVersionName: String,
    val tasks: List<BackupTaskDto>,
    val taskLogs: List<BackupTaskLogDto>
)

@Serializable
data class BackupTaskDto(
    val id: Long,
    val title: String,
    val type: TaskType,
    val resistanceScore: Int,
    val smallestFirstStep: String? = null,
    val isOffDayTask: Boolean = false,
    val isWeeklyFocus: Boolean = false,
    val isArchived: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long
)

@Serializable
data class BackupTaskLogDto(
    val id: Long,
    val taskId: Long,
    val taskTitleSnapshot: String,
    val taskTypeSnapshot: TaskType,
    val dateKey: String,
    val status: LogStatus,
    val preTensionScore: Int? = null,
    val postDifficultyScore: Int? = null,
    val usedTimerMinutes: Int? = null,
    val skipReason: SkipReason? = null,
    val loggedAt: Long
)

sealed interface BackupResult {
    data class Success(val message: String) : BackupResult
    data class Failure(val message: String) : BackupResult
}

fun TaskEntity.toBackupDto(): BackupTaskDto = BackupTaskDto(
    id = id,
    title = title,
    type = type,
    resistanceScore = resistanceScore,
    smallestFirstStep = smallestFirstStep,
    isOffDayTask = isOffDayTask,
    isWeeklyFocus = isWeeklyFocus,
    isArchived = isArchived,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun BackupTaskDto.toEntity(): TaskEntity = TaskEntity(
    id = id,
    title = title,
    type = type,
    resistanceScore = resistanceScore.coerceIn(1, 10),
    smallestFirstStep = smallestFirstStep,
    isOffDayTask = isOffDayTask,
    isWeeklyFocus = isWeeklyFocus,
    isArchived = isArchived,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun TaskLogEntity.toBackupDto(): BackupTaskLogDto = BackupTaskLogDto(
    id = id,
    taskId = taskId,
    taskTitleSnapshot = taskTitleSnapshot,
    taskTypeSnapshot = taskTypeSnapshot,
    dateKey = dateKey,
    status = status,
    preTensionScore = preTensionScore,
    postDifficultyScore = postDifficultyScore,
    usedTimerMinutes = usedTimerMinutes,
    skipReason = skipReason,
    loggedAt = loggedAt
)

fun BackupTaskLogDto.toEntity(): TaskLogEntity = TaskLogEntity(
    id = id,
    taskId = taskId,
    taskTitleSnapshot = taskTitleSnapshot,
    taskTypeSnapshot = taskTypeSnapshot,
    dateKey = dateKey,
    status = status,
    preTensionScore = preTensionScore?.coerceIn(1, 10),
    postDifficultyScore = postDifficultyScore?.coerceIn(1, 10),
    usedTimerMinutes = usedTimerMinutes,
    skipReason = skipReason,
    loggedAt = loggedAt
)
