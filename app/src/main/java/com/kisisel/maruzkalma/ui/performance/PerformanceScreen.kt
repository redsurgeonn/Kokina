package com.kisisel.maruzkalma.ui.performance

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.kisisel.maruzkalma.ui.components.KokinaIcons
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kisisel.maruzkalma.domain.score.DailyPerformanceRow
import com.kisisel.maruzkalma.domain.score.PerformancePeriod
import com.kisisel.maruzkalma.ui.components.KokinaMascot
import com.kisisel.maruzkalma.ui.components.KokinaMood
import com.kisisel.maruzkalma.ui.components.TactileButton
import com.kisisel.maruzkalma.ui.components.TactileButtonVariant
import com.kisisel.maruzkalma.ui.components.TactileCard
import com.kisisel.maruzkalma.ui.components.TactileSegmentedControl
import com.kisisel.maruzkalma.ui.theme.LocalSemanticColors
import com.kisisel.maruzkalma.ui.theme.LocalTactileColors
import java.util.Locale
import kotlin.math.max

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PerformanceScreen(
    viewModel: PerformanceViewModel,
    onNavigateBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val tactile = LocalTactileColors.current
    val semantic = LocalSemanticColors.current

    Scaffold(
        containerColor = tactile.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Performans",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = tactile.onSurface
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Geri",
                            tint = tactile.onSurface
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = tactile.background
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "period_selector") {
                TactileSegmentedControl(
                    options = PerformancePeriod.entries,
                    selected = state.selectedPeriod,
                    onSelect = viewModel::selectPeriod,
                    labelProvider = { it.labelTr },
                    activeFillProvider = { semantic.amberFill },
                    activeEdgeProvider = { semantic.amberEdge },
                    onActiveProvider = { semantic.onAmber }
                )
            }

            item(key = "period_summary") {
                val summary = state.summary
                val progress = if (summary.periodTarget > 0) {
                    (summary.totalScore.toFloat() / summary.periodTarget.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }

                TactileCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${summary.period.labelTr} Toplam Puan",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = tactile.onSurfaceVariant
                                )
                                Text(
                                    text = "${summary.totalScore}",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = semantic.amberFill
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = "Hedef: ${summary.periodTarget}",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = tactile.onSurfaceVariant
                                    )
                                    Text(
                                        text = "Günlük Ort. ${formatDecimal(summary.dailyAverageScore)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = tactile.onSurface
                                    )
                                }
                                KokinaMascot(
                                    mood = if (progress >= 1f) KokinaMood.PROUD else KokinaMood.CALM,
                                    modifier = Modifier.size(36.dp)
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(tactile.surfaceVariant)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(progress)
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(semantic.amberFill)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Tamamlanan Adım: ${summary.completedCount}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = tactile.onSurface
                            )
                            val expectationText = if (
                                summary.avgPreTension != null && summary.avgPostDifficulty != null
                            ) {
                                "Ort. Önce: ${formatDecimal(summary.avgPreTension)} → Sonra: ${formatDecimal(summary.avgPostDifficulty)}"
                            } else {
                                "Henüz puan verisi yok"
                            }
                            Text(
                                text = expectationText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = tactile.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item(key = "weekly_chart_and_table") {
                TactileCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Haftalık Grafik (${state.weekRangeLabel})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = tactile.onSurface
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = viewModel::previousWeek) {
                                    Icon(
                                        imageVector = Icons.Outlined.ChevronLeft,
                                        contentDescription = "Önceki hafta",
                                        tint = tactile.onSurface
                                    )
                                }
                                IconButton(
                                    onClick = viewModel::nextWeek,
                                    enabled = state.weekOffset < 0
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ChevronRight,
                                        contentDescription = "Sonraki hafta",
                                        tint = if (state.weekOffset < 0) {
                                            tactile.onSurface
                                        } else {
                                            tactile.onSurfaceVariant.copy(alpha = 0.35f)
                                        }
                                    )
                                }
                            }
                        }

                        WeeklyBarChart(
                            rows = state.weeklyRows,
                            dailyTarget = state.dailyTarget
                        )

                        HorizontalDivider(color = tactile.cardBorder)

                        WeeklyTableHeader()
                        state.weeklyRows.forEach { row ->
                            WeeklyTableRow(row = row)
                        }
                    }
                }
            }

            item(key = "daily_target_card") {
                TactileCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Günlük Puan Hedefi",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = tactile.onSurface
                            )
                            Text(
                                text = "${state.dailyTarget} puan / gün (50–400)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = tactile.onSurfaceVariant
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TactileButton(
                                onClick = { viewModel.adjustDailyTarget(-25) },
                                enabled = state.dailyTarget > 50,
                                variant = TactileButtonVariant.SECONDARY,
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Remove,
                                    contentDescription = "Azalt",
                                    tint = tactile.onSurface,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            TactileButton(
                                onClick = { viewModel.adjustDailyTarget(25) },
                                enabled = state.dailyTarget < 1000,
                                variant = TactileButtonVariant.ACCENT,
                                accentFillOverride = semantic.amberFill,
                                accentEdgeOverride = semantic.amberEdge,
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Add,
                                    contentDescription = "Artır",
                                    tint = semantic.onAmber,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeeklyBarChart(
    rows: List<DailyPerformanceRow>,
    dailyTarget: Int
) {
    val tactile = LocalTactileColors.current
    val semantic = LocalSemanticColors.current
    val maxVal = max(dailyTarget, rows.maxOfOrNull { it.totalScore } ?: 0).coerceAtLeast(100)

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(130.dp)
        ) {
            val count = rows.size.coerceAtLeast(1)
            val slotWidth = size.width / count
            val barWidth = (slotWidth * 0.48f).coerceAtMost(28.dp.toPx())

            val targetY = size.height * (1f - (dailyTarget.toFloat() / maxVal.toFloat()))
            drawLine(
                color = tactile.onSurfaceVariant.copy(alpha = 0.6f),
                start = Offset(0f, targetY),
                end = Offset(size.width, targetY),
                strokeWidth = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
            )

            rows.forEachIndexed { idx, row ->
                val ratio = (row.totalScore.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
                val barHeight = (size.height * ratio).coerceAtLeast(if (row.totalScore > 0) 6.dp.toPx() else 2.dp.toPx())
                val left = idx * slotWidth + (slotWidth - barWidth) / 2f
                val top = size.height - barHeight
                val barColor = when {
                    row.totalScore == 0 -> tactile.surfaceVariant
                    row.targetMet -> semantic.amberFill
                    else -> semantic.amberFill.copy(alpha = 0.6f)
                }

                drawRoundRect(
                    color = barColor,
                    topLeft = Offset(left, top),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth()) {
            rows.forEach { row ->
                Text(
                    text = row.dayShortTr,
                    style = MaterialTheme.typography.labelMedium,
                    color = tactile.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun WeeklyTableHeader() {
    val tactile = LocalTactileColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Gün", style = MaterialTheme.typography.labelMedium, color = tactile.onSurfaceVariant, modifier = Modifier.weight(0.9f))
        Text("Adım", style = MaterialTheme.typography.labelMedium, color = tactile.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.weight(0.8f))
        Text("Önce→Sonra", style = MaterialTheme.typography.labelMedium, color = tactile.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.weight(1.4f))
        Text("Puan", style = MaterialTheme.typography.labelMedium, color = tactile.onSurfaceVariant, textAlign = TextAlign.End, modifier = Modifier.weight(0.9f))
        Spacer(modifier = Modifier.width(6.dp))
        Text("Hedef", style = MaterialTheme.typography.labelMedium, color = tactile.onSurfaceVariant, textAlign = TextAlign.End, modifier = Modifier.weight(0.9f))
    }
}

@Composable
private fun WeeklyTableRow(row: DailyPerformanceRow) {
    val tactile = LocalTactileColors.current
    val semantic = LocalSemanticColors.current
    val prePost = if (row.avgPre != null && row.avgPost != null) {
        "${formatDecimal(row.avgPre)}→${formatDecimal(row.avgPost)}"
    } else {
        "-"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(row.dayShortTr, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = tactile.onSurface, modifier = Modifier.weight(0.9f))
        Text("${row.completedCount}", style = MaterialTheme.typography.bodyMedium, color = tactile.onSurface, textAlign = TextAlign.Center, modifier = Modifier.weight(0.8f))
        Text(prePost, style = MaterialTheme.typography.bodyMedium, color = tactile.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.weight(1.4f))
        Text("${row.totalScore}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = tactile.onSurface, textAlign = TextAlign.End, modifier = Modifier.weight(0.9f))
        Spacer(modifier = Modifier.width(6.dp))
        Box(
            modifier = Modifier.weight(0.9f),
            contentAlignment = Alignment.CenterEnd
        ) {
            if (row.targetMet) {
                Icon(
                    imageVector = KokinaIcons.Check,
                    contentDescription = "Hedef tamamlandı",
                    tint = semantic.routinesFill,
                    modifier = Modifier.size(16.dp)
                )
            } else {
                Text(
                    text = "${row.targetPercent}%",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = tactile.onSurfaceVariant,
                    textAlign = TextAlign.End
                )
            }
        }
    }
}

private fun formatDecimal(value: Double): String {
    return String.format(Locale.US, "%.1f", value)
}
