package com.micov.wxxyshall.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import com.micov.wxxyshall.domain.Reading
import com.micov.wxxyshall.domain.Target
import com.micov.wxxyshall.domain.UsageAnalytics
import com.micov.wxxyshall.domain.UsageSummary
import com.micov.wxxyshall.ui.AppViewModel
import com.micov.wxxyshall.ui.components.AppFilterChip
import com.micov.wxxyshall.ui.components.BalanceChart
import com.micov.wxxyshall.ui.components.BalancePill
import com.micov.wxxyshall.ui.components.DotSeparator
import com.micov.wxxyshall.ui.components.EmptyBlock
import com.micov.wxxyshall.ui.components.InfoBanner
import com.micov.wxxyshall.ui.components.MetricTile
import com.micov.wxxyshall.ui.components.PageTopBar
import com.micov.wxxyshall.ui.components.Panel
import com.micov.wxxyshall.ui.components.SectionHeading
import com.micov.wxxyshall.ui.components.StatusPill
import com.micov.wxxyshall.ui.components.UsageBarChart
import com.micov.wxxyshall.ui.components.formatBalance
import com.micov.wxxyshall.ui.components.formatDateTime
import com.micov.wxxyshall.ui.components.formatSigned
import com.micov.wxxyshall.ui.components.formatTime
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

private val POWER_OFF_FORMATTER = DateTimeFormatter.ofPattern("M月d日")
private val BALANCE_DAY_FILTERS = listOf(7 to "7天", 30 to "30天", 90 to "90天", 0 to "全部")
private val ENERGY_DAY_FILTERS = listOf(7 to "近7天", 14 to "近14天", 30 to "近30天")

