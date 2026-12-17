package com.micov.wxxyshall.ui.screens

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.micov.wxxyshall.domain.CampusCardOverview
import com.micov.wxxyshall.domain.MAX_RECHARGE_AMOUNT
import com.micov.wxxyshall.domain.MIN_RECHARGE_AMOUNT
import com.micov.wxxyshall.domain.PaymentStage
import com.micov.wxxyshall.domain.PendingPayment
import com.micov.wxxyshall.domain.Target
import com.micov.wxxyshall.domain.formatYuanFromCents
import com.micov.wxxyshall.ui.AppViewModel
import com.micov.wxxyshall.ui.BiometricAuth
import com.micov.wxxyshall.ui.components.AppFilterChip
import com.micov.wxxyshall.ui.components.AppIcons
import com.micov.wxxyshall.ui.components.BalancePill
import com.micov.wxxyshall.ui.components.EmptyBlock
import com.micov.wxxyshall.ui.components.InfoBanner
import com.micov.wxxyshall.ui.components.PageTopBar
import com.micov.wxxyshall.ui.components.Panel
import com.micov.wxxyshall.ui.components.SectionHeading
import com.micov.wxxyshall.ui.components.StatusPill
import com.micov.wxxyshall.ui.components.formatBalance
import com.micov.wxxyshall.ui.components.orderTail
import java.util.Locale
import kotlin.math.roundToLong
import kotlinx.coroutines.launch

private val QUICK_AMOUNTS = listOf(10, 50, 100)

