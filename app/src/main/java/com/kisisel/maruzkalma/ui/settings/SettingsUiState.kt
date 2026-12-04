package com.kisisel.maruzkalma.ui.settings

data class SettingsUiState(
    val dailyReminderEnabled: Boolean = false,
    val dailyReminderHour: Int = 10,
    val dailyReminderMinute: Int = 0,
    val endOfDayNotificationEnabled: Boolean = false,
    val endOfDayNotificationHour: Int = 22,
    val endOfDayNotificationMinute: Int = 0,
    val isBusy: Boolean = false,
    val snackbarMessage: String? = null
)
