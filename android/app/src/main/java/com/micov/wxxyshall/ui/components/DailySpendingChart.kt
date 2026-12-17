package com.micov.wxxyshall.ui.components

import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.micov.wxxyshall.domain.DailySpendingPoint
import com.micov.wxxyshall.domain.formatYuanFromCents
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.max

/**
 * Interactive daily campus-card spending bar chart modelled on [UsageBarChart].
 *
 * - Tapping a bar highlights it and toggles the transaction list filter for that day.
 * - Dragging horizontally scrubs across bars at 60fps with haptic feedback without spamming
 *   network requests; the 34dp header strip offers a tap action to apply or clear the day filter.
 */
@Composable
fun DailySpendingChart(
    daily: List<DailySpendingPoint>,
    selectedFilterDay: String?,
    onFilterDayChange: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val maxCents = remember(daily) { daily.maxOfOrNull { it.amountCents } ?: 0L }
    val averageCents =
        remember(daily) { if (daily.isEmpty()) 0L else daily.sumOf { it.amountCents } / daily.size }
    val haptic = LocalHapticFeedback.current
    var scrubbedIndex by remember(daily) { mutableStateOf<Int?>(null) }

    LaunchedEffect(selectedFilterDay, daily) {
        scrubbedIndex =
            if (selectedFilterDay == null) null
            else daily.indexOfFirst { it.date == selectedFilterDay }.takeIf { it >= 0 }
    }

    val activeIndex =
        scrubbedIndex
            ?: selectedFilterDay?.let { day ->
                daily.indexOfFirst { it.date == day }.takeIf { it >= 0 }
            }
    val activePoint = activeIndex?.let { daily.getOrNull(it) }

    val chartDescription =
        remember(daily, averageCents, maxCents) {
            if (daily.isEmpty() || maxCents <= 0L) {
                "每日消费图表：本月暂无消费数据"
            } else {
                "每日消费图表，共 ${daily.size} 天，日均 ${formatYuanFromCents(averageCents)}，" +
                    "最高 ${formatYuanFromCents(maxCents)}"
            }
        }

    val barColor = MaterialTheme.colorScheme.primary
    val highColor = MaterialTheme.colorScheme.tertiary
    val selectedColor = MaterialTheme.colorScheme.secondary
    val dimmedBarColor = barColor.copy(alpha = 0.38f)
    val dimmedHighColor = highColor.copy(alpha = 0.44f)
    val zeroTickColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val averageColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.58f)
    val selectionBandColor = selectedColor.copy(alpha = 0.10f)

    Column(modifier = modifier) {
        Box(
            modifier = Modifier.fillMaxWidth().height(34.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (activePoint != null) {
                val isFiltered = selectedFilterDay == activePoint.date
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.extraSmall,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier =
                            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text =
                                buildString {
                                    append(activePoint.date.drop(5))
                                    weekdayText(activePoint.date)?.let {
                                        append(" ")
                                        append(it)
                                    }
                                    append(" · ")
                                    append(formatYuanFromCents(activePoint.amountCents))
                                },
                            style =
                                MaterialTheme.typography.labelMedium.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            color =
                                if (isFiltered) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.secondaryContainer,
                            contentColor =
                                if (isFiltered) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSecondaryContainer,
                            shape = MaterialTheme.shapes.extraSmall,
                            modifier =
                                Modifier.clickable {
                                    onFilterDayChange(if (isFiltered) null else activePoint.date)
                                },
                        ) {
                            Text(
                                text = if (isFiltered) "已筛当日 ×" else "筛选当日",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text =
                            if (maxCents > 0L) "最高 ${formatYuanFromCents(maxCents)}" else "最高 —",
                        style =
                            MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "点按筛选当日 · 左右滑动查看",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        if (daily.isEmpty() || maxCents <= 0L) {
            Box(
                Modifier.fillMaxWidth().height(148.dp).semantics {
                    contentDescription = chartDescription
                },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "本月暂无消费柱状图数据",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Box(
                Modifier.fillMaxWidth()
                    .height(148.dp)
                    .semantics { contentDescription = chartDescription }
                    .pointerInput(daily, selectedFilterDay) {
                        detectTapGestures { offset ->
                            val slotWidth = size.width.toFloat() / daily.size
                            val index =
                                (offset.x / slotWidth).toInt().coerceIn(0, daily.lastIndex)
                            val point = daily[index]
                            if (selectedFilterDay == point.date) {
                                scrubbedIndex = null
                                onFilterDayChange(null)
                            } else {
                                scrubbedIndex = index
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onFilterDayChange(point.date)
                            }
                        }
                    }
                    .pointerInput(daily) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                val slotWidth = size.width.toFloat() / daily.size
                                val index =
                                    (offset.x / slotWidth).toInt().coerceIn(0, daily.lastIndex)
                                if (scrubbedIndex != index) {
                                    scrubbedIndex = index
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                val slotWidth = size.width.toFloat() / daily.size
                                val index =
                                    (change.position.x / slotWidth)
                                        .toInt()
                                        .coerceIn(0, daily.lastIndex)
                                if (scrubbedIndex != index) {
                                    scrubbedIndex = index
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
                        val slotWidth = size.width / daily.size
                        val barWidth = (slotWidth * 0.60f).coerceIn(2.dp.toPx(), 26.dp.toPx())
                        val scaleMax = max(maxCents.toDouble(), 100.0)
                        val strokePx = 1.dp.toPx()
                        val zeroHeight = 2.dp.toPx()
                        val corner = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        val bandCorner = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                        val dotRadius = 3.dp.toPx()
                        val dash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
                        val gridYs = FloatArray(4) { idx -> chartTop + chartHeight * idx / 3f }
                        val averageY =
                            chartTop +
                                chartHeight -
                                (averageCents.toDouble() / scaleMax).toFloat() * chartHeight
                        val bars =
                            daily.mapIndexed { index, point ->
                                val barHeight =
                                    if (point.amountCents <= 0L) 0f
                                    else
                                        ((point.amountCents.toDouble() / scaleMax).toFloat() *
                                                chartHeight)
                                            .coerceAtLeast(zeroHeight)
                                val left = index * slotWidth + (slotWidth - barWidth) / 2f
                                SpendingBarGeometry(
                                    index = index,
                                    slotLeft = index * slotWidth,
                                    slotWidth = slotWidth,
                                    topLeft = Offset(left, chartTop + chartHeight - barHeight),
                                    size = Size(barWidth, barHeight),
                                    high = point.amountCents > averageCents * 1.15,
                                    zero = point.amountCents <= 0L,
                                )
                            }

                        onDrawBehind {
                            val currentSelection = activeIndex
                            if (currentSelection != null) {
                                bars.getOrNull(currentSelection)?.let { bar ->
                                    drawRoundRect(
                                        color = selectionBandColor,
                                        topLeft = Offset(bar.slotLeft + 1f, chartTop),
                                        size =
                                            Size(
                                                (bar.slotWidth - 2f).coerceAtLeast(1f),
                                                chartHeight,
                                            ),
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
                            if (averageCents > 0L) {
                                drawLine(
                                    color = averageColor,
                                    start = Offset(0f, averageY),
                                    end = Offset(size.width, averageY),
                                    strokeWidth = strokePx,
                                    pathEffect = dash,
                                )
                            }
                            for (bar in bars) {
                                if (bar.zero) {
                                    drawRoundRect(
                                        color =
                                            if (currentSelection == bar.index) selectedColor
                                            else zeroTickColor,
                                        topLeft =
                                            Offset(
                                                bar.topLeft.x,
                                                chartTop + chartHeight - zeroHeight,
                                            ),
                                        size = Size(bar.size.width, zeroHeight),
                                        cornerRadius = corner,
                                    )
                                    continue
                                }
                                val color =
                                    when {
                                        currentSelection == null ->
                                            if (bar.high) highColor else barColor
                                        currentSelection == bar.index -> selectedColor
                                        else -> if (bar.high) dimmedHighColor else dimmedBarColor
                                    }
                                drawRoundRect(
                                    color = color,
                                    topLeft = bar.topLeft,
                                    size = bar.size,
                                    cornerRadius = corner,
                                )
                                if (currentSelection == bar.index) {
                                    drawCircle(
                                        color = selectedColor,
                                        radius = dotRadius,
                                        center =
                                            Offset(
                                                bar.topLeft.x + bar.size.width / 2f,
                                                (bar.topLeft.y - dotRadius * 2f).coerceAtLeast(
                                                    dotRadius
                                                ),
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
                text = daily.firstOrNull()?.date?.drop(5) ?: "—",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text =
                    if (averageCents > 0L) "日均 ${formatYuanFromCents(averageCents)}" else "日均 —",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = daily.lastOrNull()?.date?.drop(5) ?: "—",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun weekdayText(date: String): String? =
    runCatching {
            when (LocalDate.parse(date).dayOfWeek) {
                DayOfWeek.MONDAY -> "周一"
                DayOfWeek.TUESDAY -> "周二"
                DayOfWeek.WEDNESDAY -> "周三"
                DayOfWeek.THURSDAY -> "周四"
                DayOfWeek.FRIDAY -> "周五"
                DayOfWeek.SATURDAY -> "周六"
                DayOfWeek.SUNDAY -> "周日"
            }
        }
        .getOrNull()

private data class SpendingBarGeometry(
    val index: Int,
    val slotLeft: Float,
    val slotWidth: Float,
    val topLeft: Offset,
    val size: Size,
    val high: Boolean,
    val zero: Boolean,
)
