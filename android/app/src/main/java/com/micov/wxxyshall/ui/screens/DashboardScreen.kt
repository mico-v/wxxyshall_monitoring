package com.micov.wxxyshall.ui.screens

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import com.micov.wxxyshall.domain.Target
import com.micov.wxxyshall.ui.AppViewModel
import com.micov.wxxyshall.ui.components.BalancePill
import com.micov.wxxyshall.ui.components.EmptyBlock
import com.micov.wxxyshall.ui.components.PageTopBar
import com.micov.wxxyshall.ui.components.formatBalance
import com.micov.wxxyshall.ui.components.formatDateTime
import kotlinx.coroutines.delay

@Composable
fun DashboardScreen(viewModel: AppViewModel, onRoom: (Target) -> Unit, onAdd: () -> Unit) {
    val targets by viewModel.targets.collectAsStateWithLifecycle()
    val latest by viewModel.latestReadings.collectAsStateWithLifecycle()
    val session by viewModel.session.collectAsStateWithLifecycle()
    val work by viewModel.collectionWork.collectAsStateWithLifecycle()
    val collection by viewModel.collectionStatus.collectAsStateWithLifecycle()
    val activeWork = work.firstOrNull { !it.state.isFinished }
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
    val staleCount = targets.count { stale(it) }
    val lowCount =
        remember(targets, latest) {
            targets.count { target ->
                val value = latest[target.key]?.surplusCharge
                value != null && value <= target.lowBalanceThreshold
            }
        }
    val pendingCount =
        remember(targets, latest) {
            targets.count { target -> latest[target.key]?.surplusCharge == null }
        }

    Scaffold(
        topBar = {
            PageTopBar(
                title = "宿舍电费",
                actions = {
                    IconButton(
                        onClick = viewModel::collectNow,
                        enabled = session != null && activeWork == null,
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "立即采集全部宿舍")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAdd,
                icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                text = { Text("添加宿舍") },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (session == null) {
                item(key = "offline") {
                    Text("离线模式：本机历史仍可查看；采集、订单和充值需要登录。")
                    TextButton(onClick = viewModel::requestLogin) { Text("登录学校账号") }
                }
            }
            if (activeWork != null || collection.finishedAt > 0) {
                item(key = "collection-status") {
                    if (activeWork?.state == WorkInfo.State.RUNNING)
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(
                        when (activeWork?.state) {
                            WorkInfo.State.RUNNING -> "正在采集，请稍候"
                            WorkInfo.State.ENQUEUED,
                            WorkInfo.State.BLOCKED -> "采集已排队，等待网络或系统调度"
                            else -> "最近采集：成功 ${collection.success}，失败 ${collection.failed}"
                        }
                    )
                    if (collection.error.isNotBlank())
                        Text(collection.error, color = MaterialTheme.colorScheme.error)
                }
            }
            item(key = "summary-banner", contentType = "banner") {
                val containerColor =
                    when {
                        lowCount > 0 -> MaterialTheme.colorScheme.errorContainer
                        targets.isEmpty() || pendingCount == targets.size ->
                            MaterialTheme.colorScheme.surfaceVariant
                        else -> MaterialTheme.colorScheme.primaryContainer
                    }
                val contentColor =
                    when {
                        lowCount > 0 -> MaterialTheme.colorScheme.onErrorContainer
                        targets.isEmpty() || pendingCount == targets.size ->
                            MaterialTheme.colorScheme.onSurfaceVariant
                        else -> MaterialTheme.colorScheme.onPrimaryContainer
                    }
                Surface(
                    color = containerColor,
                    contentColor = contentColor,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.semantics(mergeDescendants = true) {},
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(
                            text =
                                when {
                                    targets.isEmpty() -> "尚未添加宿舍"
                                    staleCount > 0 -> "$staleCount 间数据待更新，不能确认当前余额状态"
                                    lowCount > 0 -> "$lowCount / ${targets.size} 间宿舍余额偏低"
                                    pendingCount == targets.size -> "已添加 ${targets.size} 间宿舍，等待首次采集"
                                    pendingCount > 0 ->
                                        "${targets.size - pendingCount} 间余额正常，$pendingCount 间待采集"
                                    else -> "全部 ${targets.size} 间宿舍余额正常"
                                },
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "后台约每 15 分钟检查到期宿舍，省电模式可能延迟；右上角可请求刷新",
                            style = MaterialTheme.typography.bodySmall,
                            color = contentColor.copy(alpha = 0.82f),
                        )
                    }
                }
            }
            if (targets.isEmpty()) {
                item(key = "empty", contentType = "empty") {
                    EmptyBlock(text = "先添加一间宿舍", supportingText = "点击右下角“添加宿舍”选择校区、楼栋和房间")
                }
            }
            items(targets, key = { it.key }, contentType = { "room-card" }) { target ->
                val reading = latest[target.key]
                Card(
                    onClick = { onRoom(target) },
                    modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                    colors =
                        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = target.label,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${target.campus} / ${target.building} / ${target.room}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            BalancePill(
                                reading?.surplusCharge,
                                target.lowBalanceThreshold,
                                stale = stale(target),
                            )
                        }
                        if (stale(target))
                            Text(
                                "数据已过期或尚未采集，请刷新后确认",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            Text(
                                text = "${formatBalance(reading?.surplusCharge)} kWh",
                                style = MaterialTheme.typography.headlineSmall,
                            )
                            Text(
                                text = formatDateTime(reading?.epoch ?: 0),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
