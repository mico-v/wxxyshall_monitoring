package com.micov.wxxyshall.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.micov.wxxyshall.domain.Reading
import kotlin.math.max

private data class ChartPoint(val offsetSeconds: Float, val surplus: Float)

private data class ChartModel(
    val points: List<ChartPoint>,
    val firstEpoch: Long,
    val lastEpoch: Long,
    val rawMin: Float,
    val rawMax: Float,
    val minY: Float,
    val maxY: Float,
    val spanX: Float,
    val spanY: Float,
    val latestValue: Float,
    val forecastPoints: List<ChartPoint>,
)

@Composable
fun BalanceChart(
    readings: List<Reading>,
    modifier: Modifier = Modifier,
    lowBalanceThreshold: Double? = null,
    forecastDailyUsage: Double? = null,
    forecastDays: Int = 10,
) {
    val model =
        remember(readings, forecastDailyUsage, forecastDays) {
            buildChartModel(readings, forecastDailyUsage, forecastDays)
        }
    if (model == null) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(220.dp)
                .padding(16.dp)
                .clearAndSetSemantics {
                    contentDescription = "剩余电量曲线：暂无足够数据，至少需要两条读数"
                },
            contentAlignment = Alignment.Center,
        ) {
            Text("暂无足够曲线数据", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }

    val lineColor = MaterialTheme.colorScheme.primary
    val fillColor = lineColor.copy(alpha = 0.12f)
    val forecastColor = MaterialTheme.colorScheme.secondary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val thresholdColor = MaterialTheme.colorScheme.error.copy(alpha = 0.7f)
    val chartDescription = remember(model, lowBalanceThreshold) {
        buildString {
            append("剩余电量曲线，共 ${model.points.size} 个采样点，")
            append("时间从 ${formatDateTime(model.firstEpoch)} 到 ${formatDateTime(model.lastEpoch)}，")
            append("最低 ${formatBalance(model.rawMin.toDouble())} 千瓦时，")
            append("最高 ${formatBalance(model.rawMax.toDouble())} 千瓦时，")
            append("最新 ${formatBalance(model.latestValue.toDouble())} 千瓦时")
            if (model.forecastPoints.isNotEmpty()) {
                append("，另有 ${model.forecastPoints.size} 天预测走势")
            }
            lowBalanceThreshold?.let { threshold ->
                append("，低余额阈值 ${formatBalance(threshold)} 千瓦时")
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = chartDescription },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "最高 ${formatBalance(model.rawMax.toDouble())} kWh",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "最低 ${formatBalance(model.rawMin.toDouble())} kWh",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(188.dp)
                .drawWithCache {
                    val left = 8.dp.toPx()
                    val right = size.width - 8.dp.toPx()
                    val top = 10.dp.toPx()
                    val bottom = size.height - 10.dp.toPx()
                    val chartWidth = max(right - left, 1f)
                    val chartHeight = max(bottom - top, 1f)

                    val mapped = model.points.map { point ->
                        Offset(
                            x = left + point.offsetSeconds / model.spanX * chartWidth,
                            y = bottom - (point.surplus - model.minY) / model.spanY * chartHeight,
                        )
                    }
                    val linePath = Path().apply {
                        moveTo(mapped.first().x, mapped.first().y)
                        for (i in 1 until mapped.size) {
                            lineTo(mapped[i].x, mapped[i].y)
                        }
                    }
                    val fillPath = Path().apply {
                        moveTo(mapped.first().x, bottom)
                        mapped.forEach { lineTo(it.x, it.y) }
                        lineTo(mapped.last().x, bottom)
                        close()
                    }
                    val stroke = Stroke(
                        width = 2.5.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    )
                    val gridStrokePx = 1.dp.toPx()
                    val dotRadiusPx = 4.dp.toPx()
                    val thresholdY = lowBalanceThreshold?.toFloat()
                        ?.takeIf { it in model.minY..model.maxY }
                        ?.let { bottom - (it - model.minY) / model.spanY * chartHeight }
                    val forecastMapped =
                        model.forecastPoints.map { point ->
                            Offset(
                                x = left + point.offsetSeconds / model.spanX * chartWidth,
                                y = bottom - (point.surplus - model.minY) / model.spanY * chartHeight,
                            )
                        }
                    val forecastPath =
                        if (forecastMapped.isNotEmpty()) {
                            Path().apply {
                                moveTo(mapped.last().x, mapped.last().y)
                                forecastMapped.forEach { lineTo(it.x, it.y) }
                            }
                        } else {
                            null
                        }
                    val dashEffect = PathEffect.dashPathEffect(
                        floatArrayOf(6.dp.toPx(), 4.dp.toPx()),
                        0f,
                    )
                    val gridYs = FloatArray(4) { index ->
                        top + chartHeight * index / 3f
                    }
                    val lastPoint = mapped.last()

                    onDrawBehind {
                        for (y in gridYs) {
                            drawLine(
                                color = gridColor,
                                start = Offset(left, y),
                                end = Offset(right, y),
                                strokeWidth = gridStrokePx,
                            )
                        }
                        if (thresholdY != null) {
                            drawLine(
                                color = thresholdColor,
                                start = Offset(left, thresholdY),
                                end = Offset(right, thresholdY),
                                strokeWidth = gridStrokePx * 1.25f,
                                pathEffect = dashEffect,
                            )
                        }
                        drawPath(fillPath, fillColor)
                        drawPath(path = linePath, color = lineColor, style = stroke)
                        forecastPath?.let {
                            drawPath(
                                path = it,
                                color = forecastColor,
                                style =
                                    Stroke(
                                        width = 2.dp.toPx(),
                                        cap = StrokeCap.Round,
                                        join = StrokeJoin.Round,
                                        pathEffect =
                                            PathEffect.dashPathEffect(
                                                floatArrayOf(6.dp.toPx(), 4.dp.toPx())
                                            ),
                                    ),
                            )
                        }
                        drawCircle(
                            color = lineColor,
                            radius = dotRadiusPx,
                            center = lastPoint,
                        )
                    }
                },
        )
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatDateTime(model.firstEpoch),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (lowBalanceThreshold != null) {
                Text(
                    text =
                        if (model.forecastPoints.isEmpty()) {
                            "阈值 ${formatBalance(lowBalanceThreshold)} kWh"
                        } else {
                            "实线历史 · 虚线预测"
                        },
                    style = MaterialTheme.typography.labelSmall,
                    color =
                        if (model.forecastPoints.isEmpty()) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                )
            }
            Text(
                text = formatDateTime(model.lastEpoch),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun buildChartModel(
    readings: List<Reading>,
    forecastDailyUsage: Double?,
    forecastDays: Int,
): ChartModel? {
    val valid = readings.mapNotNull { reading ->
        reading.surplusCharge?.let { reading.epoch to it.toFloat() }
    }
    if (valid.size < 2) return null
    val firstEpoch = valid.first().first
    val lastEpoch = valid.last().first
    val points = valid.map { (epoch, surplus) ->
        ChartPoint(
            offsetSeconds = (epoch - firstEpoch).toFloat(),
            surplus = surplus,
        )
    }
    val rawMin = points.minOf { it.surplus }
    val rawMax = points.maxOf { it.surplus }
    val extra = max((rawMax - rawMin) * 0.12f, 1f)
    val forecast =
        if (forecastDailyUsage != null && forecastDailyUsage > 0.01 && forecastDays > 0) {
            val span = max((lastEpoch - firstEpoch).toFloat(), 1f)
            val step = span / max(points.size - 1, 1).coerceAtMost(10)
            (1..forecastDays).map { day ->
                ChartPoint(
                    offsetSeconds = span + step * day,
                    surplus = (valid.last().second - forecastDailyUsage.toFloat() * day).coerceAtLeast(0f),
                )
            }
        } else {
            emptyList()
        }
    val forecastMin = forecast.minOfOrNull { it.surplus } ?: rawMin
    val forecastMax = forecast.maxOfOrNull { it.surplus } ?: rawMax
    val minY = (minOf(rawMin, forecastMin) - extra).coerceAtLeast(0f)
    val maxY = maxOf(rawMax + extra, forecastMax, valid.last().second)
    val spanX =
        max(
            forecast.lastOrNull()?.offsetSeconds ?: (lastEpoch - firstEpoch).toFloat(),
            1f,
        )
    val spanY = max(maxY - minY, 1f)
    return ChartModel(
        points = points,
        firstEpoch = firstEpoch,
        lastEpoch = lastEpoch,
        rawMin = rawMin,
        rawMax = rawMax,
        minY = minY,
        maxY = maxY,
        spanX = spanX,
        spanY = spanY,
        latestValue = points.last().surplus,
        forecastPoints = forecast,
    )
}
