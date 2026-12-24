package com.micov.wxxyshall.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import com.micov.wxxyshall.domain.DailyUsage
import com.micov.wxxyshall.domain.Reading
import com.micov.wxxyshall.domain.Target
import com.micov.wxxyshall.ui.AppViewModel
import com.micov.wxxyshall.ui.components.AppFilterChip
import com.micov.wxxyshall.ui.components.BalanceChart
import com.micov.wxxyshall.ui.components.BalancePill
import com.micov.wxxyshall.ui.components.EmptyBlock
import com.micov.wxxyshall.ui.components.InfoBanner
import com.micov.wxxyshall.ui.components.KeyValueRow
import com.micov.wxxyshall.ui.components.MetricTile
import com.micov.wxxyshall.ui.components.PageTopBar
import com.micov.wxxyshall.ui.components.Panel
import com.micov.wxxyshall.ui.components.SectionHeading
import com.micov.wxxyshall.ui.components.StatusPill
import com.micov.wxxyshall.ui.components.UsageBarChart
import com.micov.wxxyshall.ui.components.formatBalance
import com.micov.wxxyshall.ui.components.formatFullDateTime
import com.micov.wxxyshall.ui.components.formatPowerKw
import com.micov.wxxyshall.ui.components.formatSigned
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

private val DETAIL_DAY_FILTERS = listOf(7 to "7天", 14 to "14天", 30 to "30天", 90 to "90天", 0 to "全部")
private val DETAIL_SHORT_DAY = DateTimeFormatter.ofPattern("MM-dd")

