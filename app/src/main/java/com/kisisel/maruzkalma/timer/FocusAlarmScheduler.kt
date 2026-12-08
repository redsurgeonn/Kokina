package com.kisisel.maruzkalma.timer

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.kisisel.maruzkalma.MainActivity
import com.kisisel.maruzkalma.R
import com.kisisel.maruzkalma.domain.focus.ActiveFocusSession
import com.kisisel.maruzkalma.domain.focus.FocusPhase
import com.kisisel.maruzkalma.worker.NotificationHelper

object FocusAlarmScheduler {
    const val CHANNEL_ONGOING_ID = "kokina_focus_ongoing_channel"
    const val CHANNEL_ALARM_ID = "kokina_focus_alarm_channel"

    const val NOTIFICATION_ID_ONGOING = 2001
    const val NOTIFICATION_ID_ALARM = 2002

    const val ACTION_FOCUS_ALARM_FIRED = "com.kisisel.maruzkalma.focus.ACTION_ALARM_FIRED"
    const val ACTION_STOP_FOCUS_FROM_NOTIFICATION = "com.kisisel.maruzkalma.focus.ACTION_STOP_NOTIFICATION"
    const val ACTION_SILENCE_ALARM = "com.kisisel.maruzkalma.focus.ACTION_SILENCE_ALARM"

    private const val REQUEST_CODE_ALARM = 50_001
    private const val REQUEST_CODE_SHOW = 50_002
    private const val REQUEST_CODE_STOP = 50_003

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return

        val ongoing = NotificationChannel(
            CHANNEL_ONGOING_ID,
            "Kokina Odak Sayacı",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Aktif odak geri sayım bildirimi."
            setShowBadge(false)
        }

        val alarm = NotificationChannel(
            CHANNEL_ALARM_ID,
            "Kokina Odak Bitiş Alarmı",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Odak veya mola süresi dolduğunda ekranı uyandıran alarm."
            setSound(null, null) // Ses FocusAlarmSoundPlayer ile USAGE_ALARM üzerinden çalınır.
            enableVibration(false)
        }

        manager.createNotificationChannel(ongoing)
        manager.createNotificationChannel(alarm)
    }

    fun scheduleAlarm(context: Context, endTimeMillis: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val alarmIntent = buildAlarmPendingIntent(context)
        val showIntent = buildOpenAppPendingIntent(context)

        val canUseExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }

        if (canUseExact) {
            try {
                alarmManager.setAlarmClock(
                    AlarmManager.AlarmClockInfo(endTimeMillis, showIntent),
                    alarmIntent
                )
                return
            } catch (_: SecurityException) {
                // İzin yoksa güvenli fallback.
            }
        }

        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            endTimeMillis,
            alarmIntent
        )
    }

    fun cancelAlarm(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val alarmIntent = buildAlarmPendingIntent(context)
        alarmManager.cancel(alarmIntent)
        alarmIntent.cancel()
    }

    fun showOngoingNotification(context: Context, session: ActiveFocusSession) {
        if (!NotificationHelper.hasNotificationPermission(context)) return
        ensureChannels(context)

        val now = System.currentTimeMillis()
        val isRunning = !session.isPaused && session.endTimeMillis > now
        val phaseLabel = if (session.phase == FocusPhase.BREAK) {
            "Mola (${session.breakMinutes} dk)"
        } else {
            val cycleSuffix = if (session.totalCycles > 1) {
                " • Döngü ${session.currentCycle}/${session.totalCycles}"
            } else {
                ""
            }
            "Odak (${session.focusMinutes} dk)$cycleSuffix"
        }

        val title = session.taskTitle ?: "Kokina Odak"
        val contentText = if (session.isPaused) {
            val rem = session.pausedRemainingSeconds.coerceAtLeast(0)
            "Duraklatıldı (%02d:%02d)".format(rem / 60, rem % 60)
        } else {
            phaseLabel
        }

        val stopIntent = Intent(context, FocusAlarmReceiver::class.java).apply {
            action = ACTION_STOP_FOCUS_FROM_NOTIFICATION
        }
        val stopPendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_STOP,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ONGOING_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(buildOpenAppPendingIntent(context))
            .setUsesChronometer(isRunning)
            .setChronometerCountDown(true)
            .setWhen(if (isRunning) session.endTimeMillis else now)
            .addAction(0, "Durdur", stopPendingIntent)

        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_ONGOING, builder.build())
    }

    fun cancelOngoingNotification(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_ONGOING)
    }

    fun cancelAlarmNotification(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_ALARM)
    }

    private fun buildAlarmPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, FocusAlarmReceiver::class.java).apply {
            action = ACTION_FOCUS_ALARM_FIRED
        }
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_ALARM,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildOpenAppPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context,
            REQUEST_CODE_SHOW,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
