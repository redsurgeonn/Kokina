package com.kisisel.maruzkalma.domain.mascot

enum class KokinaMood {
    CALM,
    PROUD,
    FOCUSED,
    SLEEPY,
    NIGHT_TIRED,
    MORNING_FRESH,
    EMPATHETIC,
    ROTTEN
}

object KokinaMoodResolver {

    fun energyPercent(dailyPoints: Int, dailyTarget: Int): Int {
        if (dailyTarget <= 0) return 0
        return ((dailyPoints.coerceAtLeast(0).toLong() * 100L) / dailyTarget.toLong()).toInt()
    }

    /**
     * Deterministik Kokina ifade çözümleyicisi (öncelik sırası):
     * 1. isOffDay == true -> SLEEPY (Off-Day / Uyuyan)
     * 2. Yerel saat 23:00–04:59 -> NIGHT_TIRED (Gece Yorgunu)
     * 3. Enerji >= %80 -> PROUD (Tatmin / Gururlu)
     * 4. Enerji %30–%79 -> FOCUSED (Odaklı / Kendinden Emin)
     * 5. Yerel saat 05:00–11:59 (enerji < %30) -> MORNING_FRESH (Sabah Dinç)
     * 6. Yerel saat 12:00–22:59 (enerji < %30) -> CALM (Gün İçi Nötr)
     */
    fun resolve(
        hourOfDay: Int,
        dailyPoints: Int,
        dailyTarget: Int,
        isOffDay: Boolean
    ): KokinaMood {
        if (isOffDay) return KokinaMood.SLEEPY

        val hour = ((hourOfDay % 24) + 24) % 24
        if (hour >= 23 || hour <= 4) return KokinaMood.NIGHT_TIRED

        val pct = energyPercent(dailyPoints, dailyTarget)
        if (pct >= 80) return KokinaMood.PROUD
        if (pct >= 30) return KokinaMood.FOCUSED

        if (hour in 5..11) return KokinaMood.MORNING_FRESH
        return KokinaMood.CALM
    }
}
