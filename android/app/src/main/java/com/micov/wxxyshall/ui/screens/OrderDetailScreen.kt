package com.micov.wxxyshall.ui.screens

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.micov.wxxyshall.domain.RechargeOrder
import com.micov.wxxyshall.domain.orderRoomOption
import com.micov.wxxyshall.ui.AppViewModel
import com.micov.wxxyshall.ui.components.EmptyBlock
import com.micov.wxxyshall.ui.components.KeyValueRow
import com.micov.wxxyshall.ui.components.PageTopBar
import com.micov.wxxyshall.ui.components.Panel
import com.micov.wxxyshall.ui.components.StatusPill
import com.micov.wxxyshall.ui.components.orderTail
import kotlinx.coroutines.launch

@Composable
fun OrderDetailScreen(viewModel: AppViewModel, orderId: String, onBack: () -> Unit) {
    val cachedOrders by viewModel.cachedOrders.collectAsStateWithLifecycle()
    val order = cachedOrders[orderId]
    var loadError by remember(orderId) { mutableStateOf("") }
    var loading by remember(orderId) { mutableStateOf(true) }
    LaunchedEffect(orderId) {
        try {
            viewModel.getOrder(orderId).onFailure { loadError = it.message ?: "订单加载失败" }
        } finally {
            loading = false
        }
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmCancel by remember { mutableStateOf(false) }
    var cancelBusy by remember { mutableStateOf(false) }
    var cancelError by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            Column {
                PageTopBar(
                    title = "订单详情",
                    subtitle = order?.let { "${orderStatusLabel(it.status)} · ${orderTail(it.orderId)}" },
                    onBack = onBack,
                    actions = {
                        if (order != null) {
                            IconButton(
                                onClick = {
                                    val intent =
                                        Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_SUBJECT, "订单详情")
                                            putExtra(Intent.EXTRA_TEXT, order.toShareText())
                                        }
                                    context.startActivity(Intent.createChooser(intent, "分享订单信息"))
                                }
                            ) {
                                Icon(Icons.Outlined.Share, contentDescription = "分享订单信息")
                            }
                        }
                    },
                )
                if (cancelBusy || loading) {
                    LinearProgressIndicator(
                        modifier =
                            Modifier.fillMaxWidth().semantics {
                                contentDescription =
                                    if (cancelBusy) "正在取消待支付订单" else "正在加载订单详情"
                            }
                    )
                }
            }
        }
    ) { padding ->
        if (order == null) {
            Column(Modifier.fillMaxSize().padding(padding)) {
                EmptyBlock(if (loading) "正在加载学校订单" else loadError.ifBlank { "订单不存在" })
                TextButton(
                    onClick = {
                        scope.launch {
                            loading = true
                            try {
                                viewModel.getOrder(orderId).onFailure {
                                    loadError = it.message ?: "加载失败"
                                }
                            } finally {
                                loading = false
                            }
                        }
                    },
                    enabled = !loading,
                ) {
                    Text("重新加载")
                }
            }
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (loadError.isNotBlank()) {
                item(key = "refresh-error") {
                    Text("刷新失败，当前显示缓存：$loadError", color = MaterialTheme.colorScheme.error)
                }
            }
            item(key = "summary") {
                val containerColor =
                    if (order.status == 0) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    }
                val contentColor =
                    if (order.status == 0) {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    }
                Surface(
                    color = containerColor,
                    contentColor = contentColor,
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.semantics(mergeDescendants = true) {},
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        StatusPill(
                            text = orderStatusLabel(order.status),
                            containerColor = contentColor.copy(alpha = 0.12f),
                            contentColor = contentColor,
                        )
                        Text(
                            text = "¥${formatAmount(order.actualAmount ?: order.tranAmount)}",
                            style = MaterialTheme.typography.headlineMedium,
                        )
                        Text(
                            text =
                                orderRoomOption(order)?.label ?: order.abstracts.ifBlank { "宿舍购电" },
                            color = contentColor.copy(alpha = 0.85f),
                        )
                    }
                }
            }
            if (order.status == 0) {
                item(key = "cancel-action") {
                    Button(
                        onClick = {
                            cancelError = ""
                            confirmCancel = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("取消待支付订单")
                    }
                }
            }
            item(key = "time-section") {
                DetailCard("时间") {
                    KeyValueRow("提交时间", order.commitDate.ifBlank { "—" })
                    KeyValueRow("成功时间", order.successDate.ifBlank { "—" })
                    KeyValueRow("支付截止", order.payExpireDate.ifBlank { "—" })
                }
            }
            item(key = "order-section") {
                DetailCard("订单") {
                    KeyValueRow("订单号", order.orderId.ifBlank { "—" })
                    KeyValueRow("订单尾号", orderTail(order.orderId))
                    KeyValueRow("应付金额", "¥${formatAmount(order.tranAmount)}")
                    KeyValueRow("实付金额", order.actualAmount?.let { "¥${formatAmount(it)}" } ?: "—")
                    KeyValueRow("支付方式 ID", order.payId?.toString() ?: "—")
                    KeyValueRow("费用项 ID", order.feeItemId?.toString() ?: "—")
                    KeyValueRow("摘要", order.abstracts.ifBlank { "—" })
                }
            }
            order.room?.let { room ->
                item(key = "room-section") {
                    DetailCard("宿舍") {
                        KeyValueRow("校区", room.campus.ifBlank { "—" })
                        KeyValueRow("楼栋", room.building.ifBlank { "—" })
                        KeyValueRow("房间", room.room.ifBlank { "—" })
                        if (room.campusId.isNotBlank()) {
                            KeyValueRow("校区 ID", room.campusId)
                        }
                        if (room.buildingId.isNotBlank()) {
                            KeyValueRow("楼栋 ID", room.buildingId)
                        }
                        if (room.roomId.isNotBlank()) {
                            KeyValueRow("房间 ID", room.roomId)
                        }
                    }
                }
            }
            item(key = "footnote") {
                Text(
                    text = "订单状态与金额以学校接口返回为准。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    if (confirmCancel && order != null) {
        AlertDialog(
            onDismissRequest = { if (!cancelBusy) confirmCancel = false },
            title = { Text("取消待支付订单") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("取消前会再次向学校确认订单仍未支付。该操作不会提交扣款。")
                    if (cancelError.isNotBlank()) {
                        Text(
                            text = cancelError,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    if (cancelBusy || loading) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !cancelBusy,
                    onClick = {
                        scope.launch {
                            cancelBusy = true
                            cancelError = ""
                            try {
                                viewModel
                                    .cancelPendingOrder(order.orderId)
                                    .onSuccess {
                                        confirmCancel = false
                                        viewModel.refreshOrders()
                                        onBack()
                                    }
                                    .onFailure { cancelError = it.message ?: "取消订单失败" }
                            } finally {
                                cancelBusy = false
                            }
                        }
                    },
                ) {
                    Text("确认取消")
                }
            },
            dismissButton = {
                TextButton(enabled = !cancelBusy, onClick = { confirmCancel = false }) {
                    Text("返回")
                }
            },
        )
    }
}

@Composable
private fun DetailCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Panel {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        content()
    }
}

private fun RechargeOrder.toShareText(): String = buildString {
    appendLine("订单号：$orderId")
    appendLine("状态：${orderStatusLabel(status)}")
    appendLine("应付金额：¥${formatAmount(tranAmount)}")
    appendLine("实付金额：${actualAmount?.let { "¥${formatAmount(it)}" } ?: "—"}")
    appendLine("宿舍：${orderRoomOption(this@toShareText)?.label ?: abstracts}")
    appendLine("提交时间：${commitDate.ifBlank { "—" }}")
    appendLine("成功时间：${successDate.ifBlank { "—" }}")
    append("支付截止：${payExpireDate.ifBlank { "—" }}")
}
