package com.kisisel.maruzkalma.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class TaskType(val labelTr: String) {
    ONE_TIME("Tek Seferlik"),
    DAILY_ROUTINE("Günlük Rutin")
}
