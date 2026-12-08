package com.kisisel.maruzkalma.timer

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.kisisel.maruzkalma.MaruzKalmaApp
import com.kisisel.maruzkalma.R
import com.kisisel.maruzkalma.domain.focus.FocusPhase
import com.kisisel.maruzkalma.worker.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class FocusAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as MaruzKalmaApp
                val prefsRepo = app.container.preferencesRepository

                when (action) {
                    FocusAlarmScheduler.ACTION_STOP_FOCUS_FROM_NOTIFICATION -> {
                        FocusAlarmScheduler.cancelAlarm(context)
                        FocusAlarmScheduler.cancelOngoingNotification(context)
                        FocusAlarmSoundPlayer.stop()
                        prefsRepo.setActiveFocusSession(null)
                    }

                    FocusAlarmScheduler.ACTION_SILENCE_ALARM -> {
                        FocusAlarmSoundPlayer.stop()
                        FocusAlarmScheduler.cancelAlarmNotification(context)
                    }

                    FocusAlarmScheduler.ACTION_FOCUS_ALARM_FIRED -> {
                        FocusAlarmScheduler.cancelOngoingNotification(context)
                        val prefs = prefsRepo.getPreferencesOnce()
                        val session = prefs.activeFocusSession ?: return@launch

                        FocusAlarmSoundPlayer.start(
                            context = context,
                            customSoundUri = prefs.focusPreferences.customSoundUri,
                            vibrationEnabled = prefs.focusPreferences.vibrationEnabled
                        )

                        val fullScreenIntent = Intent(context, FocusCompleteActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP
                        }
                        val fullScreenPendingIntent = PendingIntent.getActivity(
                            context,
                            50_010,
                            fullScreenIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )

                        val silenceIntent = Intent(context, FocusAlarmReceiver::class.java).apply {
                            this.action = FocusAlarmScheduler.ACTION_SILENCE_ALARM
                        }
                        val silencePendingIntent = PendingIntent.getBroadcast(
                            context,
                            50_011,
                            silenceIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )

                        val title = if (session.phase == FocusPhase.BREAK) {
                            "Mola bitti"
                        } else {
                            "Odak tamamlandı"
                        }
                        val text = session.taskTitle ?: "Kokina odak oturumun tamamlandı."

                        if (NotificationHelper.hasNotificationPermission(context)) {
                            FocusAlarmScheduler.ensureChannels(context)
                            val notification = NotificationCompat.Builder(
                                context,
                                FocusAlarmScheduler.CHANNEL_ALARM_ID
                            )
                                .setSmallIcon(R.drawable.ic_notification)
                                .setContentTitle(title)
                                .setContentText(text)
                                .setPriority(NotificationCompat.PRIORITY_MAX)
                                .setCategory(NotificationCompat.CATEGORY_ALARM)
                                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                                .setAutoCancel(true)
                                .setFullScreenIntent(fullScreenPendingIntent, true)
                                .setContentIntent(fullScreenPendingIntent)
                                .addAction(0, "Sesi Sustur", silencePendingIntent)
                                .build()

                            NotificationManagerCompat.from(context)
                                .notify(FocusAlarmScheduler.NOTIFICATION_ID_ALARM, notification)
                        }

                        // Uygulama ön plandaysa veya sistem izin veriyorsa doğrudan bitiş ekranını aç.
                        runCatching { context.startActivity(fullScreenIntent) }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
