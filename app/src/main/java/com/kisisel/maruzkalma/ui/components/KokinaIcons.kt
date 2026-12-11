package com.kisisel.maruzkalma.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Ortak Kokina geometrik çizgi dili (2.0-2.2dp kalınlık, yuvarlatılmış uçlar).
 */
object KokinaIcons {
    private val tintBrush = SolidColor(Color.Black)

    val Bolt: ImageVector by lazy {
        ImageVector.Builder(
            name = "KokinaBolt",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = tintBrush,
                stroke = tintBrush,
                strokeLineWidth = 1.2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero
            ) {
                moveTo(13.5f, 2.5f)
                lineTo(5.5f, 13.0f)
                horizontalLineTo(11.5f)
                lineTo(10.5f, 21.5f)
                lineTo(18.5f, 11.0f)
                horizontalLineTo(12.5f)
                close()
            }
        }.build()
    }

    val SleepZz: ImageVector by lazy {
        ImageVector.Builder(
            name = "KokinaSleepZz",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                stroke = tintBrush,
                strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(4.0f, 12.5f)
                horizontalLineTo(12.0f)
                lineTo(4.0f, 20.0f)
                horizontalLineTo(12.0f)
            }
            path(
                stroke = tintBrush,
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(13.0f, 4.5f)
                horizontalLineTo(20.0f)
                lineTo(13.0f, 10.5f)
                horizontalLineTo(20.0f)
            }
        }.build()
    }

    val BarChart: ImageVector by lazy {
        ImageVector.Builder(
            name = "KokinaBarChart",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                stroke = tintBrush,
                strokeLineWidth = 2.1f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                // Alt taban çizgisi
                moveTo(3.5f, 20.0f)
                horizontalLineTo(20.5f)
                // Sol çubuk (orta)
                moveTo(6.5f, 20.0f)
                verticalLineTo(12.0f)
                // Orta çubuk (uzun)
                moveTo(12.0f, 20.0f)
                verticalLineTo(5.0f)
                // Sağ çubuk (kısa-orta)
                moveTo(17.5f, 20.0f)
                verticalLineTo(9.0f)
            }
        }.build()
    }

    val SettingsGear: ImageVector by lazy {
        ImageVector.Builder(
            name = "KokinaSettingsGear",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            // 6 dişli geometrik çark dış hattı
            path(
                stroke = tintBrush,
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(10.2f, 3.3f)
                horizontalLineTo(13.8f)
                lineTo(14.5f, 5.6f)
                lineTo(16.3f, 6.6f)
                lineTo(18.6f, 5.9f)
                lineTo(20.4f, 9.0f)
                lineTo(18.7f, 10.8f)
                verticalLineTo(13.2f)
                lineTo(20.4f, 15.0f)
                lineTo(18.6f, 18.1f)
                lineTo(16.3f, 17.4f)
                lineTo(14.5f, 18.4f)
                lineTo(13.8f, 20.7f)
                horizontalLineTo(10.2f)
                lineTo(9.5f, 18.4f)
                lineTo(7.7f, 17.4f)
                lineTo(5.4f, 18.1f)
                lineTo(3.6f, 15.0f)
                lineTo(5.3f, 13.2f)
                verticalLineTo(10.8f)
                lineTo(3.6f, 9.0f)
                lineTo(5.4f, 5.9f)
                lineTo(7.7f, 6.6f)
                lineTo(9.5f, 5.6f)
                close()
            }
            // Merkez halka
            path(
                stroke = tintBrush,
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(15.0f, 12.0f)
                arcTo(3.0f, 3.0f, 0f, isMoreThanHalf = true, isPositiveArc = true, 9.0f, 12.0f)
                arcTo(3.0f, 3.0f, 0f, isMoreThanHalf = true, isPositiveArc = true, 15.0f, 12.0f)
                close()
            }
        }.build()
    }

    val Play: ImageVector by lazy {
        ImageVector.Builder(
            name = "KokinaPlay",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = tintBrush,
                stroke = tintBrush,
                strokeLineWidth = 2.1f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(7.5f, 5.5f)
                lineTo(18.5f, 12.0f)
                lineTo(7.5f, 18.5f)
                close()
            }
        }.build()
    }

    val Check: ImageVector by lazy {
        ImageVector.Builder(
            name = "KokinaCheck",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                stroke = tintBrush,
                strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(5.0f, 12.5f)
                lineTo(9.8f, 17.3f)
                lineTo(19.0f, 7.0f)
            }
        }.build()
    }

    val Bell: ImageVector by lazy {
        ImageVector.Builder(
            name = "KokinaBell",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                stroke = tintBrush,
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(18.0f, 15.5f)
                verticalLineTo(10.5f)
                arcTo(6.0f, 6.0f, 0f, isMoreThanHalf = false, isPositiveArc = false, 6.0f, 10.5f)
                verticalLineTo(15.5f)
                lineTo(4.2f, 17.5f)
                horizontalLineTo(19.8f)
                close()
            }
            path(
                stroke = tintBrush,
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(10.0f, 20.2f)
                arcTo(2.2f, 2.2f, 0f, isMoreThanHalf = false, isPositiveArc = false, 14.0f, 20.2f)
                moveTo(12.0f, 3.0f)
                verticalLineTo(4.5f)
            }
        }.build()
    }

    val Sync: ImageVector by lazy {
        ImageVector.Builder(
            name = "KokinaSync",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                stroke = tintBrush,
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                // Üst yay + ok ucu
                moveTo(20.0f, 11.5f)
                arcTo(8.0f, 8.0f, 0f, isMoreThanHalf = false, isPositiveArc = false, 6.5f, 6.2f)
                moveTo(20.0f, 6.5f)
                verticalLineTo(11.5f)
                horizontalLineTo(15.0f)
                // Alt yay + ok ucu
                moveTo(4.0f, 12.5f)
                arcTo(8.0f, 8.0f, 0f, isMoreThanHalf = false, isPositiveArc = false, 17.5f, 17.8f)
                moveTo(4.0f, 17.5f)
                verticalLineTo(12.5f)
                horizontalLineTo(9.0f)
            }
        }.build()
    }

    val Add: ImageVector by lazy {
        ImageVector.Builder(
            name = "KokinaAdd",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                stroke = tintBrush,
                strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12.0f, 5.0f)
                verticalLineTo(19.0f)
                moveTo(5.0f, 12.0f)
                horizontalLineTo(19.0f)
            }
        }.build()
    }

    val ChevronRight: ImageVector by lazy {
        ImageVector.Builder(
            name = "KokinaChevronRight",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                stroke = tintBrush,
                strokeLineWidth = 2.0f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(9.0f, 6.0f)
                lineTo(15.0f, 12.0f)
                lineTo(9.0f, 18.0f)
            }
        }.build()
    }

    val Close: ImageVector by lazy {
        ImageVector.Builder(
            name = "KokinaClose",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                stroke = tintBrush,
                strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(6.0f, 6.0f)
                lineTo(18.0f, 18.0f)
                moveTo(18.0f, 6.0f)
                lineTo(6.0f, 18.0f)
            }
        }.build()
    }
}
