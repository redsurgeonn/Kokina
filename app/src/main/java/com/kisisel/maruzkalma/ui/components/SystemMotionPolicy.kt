package com.kisisel.maruzkalma.ui.components

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import com.kisisel.maruzkalma.domain.mascot.WinterSnowPolicy

/**
 * Sistem Pil Tasarrufu (isPowerSaveMode) veya Android erişilebilirlik "Animasyonları Kaldır"
 * (üç sistem ölçeğinin tamamı 0f olduğunda) aktifse true döner.
 */
fun isSystemMotionRestricted(context: Context): Boolean {
    return runCatching {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (powerManager?.isPowerSaveMode == true) return@runCatching true
        val resolver = context.contentResolver
        val animator = Settings.Global.getFloat(
            resolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        )
        val transition = Settings.Global.getFloat(
            resolver,
            Settings.Global.TRANSITION_ANIMATION_SCALE,
            1f
        )
        val window = Settings.Global.getFloat(
            resolver,
            Settings.Global.WINDOW_ANIMATION_SCALE,
            1f
        )
        WinterSnowPolicy.isAnimationsRemoved(animator, transition, window)
    }.getOrDefault(false)
}
