package com.micov.wxxyshall.ui.screens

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
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.micov.wxxyshall.domain.Target
import com.micov.wxxyshall.ui.AppViewModel
import com.micov.wxxyshall.ui.components.BalanceChart
import com.micov.wxxyshall.ui.components.BalancePill
import com.micov.wxxyshall.ui.components.EmptyBlock
import com.micov.wxxyshall.ui.components.PageTopBar
import com.micov.wxxyshall.ui.components.formatBalance
import com.micov.wxxyshall.ui.components.formatFullDateTime
import kotlinx.coroutines.launch

private val DETAIL_DAY_FILTERS = listOf(1 to "1天", 3 to "3天", 7 to "7天", 30 to "30天", 0 to "全部")

@Composable
fun RoomDetailScreen(
    viewModel: AppViewModel,
    target: Target?,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onRecharge: () -> Unit,
    onOpenTable: () -> Unit,
) {
    val recentReadingLimit by viewModel.recentReadingLimit.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var confirmDelete by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            PageTopBar(
                title = target?.label ?: "宿舍详情",
                onBack = onBack,
                actions = {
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
        val flow = remember(target.key) { viewModel.readings(target.key) }
        val readings by flow.collectAsStateWithLifecycle(emptyList())
        val latestMap by viewModel.latestReadings.collectAsStateWithLifecycle()
        val latest = latestMap[target.key]
        var days by rememberSaveable(target.key) { mutableIntStateOf(0) }
        val cutoff =
            remember(days) {
                if (days > 0) System.currentTimeMillis() / 1000 - days * 86_400L else 0L
            }
        val visibleReadings =
            remember(readings, cutoff) {
                if (cutoff == 0L) readings else readings.filter { it.epoch >= cutoff }
            }
        val chartFlow = remember(target.key, days) { viewModel.chartReadings(target.key, days) }
        val chartReadings by chartFlow.collectAsStateWithLifecycle(emptyList())
        val summaryFlow = remember(target.key, days) { viewModel.readingSummary(target.key, days) }
        val summary by
            summaryFlow.collectAsStateWithLifecycle(
                com.micov.wxxyshall.domain.ReadingTableSummary(0, null, null, null, null)
            )
        val recentReadings =
            remember(visibleReadings, recentReadingLimit) {
                visibleReadings.takeLast(recentReadingLimit).reversed()
            }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "hero", contentType = "hero") {
                Row(
                    modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "${formatBalance(latest?.surplusCharge)} kWh",
                            style = MaterialTheme.typography.headlineMedium,
                        )
                        Text(
                            text = formatFullDateTime(latest?.epoch ?: 0),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    BalancePill(latest?.surplusCharge, target.lowBalanceThreshold)
                }
            }
            item(key = "range-filters", contentType = "filters") {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DETAIL_DAY_FILTERS.forEach { (value, label) ->
                        FilterChip(
                            selected = days == value,
                            onClick = { days = value },
                            label = { Text(label) },
                        )
                    }
                }
            }
            item(key = "chart", contentType = "chart") {
                Card(
                    colors =
                        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(
                            text = "剩余电量曲线",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics { heading() },
                        )
                        Spacer(Modifier.height(8.dp))
                        Text("按所选时间范围聚合，最多展示 500 个采样点", style = MaterialTheme.typography.bodySmall)
                        BalanceChart(
                            readings = chartReadings,
                            lowBalanceThreshold = target.lowBalanceThreshold,
                        )
                    }
                }
            }
            item(key = "metrics", contentType = "metrics") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Metric("采样点", summary.sampleCount.toString(), Modifier.weight(1f))
                    Metric(
                        label = "总用电量",
                        value = latest?.totalUsage?.let { "${formatBalance(it)} kWh" } ?: "—",
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            item(key = "recharge-btn", contentType = "action") {
                Button(onClick = onRecharge, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.ShoppingCart, contentDescription = null)
                    Text("校园卡充值", modifier = Modifier.padding(start = 8.dp))
                }
            }
            item(key = "recent-header", contentType = "section-header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "最近读数",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    TextButton(onClick = onOpenTable) {
                        Icon(Icons.AutoMirrored.Outlined.List, contentDescription = null)
                        Text("完整数据", modifier = Modifier.padding(start = 6.dp))
                    }
                }
            }
            if (recentReadings.isEmpty()) {
                item(key = "empty-readings", contentType = "empty") { EmptyBlock("当前范围内暂无读数") }
            } else {
                items(
                    items = recentReadings,
                    key = { reading -> reading.id.takeIf { it > 0 } ?: reading.epoch },
                    contentType = { "reading-row" },
                ) { reading ->
                    Card(
                        colors =
                            CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surface
                            ),
                        modifier = Modifier.semantics(mergeDescendants = true) {},
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = formatFullDateTime(reading.epoch),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "${formatBalance(reading.surplusCharge)} kWh",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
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
                    if (deleting) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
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
                                        onBack()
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
private fun Metric(label: String, value: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.semantics(mergeDescendants = true) {},
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
            ),
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(
                text = label,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            Text(text = value, style = MaterialTheme.typography.titleLarge)
        }
    }
}
