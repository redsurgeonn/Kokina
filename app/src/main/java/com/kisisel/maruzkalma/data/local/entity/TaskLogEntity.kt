package com.kisisel.maruzkalma.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.kisisel.maruzkalma.domain.model.LogStatus
import com.kisisel.maruzkalma.domain.model.SkipReason
import com.kisisel.maruzkalma.domain.model.TaskType

@Entity(
    tableName = "task_logs",
    foreignKeys = [
        ForeignKey(
            entity = TaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.NO_ACTION
        )
    ],
    indices = [
        Index(value = ["taskId"]),
        Index(value = ["dateKey"]),
        Index(value = ["taskId", "status", "loggedAt"])
    ]
)
data class TaskLogEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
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
