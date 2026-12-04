package com.kisisel.maruzkalma.widget

import com.kisisel.maruzkalma.domain.model.TaskType

class RoutinesWidgetProvider : BaseDoableWidgetProvider() {
    override val taskType: TaskType = TaskType.DAILY_ROUTINE
    override val headerTitle: String = "Rutinler"
}
