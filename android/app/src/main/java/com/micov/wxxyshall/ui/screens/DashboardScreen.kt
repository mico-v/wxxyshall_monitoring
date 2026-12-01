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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.micov.wxxyshall.domain.Target
import com.micov.wxxyshall.ui.AppViewModel
import com.micov.wxxyshall.ui.components.BalancePill
import com.micov.wxxyshall.ui.components.EmptyBlock
import com.micov.wxxyshall.ui.components.PageTopBar
import com.micov.wxxyshall.ui.components.formatBalance
import com.micov.wxxyshall.ui.components.formatDateTime

@Composable
fun DashboardScreen(
    viewModel: AppViewModel,
    onRoom: (Target) -> Unit,
    onAdd: () -> Unit,
) {
    val targets by viewModel.targets.collectAsStateWithLifecycle()
    val latest by viewModel.latestReadings.collectAsStateWithLifecycle()
    val lowCount = remember(targets, latest) {
        targets.count { target ->
            val value = latest[target.key]?.surplusCharge
            value != null && value <= target.lowBalanceThreshold
        }
    }
    val pendingCount = remember(targets, latest) {
        targets.count { target -> latest[target.key]?.surplusCharge == null }
    }

    Scaffold(
        topBar = {
            PageTopBar(
                title = "宿舍电费",
                actions = {
                    IconButton(onClick = viewModel::collectNow) {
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
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "summary-banner", contentType = "banner") {
                val containerColor = when {
                    lowCount > 0 -> MaterialTheme.colorScheme.errorContainer
                    targets.isEmpty() || pendingCount == targets.size ->
                        MaterialTheme.colorScheme.surfaceVariant
                    else -> MaterialTheme.colorScheme.primaryContainer
                }
                val contentColor = when {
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
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                    ) {
                        Text(
                            text = when {
                                targets.isEmpty() -> "尚未添加宿舍"
                                lowCount > 0 -> "$lowCount / ${targets.size} 间宿舍余额偏低"
                                pendingCount == targets.size -> "已添加 ${targets.size} 间宿舍，等待首次采集"
                                pendingCount > 0 -> "${targets.size - pendingCount} 间余额正常，$pendingCount 间待采集"
                                else -> "全部 ${targets.size} 间宿舍余额正常"
                            },
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "后台每 15 分钟检查到期宿舍，点右上角可立即刷新",
                            style = MaterialTheme.typography.bodySmall,
                            color = contentColor.copy(alpha = 0.82f),
                        )
                    }
                }
            }
            if (targets.isEmpty()) {
                item(key = "empty", contentType = "empty") {
                    EmptyBlock(
                        text = "先添加一间宿舍",
                        supportingText = "点击右下角“添加宿舍”选择校区、楼栋和房间",
                    )
                }
            }
            items(targets, key = { it.key }, contentType = { "room-card" }) { target ->
                val reading = latest[target.key]
                Card(
                    onClick = { onRoom(target) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics(mergeDescendants = true) {},
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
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
                            BalancePill(reading?.surplusCharge, target.lowBalanceThreshold)
                        }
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
