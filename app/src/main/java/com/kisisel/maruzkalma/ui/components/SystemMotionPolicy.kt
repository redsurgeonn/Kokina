package com.kisisel.maruzkalma.ui.components

import android.content.Context
import android.provider.Settings
import com.kisisel.maruzkalma.domain.mascot.WinterSnowPolicy

/**
 * Yalnızca Android erişilebilirlik "Animasyonları Kaldır" açıkken (üç sistem ölçeğinin
 * tamamı 0f olduğunda) true döner. Pil Tasarrufu (isPowerSaveMode) veya tekil geliştirici
 * ölçeği yanlış pozitif üretip kış karı/yerçekimi efektini kapatmaz.
 */
fun isSystemMotionRestricted(context: Context): Boolean {
    return runCatching {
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
