package com.kisisel.maruzkalma.widget

import com.kisisel.maruzkalma.domain.model.TaskType

class TasksWidgetProvider : BaseDoableWidgetProvider() {
    override val taskType: TaskType = TaskType.ONE_TIME
    override val headerTitle: String = "Görevler"
}
