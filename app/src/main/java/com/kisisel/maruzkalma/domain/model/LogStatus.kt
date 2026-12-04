package com.kisisel.maruzkalma.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class LogStatus(val labelTr: String) {
    COMPLETED("Tamamlandı"),
    SKIPPED("Bugün Pas")
}
