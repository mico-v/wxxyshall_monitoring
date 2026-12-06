package com.micov.wxxyshall.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.micov.wxxyshall.domain.DailyUsage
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
    val values = visible.map { it.consumptionKwh }
    val maxValue = values.maxOrNull() ?: 0.0
    val average = values.takeIf { it.isNotEmpty() }?.average() ?: 0.0
    val description = remember(visible, average) {
        if (visible.isEmpty()) {
            "每日用电图表：暂无足够数据"
        } else {
            "每日用电图表，共 ${visible.size} 天，日均 ${formatBalance(average)} 千瓦时，" +
                "最高 ${formatBalance(maxValue)} 千瓦时"
        }
    }
    val barColor = MaterialTheme.colorScheme.primary
    val highColor = MaterialTheme.colorScheme.tertiary
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val averageColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.58f)

    Column(modifier = modifier.clearAndSetSemantics { contentDescription = description }) {
        if (visible.isEmpty() || maxValue <= 0.0) {
            Box(Modifier.fillMaxWidth().height(148.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                Text(
                    "暂无足够读数用于计算日用电",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Canvas(Modifier.fillMaxWidth().height(148.dp)) {
                val topPadding = 8.dp.toPx()
                val bottomPadding = 6.dp.toPx()
                val chartHeight = size.height - topPadding - bottomPadding
                val chartTop = topPadding
                val slotWidth = size.width / visible.size
                val barWidth = (slotWidth * 0.58f).coerceAtMost(28.dp.toPx())
                val scaleMax = max(maxValue, 0.1)

                repeat(4) { index ->
                    val y = chartTop + chartHeight * index / 3f
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1.dp.toPx(),
                    )
                }

                val averageY =
                    chartTop + chartHeight - (average / scaleMax).toFloat() * chartHeight
                if (average > 0.0) {
                    drawLine(
                        color = averageColor,
                        start = Offset(0f, averageY),
                        end = Offset(size.width, averageY),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect =
                            PathEffect.dashPathEffect(
                                floatArrayOf(5.dp.toPx(), 4.dp.toPx())
                            ),
                    )
                }

                visible.forEachIndexed { index, day ->
                    val barHeight =
                        (day.consumptionKwh / scaleMax).toFloat() * chartHeight
                    if (barHeight <= 0f) return@forEachIndexed
                    val left = index * slotWidth + (slotWidth - barWidth) / 2f
                    drawRoundRect(
                        color = if (day.consumptionKwh > average * 1.15) highColor else barColor,
                        topLeft = Offset(left, chartTop + chartHeight - barHeight),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = visible.firstOrNull()?.day?.format(DAY_LABEL_FORMATTER) ?: "—",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text =
                    if (average > 0) {
                        String.format(Locale.US, "日均 %.2f kWh", average)
                    } else {
                        "日均 —"
                    },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = visible.lastOrNull()?.day?.format(DAY_LABEL_FORMATTER) ?: "—",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
