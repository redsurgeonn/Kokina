package com.kisisel.maruzkalma.domain.focus

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
enum class FocusPhase {
    FOCUS,
    BREAK
}

@Serializable
data class FocusPreferences(
    val defaultFocusMinutes: Int = 25,
    val defaultBreakMinutes: Int = 5,
    val defaultCycles: Int = 1,
    val vibrationEnabled: Boolean = true,
    val customSoundUri: String? = null,
    val customSoundLabel: String? = null
)

@Serializable
data class ActiveFocusSession(
    val taskId: Long? = null,
    val taskTitle: String? = null,
    val smallestFirstStep: String? = null,
    val preTensionScore: Int? = null,
    val focusMinutes: Int = 25,
    val breakMinutes: Int = 0,
    val totalCycles: Int = 1,
    val currentCycle: Int = 1,
    val phase: FocusPhase = FocusPhase.FOCUS,
    val endTimeMillis: Long = 0L,
    val isPaused: Boolean = false,
    val pausedRemainingSeconds: Int = 0,
    val isMinimized: Boolean = false
) {
    fun remainingSecondsAt(nowMillis: Long): Int {
        if (isPaused) return pausedRemainingSeconds.coerceAtLeast(0)
        return ((endTimeMillis - nowMillis) / 1_000L).toInt().coerceAtLeast(0)
    }

    val canTransitionToBreak: Boolean
        get() = phase == FocusPhase.FOCUS && breakMinutes > 0

    val canTransitionToNextCycle: Boolean
        get() = phase == FocusPhase.BREAK && currentCycle < totalCycles
}

object FocusScheduleCalculator {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun startSession(
        nowMillis: Long,
        focusMinutes: Int,
        breakMinutes: Int = 0,
        totalCycles: Int = 1,
        taskId: Long? = null,
        taskTitle: String? = null,
        smallestFirstStep: String? = null,
        preTensionScore: Int? = null
    ): ActiveFocusSession {
        val safeFocus = focusMinutes.coerceIn(1, 240)
        val safeBreak = breakMinutes.coerceIn(0, 60)
        val safeCycles = totalCycles.coerceIn(1, 12)
        return ActiveFocusSession(
            taskId = taskId,
            taskTitle = taskTitle,
            smallestFirstStep = smallestFirstStep,
            preTensionScore = preTensionScore?.coerceIn(1, 10),
            focusMinutes = safeFocus,
            breakMinutes = safeBreak,
            totalCycles = safeCycles,
            currentCycle = 1,
            phase = FocusPhase.FOCUS,
            endTimeMillis = nowMillis + safeFocus * 60_000L,
            isPaused = false,
            pausedRemainingSeconds = safeFocus * 60,
            isMinimized = false
        )
    }

    fun pause(session: ActiveFocusSession, nowMillis: Long): ActiveFocusSession {
        if (session.isPaused) return session
        val remaining = session.remainingSecondsAt(nowMillis)
        return session.copy(
            isPaused = true,
            pausedRemainingSeconds = remaining
        )
    }

    fun resume(session: ActiveFocusSession, nowMillis: Long): ActiveFocusSession {
        if (!session.isPaused) return session
        val remaining = session.pausedRemainingSeconds.coerceAtLeast(1)
        return session.copy(
            isPaused = false,
            endTimeMillis = nowMillis + remaining * 1_000L
        )
    }

    fun advanceToBreak(session: ActiveFocusSession, nowMillis: Long): ActiveFocusSession? {
        if (session.phase != FocusPhase.FOCUS || session.breakMinutes <= 0) return null
        val breakSecs = session.breakMinutes * 60
        return session.copy(
            phase = FocusPhase.BREAK,
            endTimeMillis = nowMillis + breakSecs * 1_000L,
            isPaused = false,
            pausedRemainingSeconds = breakSecs,
            isMinimized = false
        )
    }

    fun advanceToNextCycle(session: ActiveFocusSession, nowMillis: Long): ActiveFocusSession? {
        if (session.phase != FocusPhase.BREAK || session.currentCycle >= session.totalCycles) {
            return null
        }
        val focusSecs = session.focusMinutes * 60
        return session.copy(
            phase = FocusPhase.FOCUS,
            currentCycle = session.currentCycle + 1,
            endTimeMillis = nowMillis + focusSecs * 1_000L,
            isPaused = false,
            pausedRemainingSeconds = focusSecs,
            isMinimized = false
        )
    }

    fun encodePrefs(prefs: FocusPreferences): String = json.encodeToString(prefs)

    fun decodePrefs(rawJson: String?): FocusPreferences {
        if (rawJson.isNullOrBlank()) return FocusPreferences()
        return runCatching { json.decodeFromString<FocusPreferences>(rawJson) }
            .getOrDefault(FocusPreferences())
    }

    fun encodeSession(session: ActiveFocusSession?): String {
        if (session == null) return ""
        return json.encodeToString(session)
    }

    fun decodeSession(rawJson: String?): ActiveFocusSession? {
        if (rawJson.isNullOrBlank()) return null
        return runCatching { json.decodeFromString<ActiveFocusSession>(rawJson) }.getOrNull()
    }
}
