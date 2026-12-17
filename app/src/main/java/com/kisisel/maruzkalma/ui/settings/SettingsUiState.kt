package com.kisisel.maruzkalma.ui.settings

import com.kisisel.maruzkalma.data.preferences.UserPreferences
import com.kisisel.maruzkalma.domain.mascot.WinterSeasonHelper
import com.kisisel.maruzkalma.domain.model.ThemeMode
import com.kisisel.maruzkalma.domain.sync.RealtimeConnectionState
import com.kisisel.maruzkalma.domain.sync.ResolvedFriend
import com.kisisel.maruzkalma.domain.sync.SupabaseConfig
import com.kisisel.maruzkalma.domain.sync.SyncConfig
import com.kisisel.maruzkalma.domain.sync.UserProfile
import com.kisisel.maruzkalma.domain.update.UpdateCacheState
import java.time.LocalDate

data class SettingsUiState(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val dailyScoreTarget: Int = UserPreferences.RECOMMENDED_DAILY_TARGET,
    val weeklyScoreTarget: Int = UserPreferences.RECOMMENDED_WEEKLY_TARGET,
    val monthlyScoreTarget: Int = UserPreferences.RECOMMENDED_MONTHLY_TARGET,
    val yearlyScoreTarget: Int = UserPreferences.RECOMMENDED_YEARLY_TARGET,
    val dailyReminderEnabled: Boolean = false,
    val dailyReminderHour: Int = 10,
    val dailyReminderMinute: Int = 0,
    val endOfDayNotificationEnabled: Boolean = false,
    val endOfDayNotificationHour: Int = 22,
    val endOfDayNotificationMinute: Int = 0,
    val syncConfig: SyncConfig = SyncConfig(),
    val supabaseConfig: SupabaseConfig = SupabaseConfig(),
    val realtimeState: RealtimeConnectionState = RealtimeConnectionState.DISCONNECTED,
    val myProfile: UserProfile? = null,
    val acceptedFriends: List<ResolvedFriend> = emptyList(),
    val incomingFriendRequests: List<ResolvedFriend> = emptyList(),
    val outgoingFriendRequests: List<ResolvedFriend> = emptyList(),
    val pendingOtpEmail: String? = null,
    val otpResendCountdownSec: Int = 0,
    val pendingRecoveryEmail: String? = null,
    val recoveryResendCountdownSec: Int = 0,
    val updateCache: UpdateCacheState = UpdateCacheState(),
    val isBusy: Boolean = false,
    val snackbarMessage: String? = null,
    val mascotGravityEnabled: Boolean = true,
    val winterSnowEnabled: Boolean = WinterSeasonHelper.isWinterMonth(LocalDate.now().monthValue)
)
