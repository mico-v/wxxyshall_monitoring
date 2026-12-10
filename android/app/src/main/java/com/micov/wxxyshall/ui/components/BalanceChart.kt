package com.micov.wxxyshall.ui.components

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.micov.wxxyshall.domain.Reading
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.max

private val FORECAST_DATE_FORMATTER = DateTimeFormatter.ofPattern("M月d日")

private data class ChartPoint(
    val epoch: Long,
    val offsetSeconds: Float,
    val surplus: Float,
    val totalUsage: Double?,
    val isForecast: Boolean = false,
)

private data class ChartModel(
    val points: List<ChartPoint>,
    val forecastPoints: List<ChartPoint>,
    val allPoints: List<ChartPoint>,
    val firstEpoch: Long,
    val lastEpoch: Long,
    val rawMin: Float,
    val rawMax: Float,
    val minY: Float,
    val maxY: Float,
    val spanX: Float,
    val spanY: Float,
    val latestValue: Float,
)

@Composable
fun BalanceChart(
    readings: List<Reading>,
    modifier: Modifier = Modifier,
    lowBalanceThreshold: Double? = null,
    forecastDailyUsage: Double? = null,
    forecastDays: Int = 7,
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

    val haptic = LocalHapticFeedback.current
    var selectedAllIndex by remember(model) { mutableStateOf<Int?>(null) }
    val selectedPoint = selectedAllIndex?.let { model.allPoints.getOrNull(it) }
    val previousPoint =
        selectedAllIndex?.takeIf { it > 0 }?.let { model.allPoints.getOrNull(it - 1) }

    val lineColor = MaterialTheme.colorScheme.primary
    val fillColor = lineColor.copy(alpha = 0.12f)
    val forecastColor = MaterialTheme.colorScheme.secondary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val thresholdColor = MaterialTheme.colorScheme.error.copy(alpha = 0.7f)
    val highlightColor = MaterialTheme.colorScheme.tertiary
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
        // Fixed-height header strip prevents vertical layout jitter when scrubbing.
        Box(
            modifier = Modifier.fillMaxWidth().height(34.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (selectedPoint != null) {
                val delta =
                    if (!selectedPoint.isForecast && previousPoint != null && !previousPoint.isForecast) {
                        (selectedPoint.surplus - previousPoint.surplus).toDouble()
                    } else {
                        null
                    }
                val timeLabel =
                    if (selectedPoint.isForecast) {
                        val date =
                            Instant.ofEpochSecond(selectedPoint.epoch)
                                .atZone(ZoneId.systemDefault())
                                .format(FORECAST_DATE_FORMATTER)
                        "预计 $date"
                    } else {
                        formatDateTime(selectedPoint.epoch)
                    }
                Surface(
                    color =
                        if (selectedPoint.isForecast) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                    shape = MaterialTheme.shapes.extraSmall,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier =
                            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = timeLabel,
                            style =
                                MaterialTheme.typography.labelSmall.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                            color =
                                if (selectedPoint.isForecast) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text =
                                buildString {
                                    if (selectedPoint.isForecast) append("约 ")
                                    append("${formatBalance(selectedPoint.surplus.toDouble())} kWh")
                                    if (delta != null) {
                                        append(" (${formatSigned(delta)})")
                                    } else if (selectedPoint.totalUsage != null) {
                                        append(" · 累计 ${formatBalance(selectedPoint.totalUsage)}")
                                    }
                                },
                            style =
                                MaterialTheme.typography.labelMedium.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                            color =
                                if (selectedPoint.isForecast) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "最高 ${formatBalance(model.rawMax.toDouble())} kWh",
                        style =
                            MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "点按或左右滑动查看数值",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    )
                    Text(
                        text = "最低 ${formatBalance(model.rawMin.toDouble())} kWh",
                        style =
                            MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(188.dp)
                .pointerInput(model) {
                    fun nearestIndex(touchX: Float): Int {
                        val left = 8.dp.toPx()
                        val right = size.width - 8.dp.toPx()
                        val chartWidth = max(right - left, 1f)
                        val targetOffsetSeconds =
                            ((touchX - left) / chartWidth).coerceIn(0f, 1f) * model.spanX
                        var nearest = 0
                        var bestDist = Float.MAX_VALUE
                        val all = model.allPoints
                        for (i in all.indices) {
                            val d = abs(all[i].offsetSeconds - targetOffsetSeconds)
                            if (d < bestDist) {
                                bestDist = d
                                nearest = i
                            }
                        }
                        return nearest
                    }

                    detectTapGestures { offset ->
                        val nearest = nearestIndex(offset.x)
                        val next = if (selectedAllIndex == nearest) null else nearest
                        selectedAllIndex = next
                        if (next != null) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    }
                }
                .pointerInput(model) {
                    fun nearestIndex(touchX: Float): Int {
                        val left = 8.dp.toPx()
                        val right = size.width - 8.dp.toPx()
                        val chartWidth = max(right - left, 1f)
                        val targetOffsetSeconds =
                            ((touchX - left) / chartWidth).coerceIn(0f, 1f) * model.spanX
                        var nearest = 0
                        var bestDist = Float.MAX_VALUE
                        val all = model.allPoints
                        for (i in all.indices) {
                            val d = abs(all[i].offsetSeconds - targetOffsetSeconds)
                            if (d < bestDist) {
                                bestDist = d
                                nearest = i
                            }
                        }
                        return nearest
                    }

                    var lastHapticTime = 0L
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            val nearest = nearestIndex(offset.x)
                            if (selectedAllIndex != nearest) {
                                selectedAllIndex = nearest
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                lastHapticTime = System.nanoTime()
                            }
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            val nearest = nearestIndex(change.position.x)
                            if (selectedAllIndex != nearest) {
                                selectedAllIndex = nearest
                                val now = System.nanoTime()
                                if (now - lastHapticTime > 45_000_000L) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    lastHapticTime = now
                                }
                            }
                        },
                    )
                }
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
                    val forecastMapped =
                        model.forecastPoints.map { point ->
                            Offset(
                                x = left + point.offsetSeconds / model.spanX * chartWidth,
                                y = bottom - (point.surplus - model.minY) / model.spanY * chartHeight,
                            )
                        }
                    val allMapped = mapped + forecastMapped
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
                    val dashEffect = PathEffect.dashPathEffect(
                        floatArrayOf(6.dp.toPx(), 4.dp.toPx()),
                        0f,
                    )
                    val forecastStroke = Stroke(
                        width = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                        pathEffect = dashEffect,
                    )
                    val gridStrokePx = 1.dp.toPx()
                    val dotRadiusPx = 4.dp.toPx()
                    val selectedOuterRadiusPx = 8.dp.toPx()
                    val selectedInnerRadiusPx = 4.5.dp.toPx()
                    val thresholdY = lowBalanceThreshold?.toFloat()
                        ?.takeIf { it in model.minY..model.maxY }
                        ?.let { bottom - (it - model.minY) / model.spanY * chartHeight }
                    val forecastPath =
                        if (forecastMapped.isNotEmpty()) {
                            Path().apply {
                                moveTo(mapped.last().x, mapped.last().y)
                                forecastMapped.forEach { lineTo(it.x, it.y) }
                            }
                        } else {
                            null
                        }
                    val gridYs = FloatArray(4) { index ->
                        top + chartHeight * index / 3f
                    }
                    val lastPoint = mapped.last()
                    val historyCount = mapped.size

                    // Read selectedAllIndex ONLY inside onDrawBehind so scrubbing never rebuilds Paths.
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
                                style = forecastStroke,
                            )
                        }
                        drawCircle(
                            color = lineColor,
                            radius = dotRadiusPx,
                            center = lastPoint,
                        )
                        val activeIdx = selectedAllIndex
                        val pt = activeIdx?.let { allMapped.getOrNull(it) }
                        if (pt != null) {
                            val accent = if (activeIdx >= historyCount) forecastColor else highlightColor
                            drawLine(
                                color = accent.copy(alpha = 0.55f),
                                start = Offset(pt.x, top),
                                end = Offset(pt.x, bottom),
                                strokeWidth = gridStrokePx * 1.2f,
                                pathEffect = dashEffect,
                            )
                            drawCircle(
                                color = accent.copy(alpha = 0.24f),
                                radius = selectedOuterRadiusPx,
                                center = pt,
                            )
                            drawCircle(
                                color = accent,
                                radius = selectedInnerRadiusPx,
                                center = pt,
                            )
                        }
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
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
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
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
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
        reading.surplusCharge?.let { reading }
    }
    if (valid.size < 2) return null
    val firstEpoch = valid.first().epoch
    val lastEpoch = valid.last().epoch
    val points = valid.map { reading ->
        ChartPoint(
            epoch = reading.epoch,
            offsetSeconds = (reading.epoch - firstEpoch).toFloat(),
            surplus = reading.surplusCharge!!.toFloat(),
            totalUsage = reading.totalUsage,
            isForecast = false,
        )
    }
    val rawMin = points.minOf { it.surplus }
    val rawMax = points.maxOf { it.surplus }
    val extra = max((rawMax - rawMin) * 0.12f, 1f)
    val historySpan = max((lastEpoch - firstEpoch).toFloat(), 1f)
    val forecast =
        if (forecastDailyUsage != null && forecastDailyUsage > 0.01 && forecastDays > 0) {
            val maxForecastSpan = historySpan * 0.35f
            val realForecastSpan = forecastDays * 86_400f
            val effectiveDayStep = minOf(realForecastSpan, maxForecastSpan) / forecastDays
            (1..forecastDays).map { day ->
                ChartPoint(
                    epoch = lastEpoch + day * 86_400L,
                    offsetSeconds = historySpan + effectiveDayStep * day,
                    surplus =
                        (points.last().surplus - forecastDailyUsage.toFloat() * day)
                            .coerceAtLeast(0f),
                    totalUsage = null,
                    isForecast = true,
                )
            }
        } else {
            emptyList()
        }
    val forecastMin = forecast.minOfOrNull { it.surplus } ?: rawMin
    val forecastMax = forecast.maxOfOrNull { it.surplus } ?: rawMax
    val minY = (minOf(rawMin, forecastMin) - extra).coerceAtLeast(0f)
    val maxY = maxOf(rawMax + extra, forecastMax, points.last().surplus)
    val spanX = max(forecast.lastOrNull()?.offsetSeconds ?: historySpan, 1f)
    val spanY = max(maxY - minY, 1f)
    return ChartModel(
        points = points,
        forecastPoints = forecast,
        allPoints = points + forecast,
        firstEpoch = firstEpoch,
        lastEpoch = lastEpoch,
        rawMin = rawMin,
        rawMax = rawMax,
        minY = minY,
        maxY = maxY,
        spanX = spanX,
        spanY = spanY,
        latestValue = points.last().surplus,
    )
}
