package com.kisisel.maruzkalma.timer

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class RunningFocusTimer(
    val taskId: Long,
    val taskTitle: String,
    val smallestFirstStep: String?,
    val preTensionScore: Int,
    val durationMinutes: Int,
    val remainingSeconds: Int,
    val endTimeMillis: Long,
    val isPaused: Boolean = false,
    val isMinimized: Boolean = false
)

object FocusTimerStateHolder {
    private val _state = MutableStateFlow<RunningFocusTimer?>(null)
    val state: StateFlow<RunningFocusTimer?> = _state.asStateFlow()

    fun start(
        taskId: Long,
        taskTitle: String,
        smallestFirstStep: String?,
        preTensionScore: Int,
        durationMinutes: Int
    ) {
        val totalSeconds = (durationMinutes * 60).coerceAtLeast(1)
        _state.value = RunningFocusTimer(
            taskId = taskId,
            taskTitle = taskTitle,
            smallestFirstStep = smallestFirstStep,
            preTensionScore = preTensionScore,
            durationMinutes = durationMinutes,
            remainingSeconds = totalSeconds,
            endTimeMillis = System.currentTimeMillis() + (totalSeconds * 1000L),
            isPaused = false,
            isMinimized = false
        )
    }

    fun tickSecond() {
        _state.update { current ->
            if (current == null || current.isPaused || current.remainingSeconds <= 0) {
                current
            } else {
                val next = (current.remainingSeconds - 1).coerceAtLeast(0)
                current.copy(remainingSeconds = next)
            }
        }
    }

    fun togglePause() {
        _state.update { current ->
            if (current == null) return@update null
            val nextPaused = !current.isPaused
            val nextEnd = if (!nextPaused) {
                System.currentTimeMillis() + (current.remainingSeconds * 1000L)
            } else {
                current.endTimeMillis
            }
            current.copy(isPaused = nextPaused, endTimeMillis = nextEnd)
        }
    }

    fun setMinimized(minimized: Boolean) {
        _state.update { current ->
            current?.copy(isMinimized = minimized)
        }
    }

    fun clear() {
        _state.value = null
    }
}
