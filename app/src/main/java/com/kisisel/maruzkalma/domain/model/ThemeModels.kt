package com.kisisel.maruzkalma.domain.model

enum class ThemeMode(val labelTr: String) {
    DARK("Karanlık"),
    LIGHT("Aydınlık");

    companion object {
        fun fromStoredName(raw: String?): ThemeMode {
            return when (raw) {
                "LIGHT" -> LIGHT
                else -> DARK
            }
        }
    }
}
