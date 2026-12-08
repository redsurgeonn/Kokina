package com.kisisel.maruzkalma.timer

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.kisisel.maruzkalma.MainActivity
import com.kisisel.maruzkalma.MaruzKalmaApp
import com.kisisel.maruzkalma.data.preferences.UserPreferences
import com.kisisel.maruzkalma.domain.focus.FocusPhase
import com.kisisel.maruzkalma.domain.focus.FocusScheduleCalculator
import com.kisisel.maruzkalma.ui.components.KokinaMascot
import com.kisisel.maruzkalma.ui.components.KokinaMood
import com.kisisel.maruzkalma.ui.components.TactileButton
import com.kisisel.maruzkalma.ui.components.TactileButtonVariant
import com.kisisel.maruzkalma.ui.components.TactileCard
import com.kisisel.maruzkalma.ui.theme.LocalSemanticColors
import com.kisisel.maruzkalma.ui.theme.LocalTactileColors
import com.kisisel.maruzkalma.ui.theme.MaruzKalmaTheme
import kotlinx.coroutines.launch

class FocusCompleteActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )

        val container = (application as MaruzKalmaApp).container
        val prefsRepo = container.preferencesRepository

        setContent {
            val prefs by prefsRepo.preferencesFlow.collectAsStateWithLifecycle(
                initialValue = UserPreferences()
            )
            val session = prefs.activeFocusSession
            var isSilenced by remember { mutableStateOf(false) }

            MaruzKalmaTheme(themeMode = prefs.themeMode) {
                val tactile = LocalTactileColors.current
                val semantic = LocalSemanticColors.current

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(tactile.background)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    TactileCard(
                        modifier = Modifier.fillMaxWidth(),
                        borderColor = semantic.amberEdge,
                        edgeColor = semantic.amberEdge,
                        contentPadding = PaddingValues(24.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            KokinaMascot(
                                mood = KokinaMood.PROUD,
                                modifier = Modifier.size(92.dp)
                            )

                            val heading = when (session?.phase) {
                                FocusPhase.BREAK -> "Mola Bitti"
                                else -> "Odak Tamamlandı"
                            }
                            Text(
                                text = heading,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = tactile.onSurface,
                                textAlign = TextAlign.Center
                            )

                            if (!session?.taskTitle.isNullOrBlank()) {
                                Text(
                                    text = session?.taskTitle.orEmpty(),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = tactile.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }

                            if (!isSilenced) {
                                TactileButton(
                                    onClick = {
                                        FocusAlarmSoundPlayer.stop()
                                        FocusAlarmScheduler.cancelAlarmNotification(this@FocusCompleteActivity)
                                        isSilenced = true
                                    },
                                    variant = TactileButtonVariant.SECONDARY,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Sesi Sustur",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = tactile.onSurface
                                    )
                                }
                            }

                            if (session != null && session.canTransitionToBreak) {
                                TactileButton(
                                    onClick = {
                                        FocusAlarmSoundPlayer.stop()
                                        FocusAlarmScheduler.cancelAlarmNotification(this@FocusCompleteActivity)
                                        lifecycleScope.launch {
                                            val next = FocusScheduleCalculator.advanceToBreak(
                                                session = session,
                                                nowMillis = System.currentTimeMillis()
                                            )
                                            if (next != null) {
                                                prefsRepo.setActiveFocusSession(next)
                                                FocusAlarmScheduler.scheduleAlarm(
                                                    this@FocusCompleteActivity,
                                                    next.endTimeMillis
                                                )
                                                FocusAlarmScheduler.showOngoingNotification(
                                                    this@FocusCompleteActivity,
                                                    next
                                                )
                                            }
                                            finish()
                                        }
                                    },
                                    variant = TactileButtonVariant.ACCENT,
                                    accentFillOverride = semantic.routinesFill,
                                    accentEdgeOverride = semantic.routinesEdge,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Molaya Geç (${session.breakMinutes} dk)",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = semantic.onRoutines
                                    )
                                }
                            }

                            if (session != null && session.canTransitionToNextCycle) {
                                TactileButton(
                                    onClick = {
                                        FocusAlarmSoundPlayer.stop()
                                        FocusAlarmScheduler.cancelAlarmNotification(this@FocusCompleteActivity)
                                        lifecycleScope.launch {
                                            val next = FocusScheduleCalculator.advanceToNextCycle(
                                                session = session,
                                                nowMillis = System.currentTimeMillis()
                                            )
                                            if (next != null) {
                                                prefsRepo.setActiveFocusSession(next)
                                                FocusAlarmScheduler.scheduleAlarm(
                                                    this@FocusCompleteActivity,
                                                    next.endTimeMillis
                                                )
                                                FocusAlarmScheduler.showOngoingNotification(
                                                    this@FocusCompleteActivity,
                                                    next
                                                )
                                            }
                                            finish()
                                        }
                                    },
                                    variant = TactileButtonVariant.ACCENT,
                                    accentFillOverride = semantic.amberFill,
                                    accentEdgeOverride = semantic.amberEdge,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Sonraki Odak (${session.currentCycle + 1}/${session.totalCycles})",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = semantic.onAmber
                                    )
                                }
                            }

                            if (session?.taskId != null) {
                                TactileButton(
                                    onClick = {
                                        FocusAlarmSoundPlayer.stop()
                                        FocusAlarmScheduler.cancelAlarmNotification(this@FocusCompleteActivity)
                                        FocusAlarmScheduler.cancelAlarm(this@FocusCompleteActivity)
                                        lifecycleScope.launch {
                                            prefsRepo.setActiveFocusSession(null)
                                            val mainIntent = Intent(
                                                this@FocusCompleteActivity,
                                                MainActivity::class.java
                                            ).apply {
                                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                                                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                                                putExtra(EXTRA_COMPLETE_TASK_ID, session.taskId)
                                                putExtra(
                                                    EXTRA_COMPLETE_PRE_SCORE,
                                                    session.preTensionScore ?: 5
                                                )
                                                putExtra(
                                                    EXTRA_COMPLETE_MINUTES,
                                                    session.focusMinutes
                                                )
                                            }
                                            startActivity(mainIntent)
                                            finish()
                                        }
                                    },
                                    variant = TactileButtonVariant.ACCENT,
                                    accentFillOverride = semantic.amberFill,
                                    accentEdgeOverride = semantic.amberEdge,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Görevi Tamamla",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = semantic.onAmber
                                    )
                                }
                            }

                            TactileButton(
                                onClick = {
                                    FocusAlarmSoundPlayer.stop()
                                    FocusAlarmScheduler.cancelAlarmNotification(this@FocusCompleteActivity)
                                    FocusAlarmScheduler.cancelAlarm(this@FocusCompleteActivity)
                                    lifecycleScope.launch {
                                        prefsRepo.setActiveFocusSession(null)
                                        finish()
                                    }
                                },
                                variant = TactileButtonVariant.GHOST,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Kapat",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = tactile.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        FocusAlarmSoundPlayer.stop()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_COMPLETE_TASK_ID = "extra_focus_complete_task_id"
        const val EXTRA_COMPLETE_PRE_SCORE = "extra_focus_complete_pre_score"
        const val EXTRA_COMPLETE_MINUTES = "extra_focus_complete_minutes"
    }
}
