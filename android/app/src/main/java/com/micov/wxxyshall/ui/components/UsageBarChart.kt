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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.micov.wxxyshall.domain.DailyUsage
import java.time.DayOfWeek
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max

private val DAY_LABEL_FORMATTER = DateTimeFormatter.ofPattern("MM-dd")

@Composable
fun UsageBarChart(
    daily: List<DailyUsage>,
    maxDays: Int,
    modifier: Modifier = Modifier,
) {
    val visible = remember(daily, maxDays) { daily.takeLast(maxDays) }
    val maxValue = remember(visible) { visible.maxOfOrNull { it.consumptionKwh } ?: 0.0 }
    val average =
        remember(visible) {
            val active = visible.filter { it.intervals > 0 }
            if (active.isNotEmpty()) active.sumOf { it.consumptionKwh } / active.size else 0.0
        }
    val haptic = LocalHapticFeedback.current
    var selectedIndex by remember(visible) { mutableStateOf<Int?>(null) }
    val selectedDay = selectedIndex?.let { visible.getOrNull(it) }

    val description = remember(visible, average, maxValue) {
        if (visible.isEmpty()) {
            "每日用电图表：暂无足够数据"
        } else {
            "每日用电图表，共 ${visible.size} 天，日均 ${formatBalance(average)} 千瓦时，" +
                "最高 ${formatBalance(maxValue)} 千瓦时"
        }
    }
    val barColor = MaterialTheme.colorScheme.primary
    val highColor = MaterialTheme.colorScheme.tertiary
    val selectedColor = MaterialTheme.colorScheme.secondary
    val dimmedBarColor = barColor.copy(alpha = 0.40f)
    val dimmedHighColor = highColor.copy(alpha = 0.46f)
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val averageColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.58f)
    val selectionBandColor = selectedColor.copy(alpha = 0.10f)

    Column(modifier = modifier.clearAndSetSemantics { contentDescription = description }) {
        // Fixed-height header strip keeps chart completely steady while dragging across bars.
        Box(
            modifier = Modifier.fillMaxWidth().height(34.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (selectedDay != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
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
                            text =
                                buildString {
                                    append(selectedDay.day.format(DAY_LABEL_FORMATTER))
                                    append(" ")
                                    append(weekdayShort(selectedDay.day.dayOfWeek))
                                    if (selectedDay.rechargeKwh > 0.01) {
                                        append(" · 充+${formatBalance(selectedDay.rechargeKwh)}")
                                    } else {
                                        selectedDay.endBalance?.let {
                                            append(" · 余 ${formatBalance(it)}")
                                        }
                                    }
                                },
                            style =
                                MaterialTheme.typography.labelSmall.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text =
                                buildString {
                                    append("${formatBalance(selectedDay.consumptionKwh)} kWh")
                                    selectedDay.averagePowerKw?.let {
                                        append(" · ${formatPowerKw(it)}")
                                    }
                                },
                            style =
                                MaterialTheme.typography.labelMedium.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                            color = MaterialTheme.colorScheme.onSurface,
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
                        text = if (maxValue > 0.0) "最高 ${formatBalance(maxValue)} kWh" else "最高 —",
                        style =
                            MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "点按或左右滑动查看每日明细",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        if (visible.isEmpty() || maxValue <= 0.0) {
            Box(
                Modifier.fillMaxWidth().height(148.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "暂无足够读数用于计算日用电",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Box(
                Modifier.fillMaxWidth()
                    .height(148.dp)
                    .pointerInput(visible) {
                        detectTapGestures { offset ->
                            val slotWidth = size.width.toFloat() / visible.size
                            val index =
                                (offset.x / slotWidth).toInt().coerceIn(0, visible.lastIndex)
                            val next = if (selectedIndex == index) null else index
                            selectedIndex = next
                            if (next != null) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                    }
                    .pointerInput(visible) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                val slotWidth = size.width.toFloat() / visible.size
                                val index =
                                    (offset.x / slotWidth).toInt().coerceIn(0, visible.lastIndex)
                                if (selectedIndex != index) {
                                    selectedIndex = index
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                val slotWidth = size.width.toFloat() / visible.size
                                val index =
                                    (change.position.x / slotWidth)
                                        .toInt()
                                        .coerceIn(0, visible.lastIndex)
                                if (selectedIndex != index) {
                                    selectedIndex = index
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            },
                        )
                    }
                    .drawWithCache {
                        val topPadding = 10.dp.toPx()
                        val bottomPadding = 6.dp.toPx()
                        val chartHeight = size.height - topPadding - bottomPadding
                        val chartTop = topPadding
                        val slotWidth = size.width / visible.size
                        val barWidth = (slotWidth * 0.58f).coerceAtMost(28.dp.toPx())
                        val scaleMax = max(maxValue, 0.1)
                        val strokePx = 1.dp.toPx()
                        val corner = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        val bandCorner = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                        val dotRadius = 3.dp.toPx()
                        val dash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
                        val gridYs = FloatArray(4) { index -> chartTop + chartHeight * index / 3f }
                        val averageY =
                            chartTop + chartHeight - (average / scaleMax).toFloat() * chartHeight
                        val bars =
                            visible.mapIndexed { index, day ->
                                val barHeight =
                                    (day.consumptionKwh / scaleMax).toFloat() * chartHeight
                                val left = index * slotWidth + (slotWidth - barWidth) / 2f
                                BarGeometry(
                                    index = index,
                                    slotLeft = index * slotWidth,
                                    slotWidth = slotWidth,
                                    topLeft = Offset(left, chartTop + chartHeight - barHeight),
                                    size = Size(barWidth, barHeight),
                                    high = day.consumptionKwh > average * 1.15,
                                )
                            }

                        // Read selectedIndex ONLY inside onDrawBehind so scrubbing stays allocation-free.
                        onDrawBehind {
                            val activeSelection = selectedIndex
                            if (activeSelection != null) {
                                bars.getOrNull(activeSelection)?.let { bar ->
                                    drawRoundRect(
                                        color = selectionBandColor,
                                        topLeft = Offset(bar.slotLeft + 1f, chartTop),
                                        size = Size((bar.slotWidth - 2f).coerceAtLeast(1f), chartHeight),
                                        cornerRadius = bandCorner,
                                    )
                                }
                            }
                            for (y in gridYs) {
                                drawLine(
                                    color = gridColor,
                                    start = Offset(0f, y),
                                    end = Offset(size.width, y),
                                    strokeWidth = strokePx,
                                )
                            }
                            if (average > 0.0) {
                                drawLine(
                                    color = averageColor,
                                    start = Offset(0f, averageY),
                                    end = Offset(size.width, averageY),
                                    strokeWidth = strokePx,
                                    pathEffect = dash,
                                )
                            }
                            for (bar in bars) {
                                if (bar.size.height <= 0f) continue
                                val color =
                                    when {
                                        activeSelection == null ->
                                            if (bar.high) highColor else barColor
                                        activeSelection == bar.index -> selectedColor
                                        else -> if (bar.high) dimmedHighColor else dimmedBarColor
                                    }
                                drawRoundRect(
                                    color = color,
                                    topLeft = bar.topLeft,
                                    size = bar.size,
                                    cornerRadius = corner,
                                )
                                if (activeSelection == bar.index) {
                                    drawCircle(
                                        color = selectedColor,
                                        radius = dotRadius,
                                        center =
                                            Offset(
                                                bar.topLeft.x + bar.size.width / 2f,
                                                (bar.topLeft.y - dotRadius * 2f).coerceAtLeast(dotRadius),
                                            ),
                                    )
                                }
                            }
                        }
                    }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = visible.firstOrNull()?.day?.format(DAY_LABEL_FORMATTER) ?: "—",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text =
                    if (average > 0) {
                        String.format(Locale.US, "日均 %.2f kWh", average)
                    } else {
                        "日均 —"
                    },
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = visible.lastOrNull()?.day?.format(DAY_LABEL_FORMATTER) ?: "—",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun weekdayShort(dayOfWeek: DayOfWeek): String =
    when (dayOfWeek) {
        DayOfWeek.MONDAY -> "周一"
        DayOfWeek.TUESDAY -> "周二"
        DayOfWeek.WEDNESDAY -> "周三"
        DayOfWeek.THURSDAY -> "周四"
        DayOfWeek.FRIDAY -> "周五"
        DayOfWeek.SATURDAY -> "周六"
        DayOfWeek.SUNDAY -> "周日"
    }

private data class BarGeometry(
    val index: Int,
    val slotLeft: Float,
    val slotWidth: Float,
    val topLeft: Offset,
    val size: Size,
    val high: Boolean,
)
