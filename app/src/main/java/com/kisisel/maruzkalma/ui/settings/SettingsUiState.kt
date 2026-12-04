package com.kisisel.maruzkalma.ui.settings

import com.kisisel.maruzkalma.domain.model.AccentPalette
import com.kisisel.maruzkalma.domain.model.ThemeMode

data class SettingsUiState(
    val themeMode: ThemeMode = ThemeMode.AMOLED,
    val accentPalette: AccentPalette = AccentPalette.EMERALD,
    val dailyReminderEnabled: Boolean = false,
    val dailyReminderHour: Int = 10,
    val dailyReminderMinute: Int = 0,
    val endOfDayNotificationEnabled: Boolean = false,
    val endOfDayNotificationHour: Int = 22,
    val endOfDayNotificationMinute: Int = 0,
    val isBusy: Boolean = false,
    val snackbarMessage: String? = null
)
