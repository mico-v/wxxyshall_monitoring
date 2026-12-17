package com.micov.wxxyshall.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.micov.wxxyshall.domain.CampusCardItem
import com.micov.wxxyshall.domain.CampusCardMonthlySummary
import com.micov.wxxyshall.domain.CampusCardOverview
import com.micov.wxxyshall.domain.CampusCardTransaction
import com.micov.wxxyshall.domain.SpendingCategory
import com.micov.wxxyshall.domain.TransactionDirection
import com.micov.wxxyshall.domain.TransactionQueryFilter
import com.micov.wxxyshall.domain.formatYuanFromCents
import com.micov.wxxyshall.domain.mealLabel
import com.micov.wxxyshall.domain.monthKey
import com.micov.wxxyshall.domain.parseMonthKey
import com.micov.wxxyshall.ui.AppViewModel
import com.micov.wxxyshall.ui.components.AppFilterChip
import com.micov.wxxyshall.ui.components.AppIcons
import com.micov.wxxyshall.ui.components.DailySpendingChart
import com.micov.wxxyshall.ui.components.EmptyBlock
import com.micov.wxxyshall.ui.components.InfoBanner
import com.micov.wxxyshall.ui.components.KeyValueRow
import com.micov.wxxyshall.ui.components.MetricTile
import com.micov.wxxyshall.ui.components.OnResume
import com.micov.wxxyshall.ui.components.PageTopBar
import com.micov.wxxyshall.ui.components.Panel
import com.micov.wxxyshall.ui.components.SectionHeading
import com.micov.wxxyshall.ui.components.StatusPill
import com.micov.wxxyshall.ui.components.formatDateTime
import java.time.YearMonth
import java.util.Locale

private val CARD_TYPE_FILTERS =
    listOf(
        null to "全部类型",
        "1" to "消费",
        "4" to "二维码支付",
        "2" to "充值",
        "3" to "退款",
        "5" to "补助",
    )

