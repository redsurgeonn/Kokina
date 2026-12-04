package com.kisisel.maruzkalma.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class SkipReason(val labelTr: String) {
    FATIGUE("Yorgunluk"),
    ANXIETY_TENSION("Kaygı/Gerginlik"),
    OVERWHELMED("Gözümde Büyüdü"),
    NO_TIME("Vakit Kalmadı")
}
