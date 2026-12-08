package com.kisisel.maruzkalma.timer

import android.app.Service
import android.content.Intent
import android.os.IBinder

/**
 * Geriye dönük manifest uyumu için korunan boş servis.
 * v0.8 itibarıyla odak sayacı tamamen AlarmManager + sistem Chronometer ile
 * sıfır arka plan döngüsüyle (FocusAlarmScheduler / FocusAlarmReceiver) çalışır.
 */
class FocusTimerService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        stopSelf()
        return START_NOT_STICKY
    }

    companion object {
        const val EXTRA_COMPLETE_FROM_NOTIFICATION = "extra_complete_from_notification"
    }
}