@Composable
fun RechargeScreen(
    viewModel: AppViewModel,
    target: Target?,
    biometric: BiometricAuth,
    onBack: () -> Unit,
) {
    if (target == null) {
        Scaffold(topBar = { PageTopBar("校园卡充值", "找不到充值目标", onBack) }) { padding ->
            EmptyBlock("找不到宿舍", Modifier.padding(padding))
        }
        return
    }
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            viewModel.clearPreparedPayment()
            biometric.cancel()
        }
    }

    val latestMap by viewModel.latestReadings.collectAsStateWithLifecycle()
    val pending by viewModel.pendingPayments.collectAsStateWithLifecycle()
    val allPrepared by viewModel.preparedPayment.collectAsStateWithLifecycle()
    val session by viewModel.session.collectAsStateWithLifecycle()
    val cardState by viewModel.campusCardUiState.collectAsStateWithLifecycle()
    val prepared =
        allPrepared?.takeIf { it.targetKey == target.key && it.ownerAccount == session?.sno }
    val biometricEnabled by viewModel.biometricPaymentsEnabled.collectAsStateWithLifecycle()
    val activePending =
        pending.firstOrNull { it.targetKey == target.key && it.ownerAccount == session?.sno }
    var amountText by rememberSaveable(target.key) { mutableStateOf("10") }
    var authorized by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var indexes by remember { mutableStateOf("") }
    val keypadColumns =
        if (LocalConfiguration.current.screenWidthDp < 360 || LocalDensity.current.fontScale > 1.3f)
            3
        else 5
    val scope = rememberCoroutineScope()
    var schoolOrderId by rememberSaveable { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, biometricEnabled) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && !biometric.isAuthenticating) {
                authorized = !biometricEnabled
                indexes = ""
                viewModel.clearPreparedPayment()
                biometric.cancel()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun requestAuth(onSuccess: () -> Unit) {
        if (!biometric.canAuthenticate()) {
            authError = "当前设备未配置可用的生物识别或锁屏凭据"
            return
        }
        biometric.authenticate(
            title = "确认校园卡充值",
            subtitle = "验证后继续操作",
            onSuccess = {
                authError = ""
                authorized = true
                onSuccess()
            },
            onError = { authError = it },
        )
    }

    LaunchedEffect(target.key, biometricEnabled) {
        if (!biometricEnabled) {
            authorized = true
            authError = ""
        } else if (!authorized) {
            requestAuth {}
        }
    }
    LaunchedEffect(authorized, session?.accessToken) {
        if (authorized && session != null) {
            viewModel.refreshCampusCardBalance(force = false)
        }
    }
    LaunchedEffect(prepared?.orderId, prepared?.expiresAt) {
        indexes = ""
        prepared?.let {
            kotlinx.coroutines.delay((it.expiresAt - System.currentTimeMillis()).coerceAtLeast(0))
            indexes = ""
            viewModel.clearPreparedPayment()
        }
    }

    Scaffold(
        topBar = {
            Column {
                PageTopBar(
                    title = "校园卡充值",
                    subtitle = "${target.label} · 安全键盘支付",
                    onBack = onBack,
                )
                if (busy) {
                    LinearProgressIndicator(
                        modifier =
                            Modifier.fillMaxWidth().semantics { contentDescription = "正在处理充值请求" }
                    )
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "room-summary") {
                Panel(tonal = true) {
                    Row(
                        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "当前充值宿舍",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(target.label, style = MaterialTheme.typography.titleLarge)
                            Text(
                                "${target.campus} · ${target.building} ${target.room}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "${formatBalance(latestMap[target.key]?.surplusCharge)} kWh",
                                style = MaterialTheme.typography.headlineSmall,
                            )
                            Spacer(Modifier.height(4.dp))
                            BalancePill(
                                latestMap[target.key]?.surplusCharge,
                                target.lowBalanceThreshold,
                            )
                        }
                    }
                }
            }
            if (!authorized) {
                item(key = "biometric-gate") {
                    Card(
                        colors =
                            CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Outlined.Lock, contentDescription = null)
                            Text("需要本地身份验证", style = MaterialTheme.typography.titleMedium)
                            if (authError.isNotBlank()) {
                                Text(
                                    text = authError,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier =
                                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                )
                            }
                            Button(
                                onClick = { requestAuth {} },
                                modifier = Modifier.padding(top = 4.dp),
                            ) {
                                Text("验证")
                            }
                        }
                    }
                }
            } else {
                item(key = "card-balance-hint") {
                    val referenceAmount =
                        activePending?.amount ?: amountText.toDoubleOrNull() ?: 0.0
                    CampusCardBalanceHint(
                        overview = cardState.overview,
                        referenceAmountCents =
                            (referenceAmount * 100.0).takeIf { it.isFinite() }?.roundToLong() ?: 0L,
                        onRefresh = { viewModel.refreshCampusCardBalance(force = true) },
                    )
                }
                if (activePending == null) {
                    item(key = "amount-entry") {
                        Panel {
                            SectionHeading(
                                title = "充值金额",
                                supportingText = "先创建待支付订单，核对后才会进入安全键盘",
                            )
                            Spacer(Modifier.height(12.dp))
                        AmountEntry(
                            amountText = amountText,
                            onAmountChange = { amountText = it },
                            busy = busy,
                            onCreate = {
                                val amount = amountText.toDoubleOrNull()
                                if (
                                    amount == null ||
                                        amount !in MIN_RECHARGE_AMOUNT..MAX_RECHARGE_AMOUNT
                                ) {
                                    error =
                                        "请输入 ${MIN_RECHARGE_AMOUNT.toInt()} - ${MAX_RECHARGE_AMOUNT.toInt()} 元之间的金额"
                                } else {
                                    scope.launch {
                                        busy = true
                                        error = ""
                                        viewModel.createRecharge(target, amount).onFailure {
                                            error = it.message ?: "创建订单失败"
                                        }
                                        busy = false
                                    }
                                }
                            },
                        )
                        }
                    }
                }
            }

            activePending?.let { payment ->
                item(key = "pending-order") { PendingOrderCard(payment) }
                item(key = "reconcile-order") {
                    if (payment.orderId.startsWith("local-") && authorized) {
                        OutlinedTextField(
                            value = schoolOrderId,
                            onValueChange = { schoolOrderId = it },
                            label = { Text("学校订单号（可选）") },
                            singleLine = true,
                            supportingText = { Text("自动匹配失败时，可从订单页复制；房间、金额及创建时间仍会严格核验。") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    OutlinedButton(
                        enabled = !busy && authorized,
                        onClick = {
                            scope.launch {
                                busy = true
                                try {
                                    viewModel
                                        .reconcilePayment(payment.orderId, schoolOrderId)
                                        .onSuccess { notice = it }
                                        .onFailure { error = it.message ?: "核对失败" }
                                } finally {
                                    busy = false
                                }
                            }
                        },
                    ) {
                        Text("向学校核对订单状态")
                    }
                }
                if (payment.stage == PaymentStage.SUBMITTING) {
                    item(key = "stage-submitting") { StatusCard("支付正在确认", "请勿重复提交；重新打开后可向学校核对结果。") }
                }
                if (
                    authorized &&
                        prepared == null &&
                        payment.stage != PaymentStage.SUBMITTING &&
                        payment.stage != PaymentStage.SUBMITTED &&
                        payment.stage != PaymentStage.UNKNOWN
                ) {
                    item(key = "pending-actions") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = !busy,
                                onClick = {
                                    scope.launch {
                                        busy = true
                                        error = ""
                                        viewModel
                                            .preparePayment(payment.orderId, target.key)
                                            .onFailure { error = it.message ?: "获取支付键盘失败" }
                                        busy = false
                                    }
                                },
                            ) {
                                Text("继续支付")
                            }
                            OutlinedButton(
                                enabled = !busy,
                                onClick = {
                                    scope.launch {
                                        busy = true
                                        viewModel.cancelPayment(payment.orderId).onFailure {
                                            error = it.message ?: "取消订单失败"
                                        }
                                        busy = false
                                    }
                                },
                            ) {
                                Text("取消订单")
                            }
                        }
                    }
                }
                if (payment.stage == PaymentStage.SUBMITTED) {
                    item(key = "stage-submitted") {
                        StatusCard("支付请求已提交", "学校订单和电表到账可能延迟，请稍后刷新订单和余额。")
                    }
                }
                if (payment.stage == PaymentStage.UNKNOWN) {
                    item(key = "stage-unknown") {
                        StatusCard("支付结果待确认", "不要重复提交。请先查询订单记录和宿舍余额。", error = true)
                    }
                }
            }

            prepared
                ?.takeIf { authorized }
                ?.let { payment ->
                    item(key = "payment-keypad") {
                        Panel {
                            SectionHeading(
                                title = "确认支付",
                                supportingText =
                                    "${payment.roomLabel} · ¥${String.format(Locale.US, "%.2f", payment.amount)}",
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "六位校园卡密码",
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.semantics { heading() },
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(
                                        onClick = { indexes = "" },
                                        enabled = indexes.isNotEmpty() && !busy,
                                    ) {
                                        Text("清空")
                                    }
                                    IconButton(
                                        onClick = {
                                            if (indexes.isNotEmpty()) indexes = indexes.dropLast(1)
                                        },
                                        enabled = indexes.isNotEmpty() && !busy,
                                    ) {
                                        Icon(Icons.Outlined.Clear, contentDescription = "退格删除一位密码")
                                    }
                                }
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier =
                                    Modifier.fillMaxWidth().clearAndSetSemantics {
                                        contentDescription = "已输入 ${indexes.length} / 6 位校园卡密码"
                                        liveRegion = LiveRegionMode.Polite
                                    },
                            ) {
                                repeat(6) { index ->
                                    Surface(
                                        modifier = Modifier.size(40.dp),
                                        shape = RoundedCornerShape(8.dp),
                                        color =
                                            if (index < indexes.length) {
                                                MaterialTheme.colorScheme.primaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainer
                                            },
                                        border =
                                            BorderStroke(
                                                1.dp,
                                                MaterialTheme.colorScheme.outlineVariant,
                                            ),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = if (index < indexes.length) "●" else "",
                                                style = MaterialTheme.typography.titleMedium,
                                                color =
                                                    if (index < indexes.length) {
                                                        MaterialTheme.colorScheme.onPrimaryContainer
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    },
                                            )
                                        }
                                    }
                                }
                            }
                            val keys = payment.passwordMap?.keys.orEmpty()
                            keys.chunked(keypadColumns).forEach { row ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    row.forEach { digit ->
                                        val position = keys.indexOf(digit)
                                        OutlinedButton(
                                            onClick = {
                                                if (indexes.length < 6) {
                                                    indexes += position.toString()
                                                }
                                            },
                                            enabled = indexes.length < 6 && !busy,
                                            contentPadding = PaddingValues(0.dp),
                                            modifier =
                                                Modifier.weight(1f)
                                                    .heightIn(min = 48.dp)
                                                    .semantics {
                                                        contentDescription = "密码数字 $digit"
                                                    },
                                        ) {
                                            Text(
                                                text = digit.toString(),
                                                style = MaterialTheme.typography.titleMedium,
                                            )
                                        }
                                    }
                                    repeat(keypadColumns - row.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Button(
                                enabled = indexes.length == 6 && !busy,
                                onClick = {
                                    val submit: () -> Unit = {
                                        scope.launch {
                                            busy = true
                                            error = ""
                                            viewModel
                                                .submitPayment(indexes, target.key)
                                                .onSuccess { indexes = "" }
                                                .onFailure { error = it.message ?: "支付提交失败" }
                                            busy = false
                                        }
                                        Unit
                                    }
                                    if (biometricEnabled) requestAuth(submit) else submit()
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Outlined.CheckCircle, contentDescription = null)
                                Text(
                                    text =
                                        "确认支付 ¥${String.format(Locale.US, "%.2f", payment.amount)}",
                                    modifier = Modifier.padding(start = 8.dp),
                                )
                            }
                            OutlinedButton(
                                enabled = !busy,
                                onClick = {
                                    indexes = ""
                                    viewModel.clearPreparedPayment()
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("返回待支付订单")
                            }
                        }
                    }
                }
            if (notice.isNotBlank()) {
                item(key = "notice") { StatusCard("订单核对", notice) }
            }
            if (error.isNotBlank()) {
                item(key = "error") {
                    Text(
                        text = error,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
            if (authError.isNotBlank() && authorized) {
                item(key = "auth-error") {
                    Text(
                        text = authError,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
            item(key = "footnote") {
                Text(
                    text = "最终扣款请求不会自动重试。提交后如遇网络异常，请先核对订单和余额。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun AmountEntry(
    amountText: String,
    onAmountChange: (String) -> Unit,
    busy: Boolean,
    onCreate: () -> Unit,
) {
    val amount = amountText.toDoubleOrNull()
    val invalidAmount =
        amountText.isNotBlank() &&
            (amount == null || amount !in MIN_RECHARGE_AMOUNT..MAX_RECHARGE_AMOUNT)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QUICK_AMOUNTS.forEach { value ->
                AppFilterChip(
                    selected = amount == value.toDouble(),
                    onClick = { onAmountChange(value.toString()) },
                    label = { Text("¥$value") },
                )
            }
        }
        OutlinedTextField(
            value = amountText,
            onValueChange = { onAmountChange(it.replace(',', '.')) },
            label = { Text("自定义金额") },
            prefix = { Text("¥") },
            isError = invalidAmount,
            enabled = !busy,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            supportingText = {
                Text(
                    if (invalidAmount) {
                        "请输入 ${MIN_RECHARGE_AMOUNT.toInt()} - ${MAX_RECHARGE_AMOUNT.toInt()} 元之间的有效金额"
                    } else {
                        "单笔 ${MIN_RECHARGE_AMOUNT.toInt()} - ${MAX_RECHARGE_AMOUNT.toInt()} 元"
                    }
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = onCreate,
            enabled = !busy && amount != null && amount in MIN_RECHARGE_AMOUNT..MAX_RECHARGE_AMOUNT,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Outlined.ShoppingCart, contentDescription = null)
            Text(
                text = if (busy) "正在创建订单…" else "创建待支付订单",
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

@Composable
private fun PendingOrderCard(payment: PendingPayment) {
    Panel(modifier = Modifier.semantics(mergeDescendants = true) {}) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("待支付订单", style = MaterialTheme.typography.titleMedium)
                    Text(
                        payment.roomLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StatusPill(
                    text = "等待支付",
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "¥${String.format(Locale.US, "%.2f", payment.amount)}",
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                text = "${payment.method.name} / ${payment.method.code}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = orderTail(payment.orderId),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun StatusCard(title: String, detail: String, error: Boolean = false) {
    val containerColor =
        if (error) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.primaryContainer
        }
    val contentColor =
        if (error) {
            MaterialTheme.colorScheme.onErrorContainer
        } else {
            MaterialTheme.colorScheme.onPrimaryContainer
        }
    androidx.compose.material3.Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = MaterialTheme.shapes.medium,
        modifier =
            Modifier.fillMaxWidth()
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun CampusCardBalanceHint(
    overview: CampusCardOverview?,
    referenceAmountCents: Long,
    onRefresh: () -> Unit,
) {
    val primary = overview?.primary
    val insufficient =
        overview != null &&
            overview.cards.isNotEmpty() &&
            referenceAmountCents > 0L &&
            referenceAmountCents > overview.totalBalanceCents

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border =
                BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                ),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = AppIcons.CreditCardOutlined,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Column {
                        Text(
                            text =
                                buildString {
                                    append("校园卡可用余额")
                                    if (!primary?.maskedAccount.isNullOrBlank()) {
                                        append("（")
                                        append(primary!!.maskedAccount)
                                        append("）")
                                    }
                                },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text =
                                when {
                                    overview == null -> "未加载 · 点击右侧刷新参考余额"
                                    overview.cards.isEmpty() -> "学校未返回校园卡信息"
                                    else -> formatYuanFromCents(overview.totalBalanceCents)
                                },
                            style =
                                if (overview != null && overview.cards.isNotEmpty()) {
                                    MaterialTheme.typography.titleMedium.copy(
                                        fontFeatureSettings = "tnum"
                                    )
                                } else {
                                    MaterialTheme.typography.bodySmall
                                },
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                IconButton(onClick = onRefresh) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "刷新校园卡余额",
                    )
                }
            }
        }

        if (overview?.abnormal == true) {
            InfoBanner(
                text = "提示：校园卡当前处于挂失或冻结状态，支付可能无法完成（仅作提示，不阻止尝试）。",
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            )
        } else if (insufficient && overview != null) {
            InfoBanner(
                text =
                    "提示：当前金额高于校园卡可用余额（${formatYuanFromCents(overview.totalBalanceCents)}），如使用一卡通扣款请先确认余额充足。",
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        }
    }
}

