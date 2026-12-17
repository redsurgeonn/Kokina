package com.kisisel.maruzkalma.domain.mascot

import java.time.Instant
import java.time.OffsetDateTime

enum class KokinaMood {
    CALM,
    PROUD,
    FOCUSED,
    SLEEPY,
    SLEEPING,
    NIGHT_TIRED,
    MORNING_FRESH,
    EMPATHETIC,
    ROTTEN
}

object KokinaMoodResolver {

    const val NIGHT_SLEEP_INACTIVITY_MS: Long = 2L * 60L * 60L * 1000L

    fun energyPercent(dailyPoints: Int, dailyTarget: Int): Int {
        if (dailyTarget <= 0) return 0
        return ((dailyPoints.coerceAtLeast(0).toLong() * 100L) / dailyTarget.toLong()).toInt()
    }

    fun parseIsoTimestampMillis(raw: String?): Long? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        return runCatching {
            OffsetDateTime.parse(trimmed).toInstant().toEpochMilli()
        }.getOrElse {
            runCatching { Instant.parse(trimmed).toEpochMilli() }.getOrNull()
        }
    }

    fun isFocusActiveAt(
        focusEndsAtIso: String?,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        val endsAt = parseIsoTimestampMillis(focusEndsAtIso) ?: return false
        return endsAt > nowMillis
    }

    fun isInactiveForAtLeast(
        lastActiveAtIso: String?,
        nowMillis: Long = System.currentTimeMillis(),
        thresholdMillis: Long = NIGHT_SLEEP_INACTIVITY_MS
    ): Boolean {
        val lastActive = parseIsoTimestampMillis(lastActiveAtIso) ?: return false
        return (nowMillis - lastActive) >= thresholdMillis
    }

    /**
     * Deterministik Kokina ifade çözümleyicisi (öncelik sırası):
     * 1. isOffDay == true -> SLEEPY (Off-Day / Huzurlu kapalı gözler)
     * 2. Aktif Odak Sayacı (isFocusActive || focusEndsAtIso > nowMillis) -> FOCUSED
     * 3. Yerel saat 23:00–04:59 ve >= 2 saat hareketsizlik -> SLEEPING (Uyuyor)
     * 4. Yerel saat 23:00–04:59 ve son 2 saatte aktivite -> NIGHT_TIRED (Gece Yorgunu)
     * 5. Enerji >= %80 -> PROUD (Tatmin / Gururlu)
     * 6. Enerji %30–%79 -> FOCUSED (Odaklı / Kendinden Emin)
     * 7. Yerel saat 05:00–11:59 -> MORNING_FRESH, diğer saatler -> CALM
     */
    fun resolve(
        hourOfDay: Int,
        dailyPoints: Int,
        dailyTarget: Int,
        isOffDay: Boolean,
        isFocusActive: Boolean = false,
        lastActiveAtIso: String? = null,
        focusEndsAtIso: String? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): KokinaMood {
        if (isOffDay) return KokinaMood.SLEEPY
        if (isFocusActive || isFocusActiveAt(focusEndsAtIso, nowMillis)) return KokinaMood.FOCUSED

        val hour = ((hourOfDay % 24) + 24) % 24
        if (hour >= 23 || hour <= 4) {
            return if (isInactiveForAtLeast(lastActiveAtIso, nowMillis, NIGHT_SLEEP_INACTIVITY_MS)) {
                KokinaMood.SLEEPING
            } else {
                KokinaMood.NIGHT_TIRED
            }
        }

        val pct = energyPercent(dailyPoints, dailyTarget)
        if (pct >= 80) return KokinaMood.PROUD
        if (pct >= 30) return KokinaMood.FOCUSED

        if (hour in 5..11) return KokinaMood.MORNING_FRESH
        return KokinaMood.CALM
    }
}
