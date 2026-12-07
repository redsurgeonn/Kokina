package com.kisisel.maruzkalma.worker

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.kisisel.maruzkalma.data.local.entity.TaskEntity
import com.kisisel.maruzkalma.domain.model.TaskType
import com.kisisel.maruzkalma.domain.reminder.RoutineReminderConfig
import java.time.LocalDateTime
import java.time.ZoneId

object RoutineReminderScheduler {

    const val ACTION_PRIMARY_REMINDER = "com.kisisel.maruzkalma.reminder.ACTION_PRIMARY"
    const val ACTION_FOLLOW_UP_REMINDER = "com.kisisel.maruzkalma.reminder.ACTION_FOLLOW_UP"
    const val ACTION_COMPLETE_FROM_NOTIFICATION = "com.kisisel.maruzkalma.reminder.ACTION_COMPLETE"

    const val EXTRA_TASK_ID = "extra_routine_task_id"
    const val EXTRA_NOTIFICATION_ID = "extra_routine_notification_id"

    fun schedulePrimary(
        context: Context,
        taskId: Long,
        config: RoutineReminderConfig,
        forceNextDay: Boolean = false
    ) {
        if (!config.enabled) {
            cancelAllForTask(context, taskId)
            return
        }

        val now = LocalDateTime.now()
        var target = now
            .withHour(config.hour.coerceIn(0, 23))
            .withMinute(config.minute.coerceIn(0, 59))
            .withSecond(0)
            .withNano(0)

        if (forceNextDay || !target.isAfter(now)) {
            target = target.plusDays(1)
        }

        val triggerAtMillis = target.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val pendingIntent = buildPendingIntent(
            context = context,
            taskId = taskId,
            action = ACTION_PRIMARY_REMINDER,
            requestCode = primaryRequestCode(taskId)
        )
        scheduleAlarmSafely(context, triggerAtMillis, pendingIntent)
    }

    fun scheduleFollowUp(
        context: Context,
        taskId: Long,
        offsetHours: Int
    ) {
        if (offsetHours <= 0) {
            cancelFollowUp(context, taskId)
            return
        }
        val triggerAtMillis = System.currentTimeMillis() + offsetHours.coerceIn(1, 4) * 3_600_000L
        val pendingIntent = buildPendingIntent(
            context = context,
            taskId = taskId,
            action = ACTION_FOLLOW_UP_REMINDER,
            requestCode = followUpRequestCode(taskId)
        )
        scheduleAlarmSafely(context, triggerAtMillis, pendingIntent)
    }

    fun cancelFollowUp(context: Context, taskId: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val followUpIntent = buildPendingIntent(
            context = context,
            taskId = taskId,
            action = ACTION_FOLLOW_UP_REMINDER,
            requestCode = followUpRequestCode(taskId)
        )
        alarmManager.cancel(followUpIntent)
        followUpIntent.cancel()
    }

    fun cancelAllForTask(context: Context, taskId: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val primaryIntent = buildPendingIntent(
            context = context,
            taskId = taskId,
            action = ACTION_PRIMARY_REMINDER,
            requestCode = primaryRequestCode(taskId)
        )
        alarmManager.cancel(primaryIntent)
        primaryIntent.cancel()
        cancelFollowUp(context, taskId)
    }

    fun rescheduleAll(
        context: Context,
        activeTasks: List<TaskEntity>,
        reminders: Map<Long, RoutineReminderConfig>
    ) {
        val activeRoutineIds = activeTasks
            .asSequence()
            .filter { !it.isArchived && it.type == TaskType.DAILY_ROUTINE }
            .map { it.id }
            .toSet()

        reminders.forEach { (taskId, config) ->
            if (taskId in activeRoutineIds && config.enabled) {
                schedulePrimary(context, taskId, config, forceNextDay = false)
            } else {
                cancelAllForTask(context, taskId)
            }
        }
    }

    private fun scheduleAlarmSafely(
        context: Context,
        triggerAtMillis: Long,
        pendingIntent: PendingIntent
    ) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val canUseExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }

        if (canUseExact) {
            try {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
                return
            } catch (_: SecurityException) {
                // Android 14-16 exact alarm izni yoksa güvenli fallback.
            }
        }

        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            triggerAtMillis,
            pendingIntent
        )
    }

    private fun buildPendingIntent(
        context: Context,
        taskId: Long,
        action: String,
        requestCode: Int
    ): PendingIntent {
        val intent = Intent(context, RoutineReminderReceiver::class.java).apply {
            this.action = action
            putExtra(EXTRA_TASK_ID, taskId)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun primaryRequestCode(taskId: Long): Int = 30_000 + (taskId % 10_000L).toInt()
    private fun followUpRequestCode(taskId: Long): Int = 40_000 + (taskId % 10_000L).toInt()
}