@Composable
fun RoomDetailScreen(
    viewModel: AppViewModel,
    target: Target?,
    onBack: (() -> Unit)?,
    onEdit: () -> Unit,
    onRecharge: () -> Unit,
    onOpenTable: () -> Unit,
    onAdd: (() -> Unit)? = null,
) {
    val dailyUsageDays by viewModel.dailyUsageDays.collectAsStateWithLifecycle()
    val session by viewModel.session.collectAsStateWithLifecycle()
    val work by viewModel.collectionWork.collectAsStateWithLifecycle()
    val collection by viewModel.collectionStatus.collectAsStateWithLifecycle()
    val activeWork = remember(work) { work.firstOrNull { !it.state.isFinished } }
    val isHomeMode = onBack == null
    val scope = rememberCoroutineScope()
    var confirmDelete by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            PageTopBar(
                title = target?.label ?: "宿舍详情",
                subtitle =
                    target?.let {
                        "${it.campus} · ${it.building} ${it.room} · 每 ${it.pollIntervalMinutes} 分钟"
                    },
                onBack = onBack,
                actions = {
                    if (isHomeMode) {
                        onAdd?.let {
                            IconButton(onClick = it) {
                                Icon(Icons.Outlined.Add, contentDescription = "添加宿舍")
                            }
                        }
                        IconButton(
                            onClick = viewModel::collectNow,
                            enabled = session != null && activeWork == null,
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "立即采集")
                        }
                    }
                    if (target != null) {
                        IconButton(onClick = onEdit) {
                            Icon(Icons.Outlined.Edit, contentDescription = "编辑宿舍配置")
                        }
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(Icons.Outlined.Delete, contentDescription = "删除宿舍")
                        }
                    }
                },
            )
        }
    ) { padding ->
        if (target == null) {
            EmptyBlock("找不到该宿舍", Modifier.padding(padding))
            return@Scaffold
        }
        val latestMap by viewModel.latestReadings.collectAsStateWithLifecycle()
        val latest = latestMap[target.key]
        var days by rememberSaveable(target.key) { mutableIntStateOf(30) }
        val lookbackDays = if (days == 0) 0 else maxOf(days, dailyUsageDays, 30)
        val chartFlow =
            remember(target.key, lookbackDays) { viewModel.chartReadings(target.key, lookbackDays) }
        val chartReadings by chartFlow.collectAsStateWithLifecycle()
        val summaryFlow =
            remember(target.key, lookbackDays) { viewModel.usageSummary(target.key, lookbackDays) }
        val summary by summaryFlow.collectAsStateWithLifecycle()
        var latestDetail by remember(target.key) { mutableStateOf<Reading?>(null) }
        LaunchedEffect(target.key, latest?.id) {
            latestDetail = viewModel.loadLatestReadingDetail(target.key)
        }
        val cutoff =
            remember(days) {
                if (days > 0) System.currentTimeMillis() / 1_000L - days * 86_400L else 0L
            }
        val filteredChart =
            remember(chartReadings, cutoff) {
                if (cutoff == 0L) chartReadings else chartReadings.filter { it.epoch >= cutoff }
            }
        val dailyList =
            remember(summary.daily, dailyUsageDays) {
                summary.daily
                    .filter { it.intervals > 0 || it.rechargeKwh > 0.01 }
                    .takeLast(dailyUsageDays)
                    .reversed()
            }
        val meterFields =
            remember(latestDetail) {
                latestDetail?.show
                    ?.filterKeys { key -> !key.contains("剩余") }
                    .orEmpty()
            }
        val today = remember { LocalDate.now() }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (isHomeMode && session == null) {
                item(key = "offline") {
                    InfoBanner(
                        text = "离线模式：本机历史仍可查看；采集、订单和充值需要登录。",
                        action = {
                            TextButton(onClick = viewModel::requestLogin) {
                                Text("登录", maxLines = 1, softWrap = false)
                            }
                        },
                    )
                }
            }
            if (isHomeMode && (activeWork != null || collection.failed > 0 || collection.error.isNotBlank())) {
                item(key = "collection-status") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (activeWork?.state == WorkInfo.State.RUNNING) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        InfoBanner(
                            text =
                                when (activeWork?.state) {
                                    WorkInfo.State.RUNNING -> "正在采集宿舍余额，请稍候"
                                    WorkInfo.State.ENQUEUED,
                                    WorkInfo.State.BLOCKED -> "采集已排队，等待网络或系统调度"
                                    else -> "最近采集存在失败：成功 ${collection.success}，失败 ${collection.failed}"
                                },
                            containerColor =
                                if (collection.error.isNotBlank() || collection.failed > 0) {
                                    MaterialTheme.colorScheme.errorContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                },
                            contentColor =
                                if (collection.error.isNotBlank() || collection.failed > 0) {
                                    MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                        )
                        if (collection.error.isNotBlank()) {
                            Text(
                                text = collection.error,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            item(key = "hero", contentType = "hero") {
                val balance = latest?.surplusCharge
                val low = balance != null && balance <= target.lowBalanceThreshold
                val container =
                    if (low) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    }
                val content =
                    if (low) {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    }
                Surface(
                    modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                    shape = MaterialTheme.shapes.large,
                    color = container,
                    contentColor = content,
                    border =
                        if (balance == null) {
                            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        } else {
                            null
                        },
                ) {
                    Column(Modifier.fillMaxWidth().padding(20.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "当前剩余电量",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = content.copy(alpha = 0.78f),
                                )
                                Row(verticalAlignment = Alignment.Bottom) {
                                    Text(
                                        formatBalance(balance),
                                        style =
                                            MaterialTheme.typography.displaySmall.copy(
                                                fontFeatureSettings = "tnum"
                                            ),
                                    )
                                    Text(
                                        "kWh",
                                        modifier = Modifier.padding(start = 8.dp, bottom = 5.dp),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = content.copy(alpha = 0.76f),
                                    )
                                }
                                Text(
                                    text =
                                        "${summary.latestDelta?.let { "较上次 ${formatSigned(it)} kWh" } ?: "暂无相邻读数"} · " +
                                            (latest?.let { formatFullDateTime(it.epoch) } ?: "尚未采集"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = content.copy(alpha = 0.76f),
                                )
                            }
                            BalancePill(balance, target.lowBalanceThreshold)
                        }
                        Spacer(Modifier.height(14.dp))
                        HorizontalDivider(color = content.copy(alpha = 0.16f))
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            DetailMetric(
                                label = "预计可用",
                                value =
                                    summary.estimatedDaysRemaining?.let {
                                        "${String.format(Locale.US, "%.1f", it)} 天"
                                    } ?: "—",
                                color = content,
                            )
                            DetailMetric(
                                label = "预测日均",
                                value = "${formatBalance(summary.averageDailyKwh)} kWh",
                                color = content,
                            )
                            DetailMetric(
                                label = "当前功率",
                                value = formatPowerKw(summary.latestPowerKw),
                                color = content,
                            )
                        }
                    }
                }
            }

            item(key = "actions") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = onRecharge,
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) {
                        Icon(Icons.Outlined.ShoppingCart, contentDescription = null)
                        Text(
                            "校园卡充值",
                            modifier = Modifier.padding(start = 8.dp),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenTable,
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.List, contentDescription = null)
                        Text(
                            "原始读数",
                            modifier = Modifier.padding(start = 8.dp),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            item(key = "range-filters", contentType = "filters") {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    DETAIL_DAY_FILTERS.forEach { (value, label) ->
                        AppFilterChip(
                            selected = days == value,
                            onClick = { days = value },
                            label = { Text(label) },
                        )
                    }
                }
            }

            item(key = "chart", contentType = "chart") {
                Panel {
                    SectionHeading(
                        title = "剩余电量趋势",
                        supportingText = "实线为历史读数，虚线按 EWMA 日耗推算，点按查看单点",
                    )
                    Spacer(Modifier.height(8.dp))
                    BalanceChart(
                        readings = filteredChart,
                        lowBalanceThreshold = target.lowBalanceThreshold,
                        forecastDailyUsage = summary.averageDailyKwh.takeIf { it > 0 },
                    )
                }
            }

            if (summary.daily.isNotEmpty()) {
                item(key = "daily-bar", contentType = "chart") {
                    Panel {
                        SectionHeading(
                            title = "每日用电分布",
                            supportingText = "近 7 日累计 ${formatBalance(summary.last7DaysConsumptionKwh)} kWh",
                        )
                        UsageBarChart(
                            daily = summary.daily,
                            maxDays = if (days in 1..30) maxOf(days, 7) else 14,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        )
                    }
                }
            }

            item(key = "metrics", contentType = "metrics") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MetricTile(
                            label = "今日已用电",
                            value = "${formatBalance(summary.todayConsumptionKwh)} kWh",
                            supportingText =
                                summary.yesterdayConsumptionKwh?.let {
                                    "昨日 ${formatBalance(it)} kWh"
                                } ?: "按有效区间推算",
                            modifier = Modifier.weight(1f),
                        )
                        MetricTile(
                            label = "昼夜均功率",
                            value = formatPowerKw(summary.daytimePowerKw),
                            supportingText = "夜间 ${formatPowerKw(summary.nighttimePowerKw)}",
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MetricTile(
                            label = "本周期已耗",
                            value = "${formatBalance(summary.consumptionSinceRechargeKwh)} kWh",
                            supportingText =
                                if (summary.rechargeCount > 0) {
                                    "距充值 ${summary.daysSinceRecharge ?: "—"} 天"
                                } else {
                                    "窗口内未见充值"
                                },
                            modifier = Modifier.weight(1f),
                        )
                        MetricTile(
                            label = "峰值日消耗",
                            value =
                                summary.peakDaily?.let {
                                    "${formatBalance(it.consumptionKwh)} kWh"
                                } ?: "—",
                            supportingText =
                                summary.peakDaily?.day?.format(DETAIL_SHORT_DAY)?.let {
                                    "$it · 峰 ${formatPowerKw(summary.peakPowerKw)}"
                                } ?: "均值 ${formatPowerKw(summary.averagePowerKw)}",
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            if (meterFields.isNotEmpty()) {
                item(key = "meter-fields", contentType = "meter-fields") {
                    Panel {
                        SectionHeading(title = "电表读数信息")
                        Spacer(Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            meterFields.forEach { (label, value) ->
                                KeyValueRow(label = label, value = value.ifBlank { "—" })
                            }
                        }
                    }
                }
            }

            item(key = "daily-usage-header", contentType = "section-header") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "每日消耗（近 ${dailyList.size} 天）",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    if (summary.averageDailyKwh > 0.01) {
                        StatusPill(
                            text = "日均 ${formatBalance(summary.averageDailyKwh)} kWh",
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }

            if (dailyList.isEmpty()) {
                item(key = "empty-daily", contentType = "empty") {
                    EmptyBlock("积累相邻读数后将按天汇总每日消耗")
                }
            } else {
                items(
                    items = dailyList,
                    key = { "daily-${it.day}" },
                    contentType = { "daily-usage" },
                ) { dayItem ->
                    DailyUsageRow(
                        item = dayItem,
                        today = today,
                        isHigh =
                            summary.averageDailyKwh > 0.01 &&
                                dayItem.consumptionKwh > summary.averageDailyKwh * 1.2,
                    )
                }
            }
        }
    }

    if (confirmDelete && target != null) {
        AlertDialog(
            onDismissRequest = { if (!deleting) confirmDelete = false },
            title = { Text("删除宿舍") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("删除 ${target.label} 的配置、历史读数和通知状态？")
                    if (deleting) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (deleteError.isNotBlank()) {
                        Text(
                            text = deleteError,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !deleting,
                    onClick = {
                        scope.launch {
                            deleting = true
                            deleteError = ""
                            try {
                                viewModel
                                    .deleteTarget(target)
                                    .onSuccess {
                                        confirmDelete = false
                                        onBack?.invoke()
                                    }
                                    .onFailure { deleteError = it.message ?: "删除失败" }
                            } finally {
                                deleting = false
                            }
                        }
                    },
                ) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(enabled = !deleting, onClick = { confirmDelete = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun DailyUsageRow(
    item: DailyUsage,
    today: LocalDate,
    isHigh: Boolean,
) {
    val dateLabel =
        buildString {
            append(item.day.format(DETAIL_SHORT_DAY))
            append(" · ")
            append(
                when (item.day) {
                    today -> "今天"
                    today.minusDays(1) -> "昨天"
                    else -> chineseWeekday(item.day.dayOfWeek)
                }
            )
        }
    val subText =
        buildString {
            append(item.averagePowerKw?.let { "均 ${formatPowerKw(it)}" } ?: "无有效功率")
            if (item.coveredSeconds in 1L..(18L * 3_600L)) {
                append(" · 统计 ${String.format(Locale.US, "%.1f", item.coveredSeconds / 3_600.0)}h")
            }
            if (item.rechargeKwh > 0.01) {
                append(" · 充值 +${formatBalance(item.rechargeKwh)} kWh")
            }
        }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface,
        border =
            BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = dateLabel,
                    style =
                        MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                )
                Text(
                    text = subText,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color =
                        if (item.rechargeKwh > 0.01) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "${formatBalance(item.consumptionKwh)} kWh",
                    style =
                        MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                    color =
                        if (isHigh) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    maxLines = 1,
                )
                item.endBalance?.let { bal ->
                    Text(
                        text = "期末余 ${formatBalance(bal)} kWh",
                        style =
                            MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private fun chineseWeekday(dayOfWeek: DayOfWeek): String =
    when (dayOfWeek) {
        DayOfWeek.MONDAY -> "周一"
        DayOfWeek.TUESDAY -> "周二"
        DayOfWeek.WEDNESDAY -> "周三"
        DayOfWeek.THURSDAY -> "周四"
        DayOfWeek.FRIDAY -> "周五"
        DayOfWeek.SATURDAY -> "周六"
        DayOfWeek.SUNDAY -> "周日"
    }

@Composable
private fun DetailMetric(label: String, value: String, color: Color) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = color.copy(alpha = 0.72f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
            color = color,
        )
    }
}