@Composable
fun CampusCardScreen(
    viewModel: AppViewModel,
    active: Boolean = true,
) {
    val state by viewModel.campusCardUiState.collectAsStateWithLifecycle()
    val session by viewModel.session.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current

    var resumeTick by remember { mutableIntStateOf(0) }
    OnResume { resumeTick++ }
    LaunchedEffect(active, resumeTick) {
        if (active) {
            kotlinx.coroutines.delay(300)
            viewModel.ensureCampusCardLoaded()
        }
    }

    var searchText by rememberSaveable(state.month) { mutableStateOf(state.filter.keyword) }
    LaunchedEffect(state.filter.keyword) {
        if (state.filter.keyword.isEmpty() && searchText.isNotEmpty()) {
            searchText = ""
        }
    }
    LaunchedEffect(searchText, state.month) {
        val trimmed = searchText.trim()
        if (trimmed == state.filter.keyword) return@LaunchedEffect
        kotlinx.coroutines.delay(480)
        viewModel.setCampusCardFilter(
            viewModel.campusCardUiState.value.filter.copy(keyword = trimmed)
        )
    }

    var expandedRowKey by
        remember(state.month, state.page, state.filter) { mutableStateOf<String?>(null) }

    val selectedMonth = remember(state.month) { parseMonthKey(state.month) ?: YearMonth.now() }
    val currentMonth = remember { YearMonth.now() }
    val hasAnyCachedData =
        state.overview != null || state.summary != null || state.transactions != null

    Scaffold(
        topBar = {
            Column {
                PageTopBar(
                    title = "校园卡",
                    subtitle =
                        when {
                            state.loadingOverview -> "正在同步校园卡余额与月度统计"
                            state.loadingTransactions -> "正在更新交易流水"
                            state.loadedAt != null ->
                                "缓存于 ${formatDateTime(state.loadedAt!! / 1_000)} · 只读账单查询"
                            else -> "一卡通余额、月度消费统计与交易流水"
                        },
                    actions = {
                        IconButton(
                            onClick = viewModel::refreshCampusCard,
                            enabled = !state.loading,
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "刷新校园卡")
                        }
                    },
                )
                if (state.loading) {
                    LinearProgressIndicator(
                        modifier =
                            Modifier.fillMaxWidth().semantics {
                                contentDescription = "正在刷新校园卡"
                            }
                    )
                }
            }
        }
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val wideMetrics = maxWidth >= 600.dp
            val wideAnalytics = maxWidth >= 720.dp
            val transactions = state.transactions
            val records = transactions?.records.orEmpty()

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding =
                    PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (session == null) {
                    item(key = "offline-banner", contentType = "banner") {
                        InfoBanner(
                            text =
                                if (hasAnyCachedData) {
                                    "当前未登录学校账号，以下为本地只读缓存"
                                } else {
                                    state.error ?: "请先登录学校账号后刷新校园卡"
                                },
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            action = {
                                TextButton(onClick = viewModel::requestLogin) { Text("去登录") }
                            },
                        )
                    }
                } else {
                    state.error?.let { error ->
                        item(key = "error-banner", contentType = "banner") {
                            InfoBanner(
                                text = error,
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                action = {
                                    TextButton(onClick = viewModel::refreshCampusCard) {
                                        Text("重试")
                                    }
                                },
                            )
                        }
                    }
                }

                item(key = "hero-card", contentType = "hero") {
                    CampusCardHeroPanel(
                        overview = state.overview,
                        loading = state.loadingOverview,
                    )
                }

                item(key = "month-switcher", contentType = "month-switcher") {
                    MonthSwitcherRow(
                        selectedMonth = selectedMonth,
                        currentMonth = currentMonth,
                        onSelectMonth = { next ->
                            focusManager.clearFocus()
                            viewModel.selectCampusCardMonth(next.monthKey())
                        },
                    )
                }

                item(key = "monthly-metrics", contentType = "metrics") {
                    MonthlyMetricsGrid(
                        summary = state.summary,
                        wide = wideMetrics,
                    )
                }

                if (wideAnalytics) {
                    item(key = "analytics-wide", contentType = "analytics-wide") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Panel(modifier = Modifier.weight(1.25f)) {
                                DailyChartContent(
                                    summary = state.summary,
                                    selectedDay = state.filter.day,
                                    onSelectDay = { day ->
                                        viewModel.setCampusCardFilter(
                                            state.filter.copy(day = day)
                                        )
                                    },
                                )
                            }
                            Panel(modifier = Modifier.weight(1f)) {
                                CategoryBreakdownContent(
                                    categories = state.summary?.categories.orEmpty(),
                                    loading = state.loadingOverview && state.summary == null,
                                    selectedTypeId = state.filter.typeId,
                                    onSelectType = { typeId ->
                                        val next =
                                            if (state.filter.typeId == typeId) null else typeId
                                        viewModel.setCampusCardFilter(
                                            state.filter.copy(typeId = next)
                                        )
                                    },
                                )
                            }
                        }
                    }
                } else {
                    item(key = "daily-chart", contentType = "daily-chart") {
                        Panel {
                            DailyChartContent(
                                summary = state.summary,
                                selectedDay = state.filter.day,
                                onSelectDay = { day ->
                                    viewModel.setCampusCardFilter(state.filter.copy(day = day))
                                },
                            )
                        }
                    }
                    item(key = "categories", contentType = "categories") {
                        Panel {
                            CategoryBreakdownContent(
                                categories = state.summary?.categories.orEmpty(),
                                loading = state.loadingOverview && state.summary == null,
                                selectedTypeId = state.filter.typeId,
                                onSelectType = { typeId ->
                                    val next = if (state.filter.typeId == typeId) null else typeId
                                    viewModel.setCampusCardFilter(state.filter.copy(typeId = next))
                                },
                            )
                        }
                    }
                }

                item(key = "transactions-controls", contentType = "transactions-controls") {
                    TransactionFilterPanel(
                        filter = state.filter,
                        searchText = searchText,
                        totalRecords = transactions?.total,
                        currentPage = transactions?.current,
                        totalPages = transactions?.pages,
                        onSearchTextChange = { searchText = it },
                        onSearchClear = {
                            searchText = ""
                            focusManager.clearFocus()
                            viewModel.setCampusCardFilter(state.filter.copy(keyword = ""))
                        },
                        onSearchSubmit = {
                            focusManager.clearFocus()
                            viewModel.setCampusCardFilter(
                                state.filter.copy(keyword = searchText.trim())
                            )
                        },
                        onFilterChange = viewModel::setCampusCardFilter,
                        onResetFilters = {
                            searchText = ""
                            focusManager.clearFocus()
                            viewModel.setCampusCardFilter(TransactionQueryFilter())
                        },
                    )
                }

                when {
                    state.loadingTransactions && records.isEmpty() -> {
                        item(key = "tx-loading", contentType = "tx-empty") {
                            EmptyBlock(
                                text = "正在获取交易流水…",
                                supportingText = "已通过限速队列串行请求学校平台接口",
                            )
                        }
                    }
                    !state.loadingTransactions && records.isEmpty() -> {
                        if (session != null || hasAnyCachedData) {
                            item(key = "tx-empty", contentType = "tx-empty") {
                                if (!state.filter.isDefault) {
                                    EmptyBlock(
                                        text = "当前筛选条件下暂无交易记录",
                                        supportingText = "可调整关键词或点击“重置筛选”查看整月流水",
                                    )
                                } else {
                                    EmptyBlock(text = "本月暂无交易记录")
                                }
                            }
                        }
                    }
                    else -> {
                        itemsIndexed(
                            items = records,
                            key = { index, tx -> "$index-${tx.time}-${tx.amountCents}-${tx.typeId}" },
                            contentType = { _, _ -> "tx-row" },
                        ) { index, tx ->
                            val rowKey = "$index-${tx.time}-${tx.amountCents}"
                            TransactionRowCard(
                                transaction = tx,
                                expanded = expandedRowKey == rowKey,
                                onToggleExpand = {
                                    expandedRowKey = if (expandedRowKey == rowKey) null else rowKey
                                },
                            )
                        }

                        if (transactions != null && transactions.pages > 1) {
                            item(key = "tx-pager", contentType = "tx-pager") {
                                TransactionPagerBar(
                                    current = transactions.current,
                                    pages = transactions.pages,
                                    total = transactions.total,
                                    loading = state.loadingTransactions,
                                    hasPrevious = transactions.hasPrevious,
                                    hasNext = transactions.hasNext,
                                    onPrevious = {
                                        viewModel.loadCampusCardPage(transactions.current - 1)
                                    },
                                    onNext = {
                                        viewModel.loadCampusCardPage(transactions.current + 1)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CampusCardHeroPanel(
    overview: CampusCardOverview?,
    loading: Boolean,
) {
    if (overview != null && overview.cards.isEmpty()) {
        Panel(tonal = true) {
            EmptyBlock(
                text = "学校未返回校园卡信息",
                supportingText = "请确认当前账号已绑定校园卡，或点击右上角刷新重试",
            )
        }
        return
    }

    val primary = overview?.primary
    Panel(tonal = true) {
        Row(
            modifier = Modifier.fillMaxWidth(),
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
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = primary?.name ?: "校园一卡通",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!primary?.maskedAccount.isNullOrBlank()) {
                    Text(
                        text = primary!!.maskedAccount,
                        style =
                            MaterialTheme.typography.labelMedium.copy(
                                fontFeatureSettings = "tnum"
                            ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            if (primary != null) {
                CardStatusBadge(primary)
            } else {
                StatusPill(
                    text = if (loading) "同步中" else "只读",
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = "可用总余额",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = overview?.let { formatYuanFromCents(it.totalBalanceCents) } ?: "—",
            style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurface,
        )

        if (primary != null) {
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BalanceSubItem(
                    label = "卡内余额",
                    value = formatYuanFromCents(primary.cardBalanceCents),
                    modifier = Modifier.weight(1f),
                )
                BalanceSubItem(
                    label = "未结算/圈存",
                    value =
                        formatYuanFromCents(
                            primary.pendingCents,
                            signed = primary.pendingCents != 0L,
                        ),
                    modifier = Modifier.weight(1f),
                )
                BalanceSubItem(
                    label =
                        primary.accounts.singleOrNull()?.name?.ifBlank { "电子账户" } ?: "电子账户",
                    value = formatYuanFromCents(primary.electronicCents),
                    modifier = Modifier.weight(1f),
                )
            }

            if (overview.cards.size > 1) {
                Spacer(Modifier.height(10.dp))
                overview.cards.drop(1).forEach { extra ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${extra.name} ${extra.maskedAccount}".trim(),
                            style =
                                MaterialTheme.typography.bodySmall.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = formatYuanFromCents(extra.balanceCents),
                            style =
                                MaterialTheme.typography.labelLarge.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                        )
                    }
                }
            }

            if (overview.abnormal || overview.totalDebtCents > 0L) {
                Spacer(Modifier.height(10.dp))
                InfoBanner(
                    text =
                        buildString {
                            if (overview.abnormal) {
                                append("检测到校园卡处于挂失或冻结状态。")
                            }
                            if (overview.totalDebtCents > 0L) {
                                append("当前待缴欠费 ${formatYuanFromCents(overview.totalDebtCents)}。")
                            }
                            append("本应用仅提供只读查询，请通过学校官方服务大厅处理卡务。")
                        },
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    }
}

@Composable
private fun CardStatusBadge(card: CampusCardItem) {
    val (label, bg, fg) =
        when {
            card.lost && card.frozen ->
                Triple(
                    "已挂失 · 已冻结",
                    MaterialTheme.colorScheme.errorContainer,
                    MaterialTheme.colorScheme.onErrorContainer,
                )
            card.lost ->
                Triple(
                    "已挂失",
                    MaterialTheme.colorScheme.errorContainer,
                    MaterialTheme.colorScheme.onErrorContainer,
                )
            card.frozen ->
                Triple(
                    "已冻结",
                    MaterialTheme.colorScheme.errorContainer,
                    MaterialTheme.colorScheme.onErrorContainer,
                )
            card.debtCents > 0L ->
                Triple(
                    "待缴 ${formatYuanFromCents(card.debtCents)}",
                    MaterialTheme.colorScheme.tertiaryContainer,
                    MaterialTheme.colorScheme.onTertiaryContainer,
                )
            else ->
                Triple(
                    "正常",
                    MaterialTheme.colorScheme.primaryContainer,
                    MaterialTheme.colorScheme.onPrimaryContainer,
                )
        }
    StatusPill(text = label, containerColor = bg, contentColor = fg)
}

@Composable
private fun BalanceSubItem(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MonthSwitcherRow(
    selectedMonth: YearMonth,
    currentMonth: YearMonth,
    onSelectMonth: (YearMonth) -> Unit,
) {
    val canGoNext = selectedMonth.isBefore(currentMonth)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { onSelectMonth(selectedMonth.minusMonths(1)) }) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                    contentDescription = "上个月",
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text =
                        String.format(
                            Locale.US,
                            "%d 年 %02d 月",
                            selectedMonth.year,
                            selectedMonth.monthValue,
                        ),
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                )
                if (selectedMonth != currentMonth) {
                    TextButton(onClick = { onSelectMonth(currentMonth) }) { Text("回到本月") }
                }
            }
            IconButton(
                onClick = { onSelectMonth(selectedMonth.plusMonths(1)) },
                enabled = canGoNext,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = "下个月",
                )
            }
        }
    }
}

@Composable
private fun MonthlyMetricsGrid(
    summary: CampusCardMonthlySummary?,
    wide: Boolean,
) {
    val expenseValue = summary?.let { formatYuanFromCents(it.expensesCents) } ?: "—"
    val expenseSupport = summary?.let { "${it.spendingDays.size} 天有消费" } ?: "月度总支出"
    val incomeValue = summary?.let { formatYuanFromCents(it.incomeCents) } ?: "—"
    val incomeSupport =
        summary?.let { "净支出 ${formatYuanFromCents(it.netCents)}" } ?: "充值与补助入账"
    val avgValue = summary?.let { formatYuanFromCents(it.dailyAverageCents) } ?: "—"
    val avgSupport =
        summary?.let {
            if (it.daily.isEmpty()) "本月尚无统计天数" else "按已过 ${it.daily.size} 天计"
        } ?: "每日平均支出"
    val peakValue = summary?.peakDay?.let { formatYuanFromCents(it.amountCents) } ?: "—"
    val peakSupport = summary?.peakDay?.date?.drop(5) ?: "单日峰值"

    if (wide) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MetricTile(
                label = "本月支出",
                value = expenseValue,
                supportingText = expenseSupport,
                emphasized = true,
                modifier = Modifier.weight(1f),
            )
            MetricTile(
                label = "本月入账",
                value = incomeValue,
                supportingText = incomeSupport,
                modifier = Modifier.weight(1f),
            )
            MetricTile(
                label = "日均消费",
                value = avgValue,
                supportingText = avgSupport,
                modifier = Modifier.weight(1f),
            )
            MetricTile(
                label = "单日最高",
                value = peakValue,
                supportingText = peakSupport,
                modifier = Modifier.weight(1f),
            )
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MetricTile(
                    label = "本月支出",
                    value = expenseValue,
                    supportingText = expenseSupport,
                    emphasized = true,
                    modifier = Modifier.weight(1f),
                )
                MetricTile(
                    label = "本月入账",
                    value = incomeValue,
                    supportingText = incomeSupport,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MetricTile(
                    label = "日均消费",
                    value = avgValue,
                    supportingText = avgSupport,
                    modifier = Modifier.weight(1f),
                )
                MetricTile(
                    label = "单日最高",
                    value = peakValue,
                    supportingText = peakSupport,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun DailyChartContent(
    summary: CampusCardMonthlySummary?,
    selectedDay: String?,
    onSelectDay: (String?) -> Unit,
) {
    SectionHeading(
        title = "每日消费趋势",
        supportingText = "点按柱体可按当日筛选流水，虚线为日均消费",
        action = {
            if (selectedDay != null) {
                TextButton(onClick = { onSelectDay(null) }) { Text("清除日期") }
            }
        },
    )
    Spacer(Modifier.height(10.dp))
    DailySpendingChart(
        daily = summary?.daily.orEmpty(),
        selectedFilterDay = selectedDay,
        onFilterDayChange = onSelectDay,
    )
}

@Composable
private fun CategoryBreakdownContent(
    categories: List<SpendingCategory>,
    loading: Boolean,
    selectedTypeId: String?,
    onSelectType: (String) -> Unit,
) {
    SectionHeading(
        title = "消费构成",
        supportingText = "点击分类联动筛选下方交易流水",
    )
    Spacer(Modifier.height(12.dp))
    if (categories.isEmpty()) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (loading) "正在汇总分类占比…" else "本月暂无分类数据",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    val totalCents = remember(categories) { categories.sumOf { it.amountCents }.coerceAtLeast(1L) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        categories.forEach { category ->
            val selected = selectedTypeId != null && selectedTypeId == category.typeId
            val fraction =
                (category.amountCents.toFloat() / totalCents.toFloat()).coerceIn(0.02f, 1f)
            val percent = category.amountCents * 100.0 / totalCents.toDouble()
            Surface(
                color =
                    if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    else MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MaterialTheme.shapes.small,
                border =
                    BorderStroke(
                        1.dp,
                        if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    ),
                modifier =
                    Modifier.fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .clickable(
                            enabled = category.typeId.isNotBlank(),
                            onClickLabel = "按 ${category.name} 筛选流水",
                        ) {
                            onSelectType(category.typeId)
                        },
            ) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = category.name,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text =
                                String.format(
                                    Locale.US,
                                    "%.1f%% · %s",
                                    percent,
                                    formatYuanFromCents(category.amountCents),
                                ),
                            style =
                                MaterialTheme.typography.labelMedium.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier =
                            Modifier.fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    ) {
                        Box(
                            modifier =
                                Modifier.fillMaxWidth(fraction)
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.secondary
                                        else MaterialTheme.colorScheme.primary
                                    )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TransactionFilterPanel(
    filter: TransactionQueryFilter,
    searchText: String,
    totalRecords: Int?,
    currentPage: Int?,
    totalPages: Int?,
    onSearchTextChange: (String) -> Unit,
    onSearchClear: () -> Unit,
    onSearchSubmit: () -> Unit,
    onFilterChange: (TransactionQueryFilter) -> Unit,
    onResetFilters: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeading(
            title = "交易流水",
            supportingText =
                if (totalRecords != null) {
                    "共 $totalRecords 笔 · 第 ${currentPage ?: 1}/${maxOf(totalPages ?: 1, 1)} 页"
                } else {
                    "支持按日期、分类、商户关键词与金额排序筛选"
                },
            action = {
                if (!filter.isDefault) {
                    TextButton(onClick = onResetFilters) { Text("重置筛选") }
                }
            },
        )

        OutlinedTextField(
            value = searchText,
            onValueChange = onSearchTextChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("搜索商户关键字（如食堂、超市、开水房）") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = {
                if (searchText.isNotEmpty()) {
                    IconButton(onClick = onSearchClear) {
                        Icon(Icons.Outlined.Clear, contentDescription = "清除商户搜索")
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearchSubmit() }),
            shape = MaterialTheme.shapes.small,
        )

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            filter.day?.let { activeDay ->
                AppFilterChip(
                    selected = true,
                    onClick = { onFilterChange(filter.copy(day = null)) },
                    label = { Text("${activeDay.drop(5)} ×") },
                )
            }
            AppFilterChip(
                selected = filter.sortByAmountDesc,
                onClick = {
                    onFilterChange(filter.copy(sortByAmountDesc = !filter.sortByAmountDesc))
                },
                label = {
                    Text(if (filter.sortByAmountDesc) "金额从高到低" else "最新优先")
                },
            )
            CARD_TYPE_FILTERS.forEach { (typeId, label) ->
                AppFilterChip(
                    selected = filter.typeId == typeId,
                    onClick = { onFilterChange(filter.copy(typeId = typeId)) },
                    label = { Text(label) },
                )
            }
        }
    }
}

@Composable
private fun TransactionRowCard(
    transaction: CampusCardTransaction,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
) {
    val isIncome = transaction.direction == TransactionDirection.INCOME
    val meal =
        if (!isIncome) remember(transaction.time) { mealLabel(transaction.time) } else null
    val shortTime =
        remember(transaction.time) {
            if (transaction.time.length >= 16) transaction.time.substring(5, 16)
            else transaction.time.ifBlank { "时间未知" }
        }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier =
                Modifier.fillMaxWidth()
                    .clickable(
                        onClickLabel = if (expanded) "收起流水详情" else "展开流水详情",
                        onClick = onToggleExpand,
                    )
                    .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = transaction.merchant,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = if (expanded) 3 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = shortTime,
                            style =
                                MaterialTheme.typography.labelSmall.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        StatusPill(
                            text = transaction.typeLabel,
                            containerColor =
                                if (isIncome) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor =
                                if (isIncome) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (meal != null) {
                            StatusPill(
                                text = meal,
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }
                Text(
                    text = formatYuanFromCents(transaction.signedCents, signed = true),
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    color =
                        if (isIncome) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface,
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    )
                    Spacer(Modifier.height(2.dp))
                    KeyValueRow(label = "入账/消费时间", value = transaction.time.ifBlank { "未知" })
                    KeyValueRow(label = "商户/摘要", value = transaction.merchant)
                    KeyValueRow(
                        label = "收支方向",
                        value = if (isIncome) "入账" else "支出",
                    )
                    KeyValueRow(label = "交易分类", value = transaction.typeLabel)
                    if (meal != null) {
                        KeyValueRow(label = "消费时段", value = meal)
                    }
                    KeyValueRow(
                        label = "金额",
                        value = formatYuanFromCents(transaction.signedCents, signed = true),
                    )
                }
            }
        }
    }
}

@Composable
private fun TransactionPagerBar(
    current: Int,
    pages: Int,
    total: Int,
    loading: Boolean,
    hasPrevious: Boolean,
    hasNext: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedButton(
            onClick = onPrevious,
            enabled = hasPrevious && !loading,
        ) {
            Text("上一页")
        }
        Text(
            text = "第 $current / $pages 页 · 共 $total 笔",
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(
            onClick = onNext,
            enabled = hasNext && !loading,
        ) {
            Text("下一页")
        }
    }
}
