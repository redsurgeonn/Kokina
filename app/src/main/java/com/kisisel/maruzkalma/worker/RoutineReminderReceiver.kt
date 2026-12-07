package com.kisisel.maruzkalma.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.kisisel.maruzkalma.MaruzKalmaApp
import com.kisisel.maruzkalma.domain.model.TaskType
import com.kisisel.maruzkalma.domain.util.DateKeyProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class RoutineReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as MaruzKalmaApp
                val container = app.container
                val repository = container.exposureRepository
                val prefsRepo = container.preferencesRepository

                when (action) {
                    Intent.ACTION_BOOT_COMPLETED,
                    Intent.ACTION_MY_PACKAGE_REPLACED -> {
                        val prefs = prefsRepo.getPreferencesOnce()
                        val activeTasks = repository.getActiveTasksOnce()
                        RoutineReminderScheduler.rescheduleAll(
                            context = context,
                            activeTasks = activeTasks,
                            reminders = prefs.routineReminders
                        )
                    }

                    RoutineReminderScheduler.ACTION_PRIMARY_REMINDER -> {
                        val taskId = intent.getLongExtra(RoutineReminderScheduler.EXTRA_TASK_ID, -1L)
                        if (taskId <= 0L) return@launch

                        val prefs = prefsRepo.getPreferencesOnce()
                        val config = prefs.routineReminders[taskId]
                        val task = repository.getTaskByIdOnce(taskId)

                        if (task == null || task.isArchived || task.type != TaskType.DAILY_ROUTINE || config == null || !config.enabled) {
                            RoutineReminderScheduler.cancelAllForTask(context, taskId)
                            return@launch
                        }

                        // Yarının ana hatırlatmasını kur
                        RoutineReminderScheduler.schedulePrimary(
                            context = context,
                            taskId = taskId,
                            config = config,
                            forceNextDay = true
                        )

                        val todayKey = DateKeyProvider.todayKey()
                        val alreadyHandled = repository.isTaskHandledOnDate(taskId, todayKey)
                        val skipForOffDay = prefs.isOffDayMode && !task.isOffDayTask

                        if (!alreadyHandled && !skipForOffDay) {
                            NotificationHelper.showRoutinePrimaryReminder(
                                context = context,
                                taskId = task.id,
                                taskTitle = task.title
                            )
                            if (config.followUpOffsetHours > 0) {
                                RoutineReminderScheduler.scheduleFollowUp(
                                    context = context,
                                    taskId = taskId,
                                    offsetHours = config.followUpOffsetHours
                                )
                            }
                        } else {
                            RoutineReminderScheduler.cancelFollowUp(context, taskId)
                        }
                    }

                    RoutineReminderScheduler.ACTION_FOLLOW_UP_REMINDER -> {
                        val taskId = intent.getLongExtra(RoutineReminderScheduler.EXTRA_TASK_ID, -1L)
                        if (taskId <= 0L) return@launch

                        val prefs = prefsRepo.getPreferencesOnce()
                        val task = repository.getTaskByIdOnce(taskId)
                        if (task == null || task.isArchived || task.type != TaskType.DAILY_ROUTINE) {
                            return@launch
                        }

                        val todayKey = DateKeyProvider.todayKey()
                        val alreadyHandled = repository.isTaskHandledOnDate(taskId, todayKey)
                        val skipForOffDay = prefs.isOffDayMode && !task.isOffDayTask

                        // Zaten tamamlandıysa veya Pas geçildiyse sessizce iptal et
                        if (alreadyHandled || skipForOffDay) {
                            return@launch
                        }

                        NotificationHelper.showRoutineFollowUpReminder(
                            context = context,
                            taskId = task.id,
                            taskTitle = task.title
                        )
                    }

                    RoutineReminderScheduler.ACTION_COMPLETE_FROM_NOTIFICATION -> {
                        val taskId = intent.getLongExtra(RoutineReminderScheduler.EXTRA_TASK_ID, -1L)
                        val notificationId = intent.getIntExtra(RoutineReminderScheduler.EXTRA_NOTIFICATION_ID, -1)
                        if (notificationId > 0) {
                            NotificationManagerCompat.from(context).cancel(notificationId)
                        }
                        if (taskId > 0L) {
                            repository.completeTaskFromExternal(taskId)
                            RoutineReminderScheduler.cancelFollowUp(context, taskId)
                        }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
