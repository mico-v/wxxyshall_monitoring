package com.micov.wxxyshall.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import com.micov.wxxyshall.ui.components.AppFilterChip
import com.micov.wxxyshall.ui.components.EmptyBlock
import com.micov.wxxyshall.ui.components.InfoBanner
import com.micov.wxxyshall.ui.components.PageTopBar
import com.micov.wxxyshall.ui.components.Panel
import com.micov.wxxyshall.ui.components.StatusPill
import com.micov.wxxyshall.ui.components.formatDateTime
import com.micov.wxxyshall.ui.components.orderTail
import java.util.Locale

private val ORDER_DAY_FILTERS = listOf(7 to "7天", 30 to "30天", 90 to "90天", 0 to "全部")

@Composable
fun OrdersScreen(
    viewModel: AppViewModel,
    active: Boolean = true,
    onOrder: (RechargeOrder) -> Unit,
) {
    val state by viewModel.ordersUiState.collectAsStateWithLifecycle()
    val cachedOrders by viewModel.cachedOrders.collectAsStateWithLifecycle()
    var days by rememberSaveable { mutableIntStateOf(30) }
    var roomKey by rememberSaveable { mutableStateOf<String?>(null) }
    var resumeTick by remember { mutableIntStateOf(0) }
    com.micov.wxxyshall.ui.components.OnResume { resumeTick++ }
    LaunchedEffect(active, resumeTick) {
        if (active) {
            // Ignore a fast pass-through swipe while still refreshing on a real tab visit.
            kotlinx.coroutines.delay(300)
            viewModel.ensureOrdersLoaded()
        }
    }

    val roomOptions = remember(state.orders) { orderRoomOptions(state.orders) }
    LaunchedEffect(roomOptions, roomKey) {
        if (roomKey != null && roomOptions.none { it.key == roomKey }) {
            roomKey = null
        }
    }
    val filteredOrders =
        remember(state.orders, roomKey, days) { filterOrders(state.orders, roomKey, days) }
    val filteredTotal =
        remember(filteredOrders) { filteredOrders.sumOf { it.actualAmount ?: it.tranAmount } }
    val doneOrders = remember(cachedOrders) { cachedOrders.values.filter { it.status == 1 } }
    val pendingOrders = remember(cachedOrders) { cachedOrders.values.filter { it.status == 0 } }
    val doneTotal =
        remember(doneOrders) { doneOrders.sumOf { it.actualAmount ?: it.tranAmount } }

    Scaffold(
        topBar = {
            Column {
                PageTopBar(
                    title = "充值订单",
                    subtitle =
                        when {
                            state.loading -> "正在校验学校订单"
                            state.loadedAt != null ->
                                "缓存于 ${formatDateTime(state.loadedAt!! / 1_000)} · 下拉刷新保留已有记录"
                            else -> "校园卡电费订单与异步到账记录"
                        },
                    actions = {
                        IconButton(onClick = viewModel::refreshOrders, enabled = !state.loading) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "刷新订单")
                        }
                    },
                )
                if (state.loading && state.orders.isEmpty()) {
                    LinearProgressIndicator(
                        modifier =
                            Modifier.fillMaxWidth().semantics {
                                contentDescription = "正在刷新学校订单"
                            }
                    )
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "summary") {
                Panel(tonal = true) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "已支付充值总额",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "¥${formatAmount(doneTotal)}",
                                style = MaterialTheme.typography.headlineSmall,
                            )
                            Text(
                                text = "${doneOrders.size} 笔已支付",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        StatusPill(
                            text = if (pendingOrders.isEmpty()) "无待支付" else "${pendingOrders.size} 笔待支付",
                            containerColor =
                                if (pendingOrders.isEmpty()) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.tertiaryContainer
                                },
                            contentColor =
                                if (pendingOrders.isEmpty()) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                },
                        )
                    }
                }
            }
            item(key = "status-filter", contentType = "status-filter") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AppFilterChip(
                        selected = state.status == 1,
                        onClick = { viewModel.selectOrderStatus(1) },
                        label = { Text("已支付") },
                    )
                    AppFilterChip(
                        selected = state.status == 0,
                        onClick = { viewModel.selectOrderStatus(0) },
                        label = { Text("待支付") },
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "共 ${filteredOrders.size} 笔 · ¥${formatAmount(filteredTotal)}",
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                    )
                }
            }
            item(key = "filters", contentType = "filters") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RoomFilter(
                            options = roomOptions,
                            selectedKey = roomKey,
                            onSelected = { roomKey = it },
                        )
                        Spacer(Modifier.weight(1f))
                        state.loadedAt?.let { loadedAt ->
                            Text(
                                text =
                                    "缓存 ${formatDateTime(loadedAt / 1_000)}" +
                                        if (state.loading) " · 更新中" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ORDER_DAY_FILTERS.forEach { (value, label) ->
                            AppFilterChip(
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
                    InfoBanner(
                        text = error,
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        action = {
                            TextButton(onClick = viewModel::refreshOrders) { Text("重试") }
                        },
                    )
                }
            }
            when {
                state.loading && state.orders.isEmpty() -> {
                    item(key = "loading-copy", contentType = "loading-copy") {
                        EmptyBlock(
                            text = "正在获取学校订单…",
                            supportingText = "已有缓存会在刷新期间继续显示。",
                        )
                    }
                }
                !state.loading && state.error == null && state.orders.isEmpty() -> {
                    item(key = "empty", contentType = "empty") { EmptyBlock("暂无订单") }
                }
                !state.loading && filteredOrders.isEmpty() && state.orders.isNotEmpty() -> {
                    item(key = "filtered-empty", contentType = "filtered-empty") {
                        EmptyBlock(
                            text = "当前筛选范围暂无订单",
                            supportingText = "可切换时间范围或选择“全部宿舍”查看",
                        )
                    }
                }
                state.error != null && state.orders.isEmpty() -> Unit
                else -> {
                    itemsIndexed(
                        items = filteredOrders,
                        key = { _, order -> order.orderId },
                        contentType = { _, _ -> "order-row" },
                    ) { index, order ->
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
                            OrderRow(
                                order = order,
                                onClick = { onOrder(order) },
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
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
        AppFilterChip(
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
            trailingIcon = { Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = null) },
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
private fun OrderRow(order: RechargeOrder, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(onClickLabel = "查看订单详情", onClick = onClick)
                .semantics(mergeDescendants = true) {}
                .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = orderRoomOption(order)?.label ?: order.abstracts.ifBlank { "宿舍购电" },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                StatusPill(
                    text = orderStatusLabel(order.status),
                    containerColor =
                        if (order.status == 0) {
                            MaterialTheme.colorScheme.tertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                    contentColor =
                        if (order.status == 0) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
                )
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = order.successDate.ifBlank { order.commitDate }.ifBlank { "时间未知" },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = orderTail(order.orderId),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "¥${formatAmount(order.actualAmount ?: order.tranAmount)}",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = if (order.status == 0) "等待支付" else "已到账",
                style = MaterialTheme.typography.labelSmall,
                color =
                    if (order.status == 0) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
            )
        }
    }
}

internal fun orderStatusLabel(status: Int): String =
    when (status) {
        0 -> "待支付"
        1 -> "已支付"
        else -> "状态 $status"
    }

internal fun formatAmount(value: Double): String = String.format(Locale.US, "%.2f", value)