@Composable
fun DashboardScreen(
    viewModel: AppViewModel,
    onRoom: (Target) -> Unit,
    onRecharge: (Target) -> Unit,
    onHistory: (Target) -> Unit,
    onAdd: () -> Unit,
) {
    val targets by viewModel.targets.collectAsStateWithLifecycle()
    val latest by viewModel.latestReadings.collectAsStateWithLifecycle()
    val session by viewModel.session.collectAsStateWithLifecycle()
    val work by viewModel.collectionWork.collectAsStateWithLifecycle()
    val collection by viewModel.collectionStatus.collectAsStateWithLifecycle()
    val activeWork = work.firstOrNull { !it.state.isFinished }
    var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }
    var balanceDays by rememberSaveable { mutableIntStateOf(30) }
    var energyDays by rememberSaveable { mutableIntStateOf(14) }
    val selected =
        remember(targets, selectedKey) {
            targets.firstOrNull { it.key == selectedKey } ?: targets.firstOrNull()
        }
    LaunchedEffect(targets, selected?.key) {
        if (selected?.key != selectedKey) selectedKey = selected?.key
    }
    val lookbackDays = if (balanceDays == 0) 0 else maxOf(balanceDays, 30)
    val chartFlow =
        remember(selected?.key, lookbackDays) {
            selected?.let { viewModel.chartReadings(it.key, lookbackDays) }
        }
    val emptyFlow = remember { MutableStateFlow(emptyList<Reading>()) }
    val analyticsReadings by (chartFlow ?: emptyFlow).collectAsStateWithLifecycle()
    val currentReading = selected?.let { latest[it.key] }
    val summary =
        remember(analyticsReadings, currentReading?.surplusCharge) {
            UsageAnalytics.summarize(analyticsReadings, currentReading?.surplusCharge)
        }
    val visibleReadings =
        remember(analyticsReadings, balanceDays) {
            if (balanceDays == 0) {
                analyticsReadings
            } else {
                val cutoff = System.currentTimeMillis() / 1000 - balanceDays * 86_400L
                analyticsReadings.filter { it.epoch >= cutoff }
            }
        }
    val now by
        produceState(System.currentTimeMillis()) {
            while (true) {
                delay(60_000)
                value = System.currentTimeMillis()
            }
        }
    fun stale(target: Target): Boolean =
        latest[target.key]?.let {
            now / 1000 - it.epoch > maxOf(30 * 60L, target.pollIntervalMinutes * 120L)
        } ?: true
    val staleCount = targets.count(::stale)
    val lowCount =
        remember(targets, latest) {
            targets.count { target ->
                val value = latest[target.key]?.surplusCharge
                value != null && value <= target.lowBalanceThreshold
            }
        }
    val pendingCount = targets.count { latest[it.key]?.surplusCharge == null }
    val selectedStale = selected?.let(::stale) ?: false
    val recentReadings =
        remember(analyticsReadings) { analyticsReadings.takeLast(4).reversed() }
    val recentDailyTotal =
        remember(summary.daily, energyDays) {
            summary.daily.takeLast(energyDays).sumOf { it.consumptionKwh }
        }
    val highUsageDays =
        remember(summary.daily, energyDays) {
            val visible = summary.daily.takeLast(energyDays)
            val average =
                visible.map { it.consumptionKwh }.average().takeIf { it.isFinite() } ?: 0.0
            visible.count { it.consumptionKwh > average * 1.15 }
        }

    Scaffold(
        topBar = {
            PageTopBar(
                title = "我的宿舍",
                subtitle =
                    selected?.let {
                        "${it.campus} · ${it.building} ${it.room} · " +
                            (currentReading?.let { reading ->
                                "更新于 ${formatTime(reading.epoch)}"
                            } ?: "等待首次采集")
                    } ?: "添加宿舍开始长期监控",
                actions = {
                    IconButton(onClick = onAdd) {
                        Icon(Icons.Outlined.Add, contentDescription = "添加宿舍")
                    }
                    IconButton(
                        onClick = viewModel::collectNow,
                        enabled = session != null && activeWork == null,
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "立即采集全部宿舍")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (session == null) {
                item(key = "offline") {
                    InfoBanner(
                        text = "离线模式：本机历史仍可查看；采集、订单和充值需要登录。",
                        action = {
                            TextButton(onClick = viewModel::requestLogin) { Text("登录") }
                        },
                    )
                }
            }
            if (activeWork != null || collection.finishedAt > 0) {
                item(key = "collection-status") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (activeWork?.state == WorkInfo.State.RUNNING) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        InfoBanner(
                            text =
                                when (activeWork?.state) {
                                    WorkInfo.State.RUNNING -> "正在采集全部宿舍，请稍候"
                                    WorkInfo.State.ENQUEUED,
                                    WorkInfo.State.BLOCKED -> "采集已排队，等待网络或系统调度"
                                    else -> "最近采集：成功 ${collection.success}，失败 ${collection.failed}"
                                },
                            containerColor =
                                if (collection.error.isNotBlank()) {
                                    MaterialTheme.colorScheme.errorContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                },
                            contentColor =
                                if (collection.error.isNotBlank()) {
                                    MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                        )
                        if (collection.error.isNotBlank()) {
                            Text(
                                collection.error,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
            if (targets.isEmpty()) {
                item(key = "empty") {
                    EmptyBlock(
                        text = "还没有监控宿舍",
                        supportingText = "添加校区、楼栋和房间后，后台会按设定周期采集余额。",
                    )
                }
                item(key = "empty-add") {
                    Button(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.Add, contentDescription = null)
                        Text("添加宿舍", modifier = Modifier.padding(start = 8.dp))
                    }
                }
            } else {
                item(key = "room-switcher", contentType = "room-switcher") {
                    RoomSwitcher(
                        targets = targets,
                        selected = selected,
                        latest = latest,
                        onSelect = { selectedKey = it.key },
                    )
                }
                if (targets.size > 1) {
                    item(key = "portfolio-summary") {
                        val message =
                            when {
                                lowCount > 0 -> "$lowCount / ${targets.size} 间宿舍余额偏低，可切换宿舍查看详情"
                                staleCount > 0 -> "$staleCount 间宿舍数据待更新，当前状态可能不是最新"
                                pendingCount > 0 -> "${targets.size - pendingCount} 间已采集，$pendingCount 间待首次采集"
                                else -> "全部 ${targets.size} 间宿舍余额正常"
                            }
                        InfoBanner(
                            text = message,
                            containerColor =
                                if (lowCount > 0) {
                                    MaterialTheme.colorScheme.tertiaryContainer
                                } else {
                                    MaterialTheme.colorScheme.primaryContainer
                                },
                            contentColor =
                                if (lowCount > 0) {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                },
                        )
                    }
                }
                selected?.let { target ->
                    item(key = "hero-${target.key}", contentType = "hero") {
                        BalanceHero(
                            target = target,
                            reading = currentReading,
                            summary = summary,
                            stale = selectedStale,
                            onClick = { onRoom(target) },
                        )
                    }
                    item(key = "quick-actions-${target.key}") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = { onRecharge(target) },
                                modifier = Modifier.weight(1f).height(48.dp),
                            ) {
                                Icon(Icons.Outlined.ShoppingCart, contentDescription = null)
                                Text("校园卡充值", modifier = Modifier.padding(start = 8.dp))
                            }
                            OutlinedButton(
                                onClick = { onHistory(target) },
                                modifier = Modifier.weight(1f).height(48.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.List, contentDescription = null)
                                Text("历史明细", modifier = Modifier.padding(start = 8.dp))
                            }
                        }
                    }
                    item(key = "metrics-${target.key}") {
                        MetricsGrid(target = target, summary = summary)
                    }
                    item(key = "forecast-${target.key}", contentType = "chart") {
                        Panel {
                            SectionHeading(
                                title = "电量余额与续航预测",
                                supportingText =
                                    if (summary.averageDailyKwh > 0) {
                                        "按近 14 日读数推算，日均 ${formatBalance(summary.averageDailyKwh)} kWh"
                                    } else {
                                        "积累更多读数后生成日耗和耗尽预测"
                                    },
                                action = {
                                    StatusPill(
                                        text = "算法推算",
                                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                },
                            )
                            Spacer(Modifier.height(8.dp))
                            RangeChips(
                                options = BALANCE_DAY_FILTERS,
                                selected = balanceDays,
                                onSelected = { balanceDays = it },
                            )
                            Spacer(Modifier.height(6.dp))
                            BalanceChart(
                                readings = visibleReadings,
                                lowBalanceThreshold = target.lowBalanceThreshold,
                                forecastDailyUsage = summary.averageDailyKwh.takeIf { it > 0 },
                            )
                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 10.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                            )
                            ForecastMetrics(summary = summary)
                        }
                    }
                    item(key = "usage-${target.key}", contentType = "chart") {
                        Panel {
                            SectionHeading(
                                title = "每日用电能耗",
                                supportingText =
                                    if (summary.daily.isEmpty()) {
                                        "至少需要两条有效读数"
                                    } else {
                                        "近 $energyDays 天累计 ${formatBalance(recentDailyTotal)} kWh"
                                    },
                                action = {
                                    StatusPill(
                                        text =
                                            if (highUsageDays > 0) {
                                                "$highUsageDays 天偏高"
                                            } else {
                                                "负载平稳"
                                            },
                                        containerColor =
                                            if (highUsageDays > 0) {
                                                MaterialTheme.colorScheme.tertiaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainerHigh
                                            },
                                        contentColor =
                                            if (highUsageDays > 0) {
                                                MaterialTheme.colorScheme.onTertiaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                    )
                                },
                            )
                            Spacer(Modifier.height(8.dp))
                            RangeChips(
                                options = ENERGY_DAY_FILTERS,
                                selected = energyDays,
                                onSelected = { energyDays = it },
                            )
                            UsageBarChart(
                                daily = summary.daily,
                                maxDays = energyDays,
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            )
                        }
                    }
                    item(key = "recent-${target.key}", contentType = "recent") {
                        Panel {
                            SectionHeading(
                                title = "最近电表采样",
                                action = {
                                    TextButton(onClick = { onHistory(target) }) {
                                        Text("全部明细")
                                    }
                                },
                            )
                            if (recentReadings.isEmpty()) {
                                Text(
                                    "暂无采样记录",
                                    modifier = Modifier.padding(top = 12.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                recentReadings.forEachIndexed { index, reading ->
                                    if (index > 0) {
                                        HorizontalDivider(
                                            color =
                                                MaterialTheme.colorScheme.outlineVariant.copy(
                                                    alpha = 0.55f
                                                )
                                        )
                                    }
                                    RecentReadingRow(
                                        reading = reading,
                                        previous = recentReadings.getOrNull(index + 1),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RoomSwitcher(
    targets: List<Target>,
    selected: Target?,
    latest: Map<String, Reading>,
    onSelect: (Target) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        targets.forEach { target ->
            val low =
                latest[target.key]?.surplusCharge?.let {
                    it <= target.lowBalanceThreshold
                } == true
            AppFilterChip(
                selected = target.key == selected?.key,
                onClick = { onSelect(target) },
                label = {
                    Text(
                        text = if (low) "${target.label} · 偏低" else target.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
}

@Composable
private fun BalanceHero(
    target: Target,
    reading: Reading?,
    summary: UsageSummary,
    stale: Boolean,
    onClick: () -> Unit,
) {
    val balance = reading?.surplusCharge
    val critical = balance != null && balance <= 0.0
    val low = balance != null && balance <= target.lowBalanceThreshold
    val container =
        when {
            critical -> MaterialTheme.colorScheme.errorContainer
            low -> MaterialTheme.colorScheme.tertiaryContainer
            balance == null || stale -> MaterialTheme.colorScheme.surfaceContainerHigh
            else -> MaterialTheme.colorScheme.primaryContainer
        }
    val content =
        when {
            critical -> MaterialTheme.colorScheme.onErrorContainer
            low -> MaterialTheme.colorScheme.onTertiaryContainer
            balance == null || stale -> MaterialTheme.colorScheme.onSurface
            else -> MaterialTheme.colorScheme.onPrimaryContainer
        }
    val runwayFraction =
        summary.estimatedDaysRemaining
            ?.div(30.0)
            ?.coerceIn(0.04, 1.0)
            ?.toFloat()
            ?: 0.04f
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        shape = MaterialTheme.shapes.large,
        color = container,
        contentColor = content,
        border =
            if (balance == null || stale) {
                BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            } else {
                null
            },
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = target.label,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${target.campus} · ${target.building} ${target.room}",
                        style = MaterialTheme.typography.labelSmall,
                        color = content.copy(alpha = 0.76f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = formatBalance(balance),
                            style = MaterialTheme.typography.displaySmall,
                            maxLines = 1,
                        )
                        Text(
                            text = "kWh",
                            modifier = Modifier.padding(start = 8.dp, bottom = 5.dp),
                            style = MaterialTheme.typography.titleSmall,
                            color = content.copy(alpha = 0.76f),
                        )
                    }
                    Text(
                        text =
                            buildString {
                                append(
                                    summary.latestDelta?.let {
                                        "较上次 ${formatSigned(it)} kWh"
                                    } ?: "等待下一条读数计算变化"
                                )
                                append(" · ")
                                append(
                                    reading?.let { "更新于 ${formatTime(it.epoch)}" }
                                        ?: "尚未采集"
                                )
                            },
                        style = MaterialTheme.typography.labelSmall,
                        color = content.copy(alpha = 0.76f),
                    )
                }
                BalancePill(
                    value = balance,
                    threshold = target.lowBalanceThreshold,
                    stale = stale,
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text =
                        summary.estimatedDaysRemaining?.let {
                            "预计可用 ${String.format(Locale.US, "%.1f", it)} 天" +
                                summary.projectedEmptyEpoch
                                    ?.let { epoch ->
                                        val date =
                                            Instant.ofEpochSecond(epoch)
                                                .atZone(ZoneId.systemDefault())
                                                .format(POWER_OFF_FORMATTER)
                                        " · 约 $date 耗尽"
                                    }
                                    .orEmpty()
                        } ?: "累计更多读数后可预测续航",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium,
                    color = content.copy(alpha = 0.82f),
                    maxLines = 2,
                )
                Text(
                    "警戒 ${formatBalance(target.lowBalanceThreshold)} kWh",
                    style = MaterialTheme.typography.labelSmall,
                    color = content.copy(alpha = 0.82f),
                )
            }
            Spacer(Modifier.height(6.dp))
            Box(
                Modifier.fillMaxWidth()
                    .height(6.dp)
                    .background(content.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
            ) {
                Box(
                    Modifier.fillMaxWidth(runwayFraction)
                        .height(6.dp)
                        .background(content.copy(alpha = 0.68f), RoundedCornerShape(999.dp))
                )
            }
        }
    }
}

@Composable
private fun MetricsGrid(target: Target, summary: UsageSummary) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricTile(
                label = "今日已用电",
                value = "${formatBalance(summary.todayConsumptionKwh)} kWh",
                supportingText = "按相邻读数推算",
                modifier = Modifier.weight(1f),
            )
            MetricTile(
                label = "算法日均耗电",
                value = "${formatBalance(summary.averageDailyKwh)} kWh",
                supportingText = "近 14 日有效区间",
                modifier = Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MetricTile(
                label = "当前推算功率",
                value = summary.latestPowerKw?.let {
                    "${String.format(Locale.US, "%.2f", it)} kW"
                } ?: "—",
                supportingText = "每 ${target.pollIntervalMinutes} 分钟采集",
                modifier = Modifier.weight(1f),
            )
            MetricTile(
                label = "距上次充值",
                value = summary.daysSinceRecharge?.let { "$it 天" } ?: "暂无记录",
                supportingText =
                    if (summary.lastRechargeEpoch != null) {
                        "本周期已耗 ${formatBalance(summary.consumptionSinceRechargeKwh)} kWh"
                    } else {
                        "现有读数未发现充值跳变"
                    },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun RangeChips(options: List<Pair<Int, String>>, selected: Int, onSelected: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        options.forEach { (value, label) ->
            AppFilterChip(
                selected = selected == value,
                onClick = { onSelected(value) },
                label = { Text(label) },
            )
        }
    }
}

@Composable
private fun ForecastMetrics(summary: UsageSummary) {
    val visibleDaily = summary.daily.takeLast(30)
    val minBalance = visibleDaily.mapNotNull { it.endBalance }.minOrNull()
    val maxBalance = visibleDaily.mapNotNull { it.endBalance }.maxOrNull()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        ForecastMetric("区间最高", maxBalance?.let { "${formatBalance(it)} kWh" } ?: "—")
        ForecastMetric("区间最低", minBalance?.let { "${formatBalance(it)} kWh" } ?: "—")
        ForecastMetric(
            "预计耗尽",
            summary.projectedEmptyEpoch?.let { epoch ->
                Instant.ofEpochSecond(epoch)
                    .atZone(ZoneId.systemDefault())
                    .format(POWER_OFF_FORMATTER)
            } ?: "—",
        )
    }
}

@Composable
private fun ForecastMetric(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = value, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun RecentReadingRow(reading: Reading, previous: Reading?) {
    val delta =
        if (previous?.surplusCharge != null && reading.surplusCharge != null) {
            reading.surplusCharge - previous.surplusCharge
        } else {
            null
        }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = formatDateTime(reading.epoch),
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "电表累计 ${formatBalance(reading.totalUsage)} kWh",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(6.dp))
                DotSeparator()
                Spacer(Modifier.width(6.dp))
                Text(
                    text = delta?.let { formatSigned(it) } ?: "—",
                    style = MaterialTheme.typography.labelSmall,
                    color =
                        when {
                            delta == null -> MaterialTheme.colorScheme.onSurfaceVariant
                            delta > 0 -> MaterialTheme.colorScheme.primary
                            delta < 0 -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                )
            }
        }
        Text(
            text = "${formatBalance(reading.surplusCharge)} kWh",
            style = MaterialTheme.typography.titleSmall,
        )
    }
}
