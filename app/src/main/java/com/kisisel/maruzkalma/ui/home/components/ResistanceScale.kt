package com.kisisel.maruzkalma.ui.home.components

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kisisel.maruzkalma.ui.theme.LocalTactileColors
import com.kisisel.maruzkalma.ui.theme.ResistanceHighColor
import com.kisisel.maruzkalma.ui.theme.ResistanceLowColor
import com.kisisel.maruzkalma.ui.theme.ResistanceMediumColor
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil

fun resistanceColorFor(score: Int): Color {
    return when (score.coerceIn(1, 10)) {
        in 1..3 -> ResistanceLowColor
        in 4..6 -> ResistanceMediumColor
        else -> ResistanceHighColor
    }
}

fun resistanceLevelLabel(score: Int): String {
    return when (score.coerceIn(1, 10)) {
        in 1..3 -> "Hafif"
        in 4..6 -> "Orta"
        else -> "Yüksek Direnç"
    }
}

@Composable
fun CircularResistanceBadge(
    score: Int,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp
) {
    val bounded = score.coerceIn(1, 10)
    val tactile = LocalTactileColors.current
    val view = LocalView.current
    val activeColor = resistanceColorFor(bounded)
    val inactiveColor = tactile.cardBorder

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val strokePx = 4.dp.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(this.size.width - strokePx, this.size.height - strokePx)
            val topLeft = Offset(inset, inset)
            val sweep = 24f
            val step = 36f

            for (i in 0 until 10) {
                val startAngle = -90f + (i * step) + 6f
                drawArc(
                    color = if (i < bounded) activeColor else inactiveColor,
                    startAngle = startAngle,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }
        }

        Text(
            text = bounded.toString(),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = activeColor
        )
    }
}

@Composable
fun CircularResistanceDial(
    score: Int,
    onScoreChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = "Başlangıç direnç / erteleme puanı"
) {
    val bounded = score.coerceIn(1, 10)
    val tactile = LocalTactileColors.current
    val view = LocalView.current
    val activeColor = resistanceColorFor(bounded)
    val inactiveColor = tactile.cardBorder

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = tactile.onSurface
            )
        }

        Box(
            modifier = Modifier
                .size(168.dp)
                .pointerInput(bounded) {
                    detectTapGestures { offset ->
                        val next = offsetToScore(offset, size.width.toFloat(), size.height.toFloat())
                        if (next != bounded) {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onScoreChange(next)
                        }
                    }
                }
                .pointerInput(bounded) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        val next = offsetToScore(
                            change.position,
                            size.width.toFloat(),
                            size.height.toFloat()
                        )
                        if (next != bounded) {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onScoreChange(next)
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val strokePx = 12.dp.toPx()
                val inset = strokePx / 2f + 4.dp.toPx()
                val arcSize = Size(
                    this.size.width - (inset * 2f),
                    this.size.height - (inset * 2f)
                )
                val topLeft = Offset(inset, inset)
                val sweep = 24f
                val step = 36f

                for (i in 0 until 10) {
                    val startAngle = -90f + (i * step) + 6f
                    drawArc(
                        color = if (i < bounded) activeColor else inactiveColor,
                        startAngle = startAngle,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "$bounded",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = activeColor
                )
                Text(
                    text = resistanceLevelLabel(bounded),
                    style = MaterialTheme.typography.labelMedium,
                    color = tactile.onSurfaceVariant
                )
            }
        }
    }
}

private fun offsetToScore(offset: Offset, width: Float, height: Float): Int {
    val cx = width / 2f
    val cy = height / 2f
    val dx = offset.x - cx
    val dy = offset.y - cy
    var angleDeg = (atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI) + 90.0
    if (angleDeg < 0.0) angleDeg += 360.0
    val segment = ceil(angleDeg / 36.0).toInt()
    return segment.coerceIn(1, 10)
}
