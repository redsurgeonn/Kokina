package com.kisisel.maruzkalma.ui.components

import android.content.Context
import android.os.PowerManager
import android.provider.Settings

/**
 * Returns true when Android Battery Saver is active or system "Remove animations"
 * (ANIMATOR_DURATION_SCALE == 0f) is enabled.
 */
fun isSystemMotionRestricted(context: Context): Boolean {
    val powerSave = runCatching {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        pm?.isPowerSaveMode == true
    }.getOrDefault(false)

    if (powerSave) return true

    val animationsRemoved = runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        ) == 0f
    }.getOrDefault(false)

    return animationsRemoved
}
