package com.kisisel.maruzkalma.worker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.kisisel.maruzkalma.R

object NotificationHelper {
    const val CHANNEL_DAILY_REMINDER = "daily_reminder_channel"
    const val CHANNEL_END_OF_DAY = "end_of_day_channel"
    const val CHANNEL_ROUTINE_REMINDER = "routine_reminder_channel"

    private const val NOTIFICATION_ID_DAILY_REMINDER = 1001
    private const val NOTIFICATION_ID_END_OF_DAY = 1002
    private const val NOTIFICATION_ID_ROUTINE_BASE = 2000

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return

        val reminderChannel = NotificationChannel(
            CHANNEL_DAILY_REMINDER,
            "Günlük Hatırlatma",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Sadece en küçük ilk adımı hatırlatan sakin günlük bildirimler."
        }

        val endOfDayChannel = NotificationChannel(
            CHANNEL_END_OF_DAY,
            "Gün Sonu Kapanışı",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Günü yargısız bir şekilde kapatmak için nazik akşam hatırlatması."
        }

        val routineChannel = NotificationChannel(
            CHANNEL_ROUTINE_REMINDER,
            "Rutin Hatırlatıcıları",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Rutin başlangıç ve takip kontrolü bildirimleri."
        }

        manager.createNotificationChannel(reminderChannel)
        manager.createNotificationChannel(endOfDayChannel)
        manager.createNotificationChannel(routineChannel)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return true
        }
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun showDailyReminder(context: Context) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)

        val notification = NotificationCompat.Builder(context, CHANNEL_DAILY_REMINDER)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Küçük bir adım için alan var")
            .setContentText("Bugün sadece 2 dakikalık en küçük adımla başlamak yeterli olabilir.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(createLaunchPendingIntent(context))
            .build()

        NotificationManagerCompat.from(context)
            .notify(NOTIFICATION_ID_DAILY_REMINDER, notification)
    }

    fun showEndOfDayNotification(context: Context) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)

        val notification = NotificationCompat.Builder(context, CHANNEL_END_OF_DAY)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Günü sakince kapat")
            .setContentText("Bugün yapılanları ve pas geçilenleri yargısızca arşivleyip yarına temiz yer açabilirsin.")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setContentIntent(createLaunchPendingIntent(context))
            .build()

        NotificationManagerCompat.from(context)
            .notify(NOTIFICATION_ID_END_OF_DAY, notification)
    }

    fun showRoutinePrimaryReminder(
        context: Context,
        taskId: Long,
        taskTitle: String
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)

        val notificationId = NOTIFICATION_ID_ROUTINE_BASE + (taskId % 10_000L).toInt()
        val notification = NotificationCompat.Builder(context, CHANNEL_ROUTINE_REMINDER)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Doable")
            .setContentText("Bugün $taskTitle zamanın geldi")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(createLaunchPendingIntent(context))
            .build()

        NotificationManagerCompat.from(context).notify(notificationId, notification)
    }

    fun showRoutineFollowUpReminder(
        context: Context,
        taskId: Long,
        taskTitle: String
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)

        val notificationId = NOTIFICATION_ID_ROUTINE_BASE + 10_000 + (taskId % 10_000L).toInt()
        val completeIntent = Intent(context, RoutineReminderReceiver::class.java).apply {
            action = RoutineReminderScheduler.ACTION_COMPLETE_FROM_NOTIFICATION
            putExtra(RoutineReminderScheduler.EXTRA_TASK_ID, taskId)
            putExtra(RoutineReminderScheduler.EXTRA_NOTIFICATION_ID, notificationId)
        }
        val completePendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId,
            completeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val openPendingIntent = createLaunchPendingIntent(context)
        val builder = NotificationCompat.Builder(context, CHANNEL_ROUTINE_REMINDER)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Doable")
            .setContentText("Bugün $taskTitle yaptın mı?")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openPendingIntent)
            .addAction(0, "Tamamla", completePendingIntent)

        if (openPendingIntent != null) {
            builder.addAction(0, "Uygulamayı Aç", openPendingIntent)
        }

        NotificationManagerCompat.from(context).notify(notificationId, builder.build())
    }

    private fun createLaunchPendingIntent(context: Context): PendingIntent? {
        val launchIntent = context.packageManager
            .getLaunchIntentForPackage(context.packageName)
            ?.apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            } ?: return null

        return PendingIntent.getActivity(
            context,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
