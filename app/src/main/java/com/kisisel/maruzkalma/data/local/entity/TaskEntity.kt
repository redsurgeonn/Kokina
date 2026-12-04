package com.kisisel.maruzkalma.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.kisisel.maruzkalma.domain.model.TaskType

@Entity(tableName = "tasks")
data class TaskEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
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
