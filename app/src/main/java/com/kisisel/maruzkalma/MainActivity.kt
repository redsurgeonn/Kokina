package com.kisisel.maruzkalma

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kisisel.maruzkalma.data.preferences.UserPreferences
import com.kisisel.maruzkalma.domain.model.ThemeMode
import com.kisisel.maruzkalma.timer.FocusCompleteActivity
import com.kisisel.maruzkalma.timer.FocusTimerService
import com.kisisel.maruzkalma.ui.home.HomeViewModel
import com.kisisel.maruzkalma.ui.navigation.AppNavGraph
import com.kisisel.maruzkalma.ui.navigation.HomeViewModelFactory
import com.kisisel.maruzkalma.ui.theme.MaruzKalmaTheme
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

class MainActivity : ComponentActivity() {

    private val _userLeaveEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val userLeaveEvents: SharedFlow<Unit> = _userLeaveEvents.asSharedFlow()

    private lateinit var homeViewModel: HomeViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )

        val container = (application as MaruzKalmaApp).container
        homeViewModel = ViewModelProvider(
            this,
            HomeViewModelFactory(container)
        )[HomeViewModel::class.java]

        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> homeViewModel.onAppStarted()
                    Lifecycle.Event.ON_RESUME -> homeViewModel.onForegroundResumed()
                    Lifecycle.Event.ON_PAUSE -> homeViewModel.onForegroundPaused()
                    Lifecycle.Event.ON_STOP -> homeViewModel.onAppStopped()
                    else -> Unit
                }
            }
        )

        handleTimerNotificationIntent(intent)

        setContent {
            val prefs by container.preferencesRepository.preferencesFlow
                .collectAsStateWithLifecycle(initialValue = UserPreferences())
            val isDark = prefs.themeMode == ThemeMode.DARK

            MaruzKalmaTheme(themeMode = prefs.themeMode) {
                val bgColor = MaterialTheme.colorScheme.background.toArgb()
                SideEffect {
                    window.decorView.setBackgroundColor(bgColor)
                    val barStyle = if (isDark) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    }
                    enableEdgeToEdge(
                        statusBarStyle = barStyle,
                        navigationBarStyle = barStyle
                    )
                }

                AppNavGraph(
                    container = container,
                    homeViewModel = homeViewModel,
                    userLeaveEvents = userLeaveEvents
                )
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        _userLeaveEvents.tryEmit(Unit)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleTimerNotificationIntent(intent)
    }

    private fun handleTimerNotificationIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(FocusTimerService.EXTRA_COMPLETE_FROM_NOTIFICATION, false)) {
            intent.removeExtra(FocusTimerService.EXTRA_COMPLETE_FROM_NOTIFICATION)
            homeViewModel.openCompleteFromNotification(this)
        }
        val focusTaskId = intent.getLongExtra(FocusCompleteActivity.EXTRA_COMPLETE_TASK_ID, -1L)
        if (focusTaskId > 0L) {
            val preScore = intent.getIntExtra(FocusCompleteActivity.EXTRA_COMPLETE_PRE_SCORE, 5)
            val minutes = intent.getIntExtra(FocusCompleteActivity.EXTRA_COMPLETE_MINUTES, 25)
            intent.removeExtra(FocusCompleteActivity.EXTRA_COMPLETE_TASK_ID)
            homeViewModel.openCompleteFromFocusActivity(
                taskId = focusTaskId,
                preTensionScore = preScore,
                durationMinutes = minutes
            )
        }
    }
}
