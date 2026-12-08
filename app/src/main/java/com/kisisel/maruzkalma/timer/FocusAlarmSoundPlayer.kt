package com.kisisel.maruzkalma.timer

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

object FocusAlarmSoundPlayer {
    @Volatile
    private var mediaPlayer: MediaPlayer? = null

    @Volatile
    private var vibrator: Vibrator? = null

    fun start(
        context: Context,
        customSoundUri: String?,
        vibrationEnabled: Boolean
    ) {
        stop()
        val appContext = context.applicationContext

        val targetUri: Uri? = customSoundUri
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { Uri.parse(it) }.getOrNull() }
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        if (targetUri != null) {
            playUriWithFallback(appContext, targetUri)
        }

        if (vibrationEnabled) {
            startVibration(appContext)
        }
    }

    fun stop() {
        runCatching {
            mediaPlayer?.apply {
                if (isPlaying) stop()
                reset()
                release()
            }
        }
        mediaPlayer = null

        runCatching { vibrator?.cancel() }
        vibrator = null
    }

    private fun playUriWithFallback(context: Context, uri: Uri) {
        val started = tryPlayUri(context, uri)
        if (!started) {
            val fallback = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: return
            if (fallback != uri) {
                tryPlayUri(context, fallback)
            }
        }
    }

    private fun tryPlayUri(context: Context, uri: Uri): Boolean {
        return runCatching {
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(context, uri)
                isLooping = true
                prepare()
                start()
            }
            mediaPlayer = player
            true
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    private fun startVibration(context: Context) {
        runCatching {
            val v = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                manager?.defaultVibrator
            } else {
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return

            vibrator = v
            val pattern = longArrayOf(0L, 450L, 350L, 450L, 700L)
            v.vibrate(VibrationEffect.createWaveform(pattern, 0))
        }
    }
}
