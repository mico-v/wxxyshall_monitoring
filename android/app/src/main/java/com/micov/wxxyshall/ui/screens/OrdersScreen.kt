package com.micov.wxxyshall.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.micov.wxxyshall.domain.OrderRoomOption
import com.micov.wxxyshall.domain.RechargeOrder
import com.micov.wxxyshall.domain.filterOrders
import com.micov.wxxyshall.domain.orderRoomOption
import com.micov.wxxyshall.domain.orderRoomOptions
import com.micov.wxxyshall.ui.AppViewModel
import com.micov.wxxyshall.ui.components.EmptyBlock
import com.micov.wxxyshall.ui.components.PageTopBar
import com.micov.wxxyshall.ui.components.formatDateTime
import com.micov.wxxyshall.ui.components.orderTail
import java.util.Locale

private val ORDER_DAY_FILTERS = listOf(
    7 to "7天",
    30 to "30天",
    90 to "90天",
    0 to "全部",
)

@Composable
fun OrdersScreen(
    viewModel: AppViewModel,
    onOrder: (RechargeOrder) -> Unit,
) {
    val state by viewModel.ordersUiState.collectAsStateWithLifecycle()
    var days by rememberSaveable { mutableIntStateOf(30) }
    var roomKey by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { viewModel.ensureOrdersLoaded() }

    val roomOptions = remember(state.orders) { orderRoomOptions(state.orders) }
    LaunchedEffect(roomOptions, roomKey) {
        if (roomKey != null && roomOptions.none { it.key == roomKey }) {
            roomKey = null
        }
    }
    val filteredOrders = remember(state.orders, roomKey, days) {
        filterOrders(state.orders, roomKey, days)
    }

    Scaffold(
        topBar = {
            Column {
                PageTopBar(
                    title = "学校订单",
                    actions = {
                        IconButton(
                            onClick = viewModel::refreshOrders,
                            enabled = !state.loading,
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "刷新订单")
                        }
                    },
                )
                if (state.loading) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { contentDescription = "正在刷新学校订单" },
                    )
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "status-filter", contentType = "status-filter") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.status == 1,
                        onClick = { viewModel.selectOrderStatus(1) },
                        label = { Text("已支付") },
                    )
                    FilterChip(
                        selected = state.status == 0,
                        onClick = { viewModel.selectOrderStatus(0) },
                        label = { Text("待支付") },
                    )
                }
            }
            item(key = "filters", contentType = "filters") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RoomFilter(
                            options = roomOptions,
                            selectedKey = roomKey,
                            onSelected = { roomKey = it },
                        )
                        state.loadedAt?.let { loadedAt ->
                            Text(
                                text = "缓存于 ${formatDateTime(loadedAt / 1_000)}",
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.End,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ORDER_DAY_FILTERS.forEach { (value, label) ->
                            FilterChip(
                                selected = days == value,
                                onClick = { days = value },
                                label = { Text(label) },
                            )
                        }
                    }
                }
            }
            state.error?.let { error ->
                item(key = "error", contentType = "error") {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                        ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = error,
                                modifier = Modifier
                                    .weight(1f)
                                    .semantics { liveRegion = LiveRegionMode.Polite },
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            TextButton(onClick = viewModel::refreshOrders) {
                                Text("重试")
                            }
                        }
                    }
                }
            }
            when {
                state.loading && state.orders.isEmpty() -> {
                    item(key = "loading-copy", contentType = "loading-copy") {
                        Text(
                            text = "正在获取学校订单…",
                            modifier = Modifier.padding(vertical = 24.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                !state.loading && state.error == null && state.orders.isEmpty() -> {
                    item(key = "empty", contentType = "empty") {
                        EmptyBlock("暂无订单")
                    }
                }
                !state.loading && filteredOrders.isEmpty() && state.orders.isNotEmpty() -> {
                    item(key = "filtered-empty", contentType = "filtered-empty") {
                        EmptyBlock(
                            text = "当前筛选范围暂无订单",
                            supportingText = "可切换时间范围或选择“全部宿舍”查看",
                        )
                    }
                }
                else -> {
                    items(filteredOrders, key = RechargeOrder::orderId, contentType = { "order" }) {
                        OrderCard(it, onClick = { onOrder(it) })
                    }
                }
            }
        }
    }
}

@Composable
private fun RoomFilter(
    options: List<OrderRoomOption>,
    selectedKey: String?,
    onSelected: (String?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = options.firstOrNull { it.key == selectedKey }
    Box {
        FilterChip(
            selected = selectedKey != null,
            onClick = { expanded = true },
            enabled = options.isNotEmpty(),
            label = {
                Text(
                    text = selected?.label ?: "全部宿舍",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            trailingIcon = {
                Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = null)
            },
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            DropdownMenuItem(
                text = { Text("全部宿舍") },
                onClick = {
                    expanded = false
                    onSelected(null)
                },
            )
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label) },
                    onClick = {
                        expanded = false
                        onSelected(option.key)
                    },
                )
            }
        }
    }
}

@Composable
private fun OrderCard(order: RechargeOrder, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {},
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "¥${formatAmount(order.actualAmount ?: order.tranAmount)}",
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = orderStatusLabel(order.status),
                    color = if (order.status == 0) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            Text(
                text = orderRoomOption(order)?.label
                    ?: order.abstracts.ifBlank { "宿舍购电" },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 10.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = order.successDate.ifBlank { order.commitDate },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = orderTail(order.orderId),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

internal fun orderStatusLabel(status: Int): String = when (status) {
    0 -> "待支付"
    1 -> "已支付"
    else -> "状态 $status"
}

internal fun formatAmount(value: Double): String =
    String.format(Locale.US, "%.2f", value)
