package com.kisisel.maruzkalma.ui.home.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kisisel.maruzkalma.domain.focus.ActiveFocusSession
import com.kisisel.maruzkalma.domain.focus.FocusPhase
import com.kisisel.maruzkalma.ui.components.KokinaIcons
import com.kisisel.maruzkalma.ui.components.KokinaMascot
import com.kisisel.maruzkalma.ui.components.KokinaMood
import com.kisisel.maruzkalma.ui.theme.LocalSemanticColors
import com.kisisel.maruzkalma.ui.theme.LocalTactileColors
import kotlinx.coroutines.delay

sealed interface IslandBanner {
    data class Completed(val text: String) : IslandBanner
    data object HabitGraduated : IslandBanner
    data class Skipped(val showOffDayAction: Boolean) : IslandBanner
    data object OffDayActivated : IslandBanner
}

@Composable
fun KokinaIsland(
    minimizedFocusSession: ActiveFocusSession?,
    banner: IslandBanner?,
    onExpandTimer: () -> Unit,
    onCompleteFromTimer: () -> Unit,
    onEnableOffDayFromSkip: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tactile = LocalTactileColors.current
    val semantic = LocalSemanticColors.current

    // Yalnızca ekranda görünürken UI göstergesini günceller; arka planda sıfır döngü.
    var nowMillis by remember(minimizedFocusSession?.endTimeMillis) {
        mutableLongStateOf(System.currentTimeMillis())
    }
    LaunchedEffect(minimizedFocusSession?.endTimeMillis, minimizedFocusSession?.isPaused) {
        val active = minimizedFocusSession ?: return@LaunchedEffect
        while (!active.isPaused) {
            nowMillis = System.currentTimeMillis()
            if (nowMillis >= active.endTimeMillis) break
            delay(1_000L)
        }
    }

    val isVisible = minimizedFocusSession != null || banner != null

    AnimatedVisibility(
        visible = isVisible,
        enter = fadeIn(
            animationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow)
        ) + expandVertically(
            animationSpec = spring(
                dampingRatio = 0.86f,
                stiffness = Spring.StiffnessMediumLow
            )
        ),
        exit = fadeOut(
            animationSpec = spring(dampingRatio = 1.0f, stiffness = Spring.StiffnessMedium)
        ) + shrinkVertically(
            animationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium)
        ),
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        val shape = RoundedCornerShape(16.dp)
        val accentBorder = when {
            minimizedFocusSession != null -> semantic.amberEdge
            banner is IslandBanner.Completed -> semantic.amberEdge
            banner is IslandBanner.HabitGraduated -> semantic.routinesEdge
            banner is IslandBanner.OffDayActivated -> semantic.offDayEdge
            else -> tactile.cardBorder
        }

        Box(modifier = Modifier.fillMaxWidth().animateContentSize()) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .padding(top = 3.5.dp)
                    .clip(shape)
                    .background(accentBorder)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 3.5.dp)
                    .clip(shape)
                    .background(tactile.cardBackground)
                    .border(1.5.dp, accentBorder, shape)
                    .then(
                        if (minimizedFocusSession != null) {
                            Modifier.clickable(onClick = onExpandTimer)
                        } else {
                            Modifier
                        }
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                when {
                    minimizedFocusSession != null -> {
                        val remainingSec = minimizedFocusSession.remainingSecondsAt(nowMillis)
                        val timeText = formatTimer(remainingSec)
                        val titlePrefix = if (minimizedFocusSession.phase == FocusPhase.BREAK) {
                            "Mola"
                        } else {
                            minimizedFocusSession.taskTitle ?: "Odak"
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            KokinaMascot(
                                mood = KokinaMood.FOCUSED,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "$timeText • $titlePrefix",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = tactile.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(semantic.amberFill)
                                .clickable(onClick = onCompleteFromTimer)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = KokinaIcons.Check,
                                    contentDescription = "Bitir",
                                    tint = semantic.onAmber,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Bitir",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = semantic.onAmber
                                )
                            }
                        }
                    }

                    banner is IslandBanner.Completed -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            KokinaMascot(
                                mood = KokinaMood.PROUD,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = banner.text,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = tactile.onSurface,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    banner is IslandBanner.HabitGraduated -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            KokinaMascot(
                                mood = KokinaMood.PROUD,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Alışkanlık oturdu • Artık tek tıkla tamamlanacak",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = tactile.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    banner is IslandBanner.Skipped -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            KokinaMascot(
                                mood = KokinaMood.EMPATHETIC,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Pas kaydedildi",
                                style = MaterialTheme.typography.labelLarge,
                                color = tactile.onSurfaceVariant
                            )
                        }
                        if (banner.showOffDayAction) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(semantic.offDay)
                                    .border(1.5.dp, semantic.offDayEdge, RoundedCornerShape(10.dp))
                                    .clickable(onClick = onEnableOffDayFromSkip)
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = KokinaIcons.SleepZz,
                                        contentDescription = null,
                                        tint = semantic.onOffDay,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Off-Day",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = semantic.onOffDay
                                    )
                                }
                            }
                        }
                    }

                    banner is IslandBanner.OffDayActivated -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            KokinaMascot(
                                mood = KokinaMood.SLEEPY,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Off-Day aktif • Hafif adımlar",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = tactile.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatTimer(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    return "%02d:%02d".format(safe / 60, safe % 60)
}
