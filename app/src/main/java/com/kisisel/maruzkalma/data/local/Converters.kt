package com.kisisel.maruzkalma.data.local

import androidx.room.TypeConverter
import com.kisisel.maruzkalma.domain.model.LogStatus
import com.kisisel.maruzkalma.domain.model.SkipReason
import com.kisisel.maruzkalma.domain.model.TaskType

class Converters {
    @TypeConverter
    fun fromTaskType(value: TaskType): String = value.name

    @TypeConverter
    fun toTaskType(value: String): TaskType = TaskType.valueOf(value)

    @TypeConverter
    fun fromLogStatus(value: LogStatus): String = value.name

    @TypeConverter
    fun toLogStatus(value: String): LogStatus = LogStatus.valueOf(value)

    @TypeConverter
    fun fromSkipReason(value: SkipReason?): String? = value?.name

    @TypeConverter
    fun toSkipReason(value: String?): SkipReason? = value?.let { SkipReason.valueOf(it) }
}
