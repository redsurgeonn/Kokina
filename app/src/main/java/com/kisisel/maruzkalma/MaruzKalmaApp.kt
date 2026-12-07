package com.kisisel.maruzkalma

import android.app.Application
import com.kisisel.maruzkalma.worker.NotificationHelper
import com.kisisel.maruzkalma.worker.RoutineReminderScheduler
import com.kisisel.maruzkalma.worker.WorkScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class MaruzKalmaApp : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        NotificationHelper.ensureChannels(this)

        appScope.launch {
            container.exposureRepository.syncDayRolloverIfNeeded()
            val prefs = container.preferencesRepository.getPreferencesOnce()
            WorkScheduler.syncAllSchedules(this@MaruzKalmaApp, prefs)
            val activeTasks = container.exposureRepository.getActiveTasksOnce()
            RoutineReminderScheduler.rescheduleAll(
                context = this@MaruzKalmaApp,
                activeTasks = activeTasks,
                reminders = prefs.routineReminders
            )
        }
    }
}
