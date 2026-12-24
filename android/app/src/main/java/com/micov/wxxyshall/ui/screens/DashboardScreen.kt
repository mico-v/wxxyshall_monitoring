package com.micov.wxxyshall.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import com.micov.wxxyshall.domain.Reading
import com.micov.wxxyshall.domain.Target
import com.micov.wxxyshall.domain.UsageSummary
import com.micov.wxxyshall.domain.normalizeHexColor
import com.micov.wxxyshall.ui.AppViewModel
import com.micov.wxxyshall.ui.components.EmptyBlock
import com.micov.wxxyshall.ui.components.InfoBanner
import com.micov.wxxyshall.ui.components.PageTopBar
import com.micov.wxxyshall.ui.components.StatusPill
import com.micov.wxxyshall.ui.components.formatBalance
import com.micov.wxxyshall.ui.components.formatRelativeTime
import com.micov.wxxyshall.ui.theme.DormThemeOverride
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

@Composable
fun DashboardScreen(
    viewModel: AppViewModel,
    onRoom: (Target) -> Unit,
    onAdd: () -> Unit,
    onRecharge: (Target) -> Unit = {},
    onHistory: (Target) -> Unit = {},
) {
    val targets by viewModel.targets.collectAsStateWithLifecycle()
    val latest by viewModel.latestReadings.collectAsStateWithLifecycle()
    val session by viewModel.session.collectAsStateWithLifecycle()
    val work by viewModel.collectionWork.collectAsStateWithLifecycle()
    val collection by viewModel.collectionStatus.collectAsStateWithLifecycle()
    val gridMode by viewModel.dashboardGridMode.collectAsStateWithLifecycle()
    val activeWork = remember(work) { work.firstOrNull { !it.state.isFinished } }
    val now by
        produceState(System.currentTimeMillis()) {
            while (true) {
                delay(60_000)
                value = System.currentTimeMillis()
            }
        }
    val staleKeys =
        remember(targets, latest, now) {
            val nowSec = now / 1_000L
            targets
                .filter { target ->
                    val reading = latest[target.key]
                    reading == null ||
                        nowSec - reading.epoch > maxOf(30 * 60L, target.pollIntervalMinutes * 120L)
                }
                .mapTo(HashSet()) { it.key }
        }
    val staleCount = staleKeys.size
    val lowCount =
        remember(targets, latest) {
            targets.count { target ->
                val value = latest[target.key]?.surplusCharge
                value != null && value <= target.lowBalanceThreshold
            }
        }

    Scaffold(
        topBar = {
            PageTopBar(
                title = "我的宿舍",
                subtitle =
                    if (targets.isEmpty()) {
                        "添加宿舍开始本地电费监控"
                    } else {
                        buildString {
                            append("共 ${targets.size} 间宿舍")
                            when {
                                lowCount > 0 -> append(" · $lowCount 间余额偏低")
                                staleCount > 0 -> append(" · $staleCount 间待更新")
                                else -> append(" · 余额均正常")
                            }
                        }
                    },
                actions = {
                    if (targets.size >= 2) {
                        TextButton(
                            onClick = { viewModel.setDashboardGridMode(!gridMode) },
                            modifier = Modifier.semantics { contentDescription = "切换首页卡片布局" },
                        ) {
                            Text(
                                text = if (gridMode) "列表" else "双列",
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                    IconButton(
                        onClick = viewModel::collectNow,
                        enabled = session != null && activeWork == null,
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "立即采集全部宿舍")
                    }
                },
            )
        }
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
                            TextButton(onClick = viewModel::requestLogin) {
                                Text("登录", maxLines = 1, softWrap = false)
                            }
                        },
                    )
                }
            }
            if (activeWork != null || collection.failed > 0 || collection.error.isNotBlank()) {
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
            if (lowCount > 0 && targets.size >= 2) {
                item(key = "low-summary") {
                    InfoBanner(
                        text = "$lowCount / ${targets.size} 间宿舍余额低于警戒值，点击卡片查看详情与充值",
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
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
                    AddDormCard(compact = false, onClick = onAdd)
                }
            } else if (gridMode) {
                val entries: List<Target?> = targets + listOf(null)
                val rows = entries.chunked(2)
                items(
                    count = rows.size,
                    key = { rowIndex ->
                        "row-" + rows[rowIndex].joinToString("-") { it?.key ?: "add" }
                    },
                    contentType = { "dorm-grid-row" },
                ) { rowIndex ->
                    val pair = rows[rowIndex]
                    Row(
                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        pair.forEach { entry ->
                            if (entry != null) {
                                val summaryFlow =
                                    remember(entry.key) { viewModel.usageSummary(entry.key, 14) }
                                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                    DormThemeOverride(entry.colorHex) {
                                        DormOverviewCard(
                                            target = entry,
                                            reading = latest[entry.key],
                                            summaryFlow = summaryFlow,
                                            stale = entry.key in staleKeys,
                                            nowMillis = now,
                                            compact = true,
                                            onClick = { onRoom(entry) },
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                            } else {
                                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                    AddDormCard(
                                        compact = true,
                                        onClick = onAdd,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        }
                        if (pair.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            } else {
                items(
                    items = targets,
                    key = { it.key },
                    contentType = { "dorm-list-card" },
                ) { target ->
                    val summaryFlow =
                        remember(target.key) { viewModel.usageSummary(target.key, 14) }
                    DormThemeOverride(target.colorHex) {
                        DormOverviewCard(
                            target = target,
                            reading = latest[target.key],
                            summaryFlow = summaryFlow,
                            stale = target.key in staleKeys,
                            nowMillis = now,
                            compact = false,
                            onClick = { onRoom(target) },
                        )
                    }
                }
                item(key = "add-dorm-card", contentType = "add-dorm") {
                    AddDormCard(compact = false, onClick = onAdd)
                }
            }
        }
    }
}

@Composable
private fun DormOverviewCard(
    target: Target,
    reading: Reading?,
    summaryFlow: StateFlow<UsageSummary>,
    stale: Boolean,
    nowMillis: Long,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val summary by summaryFlow.collectAsStateWithLifecycle()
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
    val badgeText =
        when {
            balance == null -> "待采集"
            critical -> "已欠费"
            low -> "偏低"
            stale -> "待更"
            else -> "正常"
        }
    val dormHex = normalizeHexColor(target.colorHex)
    val runwayFraction =
        summary.estimatedDaysRemaining
            ?.div(30.0)
            ?.coerceIn(0.05, 1.0)
            ?.toFloat()
            ?: 0.05f
    val locationText =
        if (compact) "${target.building} ${target.room}"
        else "${target.campus} · ${target.building} ${target.room}"
    val footText =
        summary.estimatedDaysRemaining?.let { days ->
            "预计 ${String.format(Locale.US, "%.1f", days)} 天"
        } ?: (reading?.let { formatRelativeTime(it.epoch, nowMillis) } ?: "等待采集")

    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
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
        Column(
            modifier =
                Modifier.fillMaxWidth()
                    .padding(horizontal = if (compact) 14.dp else 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (dormHex != null) {
                    Box(
                        modifier =
                            Modifier.size(8.dp)
                                .background(Color(0xFF000000L or dormHex.toLong(16)), CircleShape)
                    )
                }
                Text(
                    text = target.label,
                    style =
                        if (compact) MaterialTheme.typography.titleSmall
                        else MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                StatusPill(
                    text = badgeText,
                    containerColor = content.copy(alpha = 0.14f),
                    contentColor = content,
                )
            }

            Text(
                text = locationText,
                style = MaterialTheme.typography.labelSmall,
                color = content.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = formatBalance(balance),
                    style =
                        (if (compact) MaterialTheme.typography.headlineMedium
                            else MaterialTheme.typography.displaySmall)
                            .copy(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "kWh",
                    modifier = Modifier.padding(start = 5.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = content.copy(alpha = 0.74f),
                )
            }

            if (compact) {
                Spacer(Modifier.weight(1f))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = footText,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = content.copy(alpha = 0.80f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (!compact) {
                    Text(
                        text = reading?.let { formatRelativeTime(it.epoch, nowMillis) } ?: "未采集",
                        style = MaterialTheme.typography.labelSmall,
                        color = content.copy(alpha = 0.70f),
                        maxLines = 1,
                    )
                }
            }

            Box(
                Modifier.fillMaxWidth()
                    .height(5.dp)
                    .background(content.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
            ) {
                Box(
                    Modifier.fillMaxWidth(runwayFraction)
                        .height(5.dp)
                        .background(content.copy(alpha = 0.65f), RoundedCornerShape(999.dp))
                )
            }
        }
    }
}

@Composable
private fun AddDormCard(
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.primary,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        if (compact) {
            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Add, contentDescription = null)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "添加宿舍",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "新增监控房间",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(38.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Add, contentDescription = null)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "添加宿舍",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "新增校区、楼栋与房间进行余额监控",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
