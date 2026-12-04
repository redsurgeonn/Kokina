package com.kisisel.maruzkalma.timer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.kisisel.maruzkalma.MainActivity
import com.kisisel.maruzkalma.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class FocusTimerService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var tickerJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val taskId = intent.getLongExtra(EXTRA_TASK_ID, -1L)
                val taskTitle = intent.getStringExtra(EXTRA_TASK_TITLE).orEmpty()
                val firstStep = intent.getStringExtra(EXTRA_FIRST_STEP)
                val preTension = intent.getIntExtra(EXTRA_PRE_TENSION, 5)
                val minutes = intent.getIntExtra(EXTRA_DURATION_MINUTES, 2)

                if (taskId > 0L && taskTitle.isNotBlank()) {
                    FocusTimerStateHolder.start(
                        taskId = taskId,
                        taskTitle = taskTitle,
                        smallestFirstStep = firstStep,
                        preTensionScore = preTension,
                        durationMinutes = minutes
                    )
                    ensureChannel()
                    promoteToForeground(buildNotification())
                    startTicker()
                }
            }
            ACTION_TOGGLE_PAUSE -> {
                FocusTimerStateHolder.togglePause()
                updateNotification()
            }
            ACTION_STOP -> {
                stopTimerAndService()
            }
        }
        return START_NOT_STICKY
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = serviceScope.launch {
            while (true) {
                delay(1_000L)
                val current = FocusTimerStateHolder.state.value ?: break
                if (!current.isPaused && current.remainingSeconds > 0) {
                    FocusTimerStateHolder.tickSecond()
                    val updated = FocusTimerStateHolder.state.value
                    if (updated != null && updated.remainingSeconds == 0) {
                        updateNotification()
                    }
                }
            }
        }
    }

    private fun promoteToForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        manager.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val state = FocusTimerStateHolder.state.value
        val title = state?.taskTitle ?: "Odak Sayacı"
        val remaining = state?.remainingSeconds ?: 0
        val isPaused = state?.isPaused ?: false
        val endTimeMillis = state?.endTimeMillis ?: System.currentTimeMillis()

        val statusText = when {
            remaining <= 0 -> "Süre doldu · Tamamlayabilir veya durdurabilirsin"
            isPaused -> "Duraklatıldı (${formatSeconds(remaining)})"
            else -> "Sadece Başla (${state?.durationMinutes ?: 2} dk)"
        }

        val openIntent = Intent(this, MainActivity::class.java).apply {
            this.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            this,
            200,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val completeIntent = Intent(this, MainActivity::class.java).apply {
            this.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_COMPLETE_FROM_NOTIFICATION, true)
        }
        val completePendingIntent = PendingIntent.getActivity(
            this,
            201,
            completeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, FocusTimerService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            202,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPendingIntent)
            .setUsesChronometer(!isPaused && remaining > 0)
            .setChronometerCountDown(true)
            .setWhen(endTimeMillis)
            .addAction(0, "Tamamla", completePendingIntent)
            .addAction(0, "Durdur", stopPendingIntent)

        // Android 16 / HyperOS 3 Promoted Ongoing (desteklenen core sürümünde etkinleşir)
        applyPromotedOngoingIfSupported(builder, formatSeconds(remaining))

        return builder.build()
    }

    private fun applyPromotedOngoingIfSupported(
        builder: NotificationCompat.Builder,
        shortText: String
    ) {
        runCatching {
            builder.javaClass
                .getMethod("setRequestPromotedOngoing", Boolean::class.javaPrimitiveType)
                .invoke(builder, true)
            builder.javaClass
                .getMethod("setShortCriticalText", CharSequence::class.java)
                .invoke(builder, shortText)
        }
    }

    private fun ensureChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Odak Sayacı",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Sadece Başla geri sayım sayacı bildirimi."
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun stopTimerAndService() {
        tickerJob?.cancel()
        FocusTimerStateHolder.clear()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        tickerJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "focus_timer_channel"
        private const val NOTIFICATION_ID = 2001

        const val ACTION_START = "com.kisisel.maruzkalma.timer.ACTION_START"
        const val ACTION_TOGGLE_PAUSE = "com.kisisel.maruzkalma.timer.ACTION_TOGGLE_PAUSE"
        const val ACTION_STOP = "com.kisisel.maruzkalma.timer.ACTION_STOP"

        const val EXTRA_TASK_ID = "extra_task_id"
        const val EXTRA_TASK_TITLE = "extra_task_title"
        const val EXTRA_FIRST_STEP = "extra_first_step"
        const val EXTRA_PRE_TENSION = "extra_pre_tension"
        const val EXTRA_DURATION_MINUTES = "extra_duration_minutes"
        const val EXTRA_COMPLETE_FROM_NOTIFICATION = "extra_complete_from_notification"

        fun start(
            context: Context,
            taskId: Long,
            taskTitle: String,
            smallestFirstStep: String?,
            preTensionScore: Int,
            durationMinutes: Int
        ) {
            val intent = Intent(context, FocusTimerService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TASK_ID, taskId)
                putExtra(EXTRA_TASK_TITLE, taskTitle)
                putExtra(EXTRA_FIRST_STEP, smallestFirstStep)
                putExtra(EXTRA_PRE_TENSION, preTensionScore)
                putExtra(EXTRA_DURATION_MINUTES, durationMinutes)
            }
            ContextCompat.startForegroundService(context.applicationContext, intent)
        }

        fun togglePause(context: Context) {
            val intent = Intent(context, FocusTimerService::class.java).apply {
                action = ACTION_TOGGLE_PAUSE
            }
            context.applicationContext.startService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, FocusTimerService::class.java).apply {
                action = ACTION_STOP
            }
            context.applicationContext.startService(intent)
        }
    }
}

private fun formatSeconds(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    return "%02d:%02d".format(safe / 60, safe % 60)
}
