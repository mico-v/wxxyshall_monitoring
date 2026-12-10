package com.micov.wxxyshall.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import com.micov.wxxyshall.domain.Reading
import com.micov.wxxyshall.domain.ReadingSort
import com.micov.wxxyshall.domain.ReadingTableSummary
import com.micov.wxxyshall.domain.Target
import com.micov.wxxyshall.ui.AppViewModel
import com.micov.wxxyshall.ui.components.AppFilterChip
import com.micov.wxxyshall.ui.components.EmptyBlock
import com.micov.wxxyshall.ui.components.PageTopBar
import com.micov.wxxyshall.ui.components.formatBalance
import com.micov.wxxyshall.ui.components.formatDateTime
import com.micov.wxxyshall.ui.components.formatFullDateTime
import java.util.Locale
import kotlinx.coroutines.launch

private val DAY_FILTERS =
    listOf(1 to "1天", 3 to "3天", 7 to "7天", 30 to "30天", 90 to "90天", 0 to "全部")

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ReadingTableScreen(viewModel: AppViewModel, target: Target?, onBack: () -> Unit) {
    if (target == null) {
        Scaffold(topBar = { PageTopBar(title = "历史数据", onBack = onBack) }) { padding ->
            EmptyBlock("找不到该宿舍", Modifier.padding(padding))
        }
        return
    }

    var days by rememberSaveable { mutableIntStateOf(7) }
    var sort by rememberSaveable { mutableStateOf(ReadingSort.NEWEST) }
    var expandedId by rememberSaveable { mutableStateOf<Long?>(null) }
    var exporting by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    val pagingData =
        remember(target.key, days, sort) { viewModel.pagedReadings(target.key, days, sort) }
    val readings = pagingData.collectAsLazyPagingItems()
    val summaryFlow = remember(target.key, days) { viewModel.readingSummary(target.key, days) }
    val summary by
        summaryFlow.collectAsStateWithLifecycle(
            initialValue = ReadingTableSummary(0, null, null, null, null)
        )

    fun export() {
        if (exporting) return
        scope.launch {
            exporting = true
            runCatching { viewModel.exportReadingsCsv(target.key, days) }
                .onSuccess { file ->
                    val uri =
                        androidx.core.content.FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.files",
                            file,
                        )
                    val intent =
                        Intent(Intent.ACTION_SEND).apply {
                            type = "text/csv"
                            putExtra(Intent.EXTRA_SUBJECT, "${target.label} 电费数据")
                            putExtra(Intent.EXTRA_STREAM, uri)
                            clipData = android.content.ClipData.newRawUri("电费历史", uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                    context.startActivity(Intent.createChooser(intent, "导出数据表"))
                }
                .onFailure { snackbar.showSnackbar(it.message ?: "导出失败") }
            exporting = false
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            Column {
                PageTopBar(
                    title = "历史读数明细",
                    subtitle = "${target.label} · ${target.campus} ${target.building} ${target.room}",
                    onBack = onBack,
                    actions = {
                        IconButton(onClick = ::export, enabled = !exporting) {
                            Icon(Icons.Outlined.Share, contentDescription = "导出 CSV 数据表")
                        }
                    },
                )
                if (exporting || readings.loadState.refresh is LoadState.Loading) {
                    LinearProgressIndicator(
                        modifier =
                            Modifier.fillMaxWidth().semantics {
                                contentDescription = if (exporting) "正在导出 CSV" else "正在加载历史数据"
                            }
                    )
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            state = listState,
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            item(key = "table-meta", contentType = "header") {
                Column(
                    modifier =
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = target.label,
                                style = MaterialTheme.typography.titleLarge,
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
                        Text(
                            text = "已加载 ${readings.itemCount} / ${summary.sampleCount}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    RangeFilters(
                        days = days,
                        sort = sort,
                        onDays = { days = it },
                        onSort = {
                            sort =
                                if (sort == ReadingSort.NEWEST) {
                                    ReadingSort.OLDEST
                                } else {
                                    ReadingSort.NEWEST
                                }
                        },
                    )
                    SummaryBand(summary)
                    Text(
                        text = "点击任意行展开学校返回的全部指标，并可复制当前记录。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            stickyHeader(key = "table-header", contentType = "sticky-header") { TableHeader() }

            when {
                readings.loadState.refresh is LoadState.Loading && readings.itemCount == 0 -> {
                    item(key = "loading", contentType = "loading") {
                        Text(
                            text = "正在加载历史数据…",
                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                readings.loadState.refresh is LoadState.Error -> {
                    item(key = "error", contentType = "error") {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text =
                                    (readings.loadState.refresh as LoadState.Error).error.message
                                        ?: "数据加载失败",
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                            TextButton(onClick = { readings.retry() }) { Text("重试") }
                        }
                    }
                }
                readings.itemCount == 0 -> {
                    item(key = "empty", contentType = "empty") { EmptyBlock("当前范围内暂无读数") }
                }
                else -> {
                    items(
                        count = readings.itemCount,
                        key = readings.itemKey { it.id },
                        contentType = readings.itemContentType { "reading" },
                    ) { index ->
                        val reading = readings[index] ?: return@items
                        val adjacentIndex = if (sort == ReadingSort.NEWEST) index + 1 else index - 1
                        val adjacent =
                            adjacentIndex
                                .takeIf { it in 0 until readings.itemCount }
                                ?.let { readings.peek(it) }
                        TableReadingRow(
                            index = index,
                            reading = reading,
                            adjacent = adjacent,
                            expanded = expandedId == reading.id,
                            onClick = {
                                expandedId = if (expandedId == reading.id) null else reading.id
                            },
                            onCopy = {
                                clipboard.setText(AnnotatedString(reading.toClipboardText()))
                                scope.launch { snackbar.showSnackbar("本行数据已复制") }
                            },
                        )
                    }
                }
            }

            if (readings.loadState.append is LoadState.Loading) {
                item(key = "append-loading", contentType = "append-loading") {
                    LinearProgressIndicator(
                        modifier =
                            Modifier.fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 20.dp)
                                .semantics { contentDescription = "正在加载更多历史数据" }
                    )
                }
            }
        }
    }
}

@Composable
private fun RangeFilters(days: Int, sort: ReadingSort, onDays: (Int) -> Unit, onSort: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        DAY_FILTERS.forEach { (value, label) ->
            AppFilterChip(
                selected = days == value,
                onClick = { onDays(value) },
                label = { Text(label) },
            )
        }
        AppFilterChip(
            selected = true,
            onClick = onSort,
            label = { Text(if (sort == ReadingSort.NEWEST) "最新在前" else "最早在前") },
        )
    }
}

@Composable
private fun SummaryBand(summary: ReadingTableSummary) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            SummaryMetric("记录数", summary.sampleCount.toString(), Modifier.weight(1f))
            SummaryMetric(
                "最低余额",
                summary.minSurplus?.let(::formatBalance) ?: "—",
                Modifier.weight(1f),
            )
            SummaryMetric(
                "最高余额",
                summary.maxSurplus?.let(::formatBalance) ?: "—",
                Modifier.weight(1f),
            )
            SummaryMetric(
                "最近采集",
                summary.lastEpoch?.let(::formatDateTime) ?: "—",
                Modifier.weight(1.2f),
            )
        }
    }
}

@Composable
private fun SummaryMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(horizontal = 6.dp).semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TableHeader() {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 0.dp,
        modifier = Modifier.semantics { heading() },
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HeaderCell("时间", 1.45f)
                HeaderCell("余额", 0.85f, TextAlign.End)
                HeaderCell("总用电", 0.85f, TextAlign.End)
                HeaderCell("较上次", 0.85f, TextAlign.End)
            }
            HorizontalDivider()
        }
    }
}

@Composable
private fun RowScope.HeaderCell(
    text: String,
    weight: Float,
    textAlign: TextAlign = TextAlign.Start,
) {
    Text(
        text = text,
        modifier = Modifier.weight(weight),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = textAlign,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun TableReadingRow(
    index: Int,
    reading: Reading,
    adjacent: Reading?,
    expanded: Boolean,
    onClick: () -> Unit,
    onCopy: () -> Unit,
) {
    val delta =
        if (adjacent?.surplusCharge != null && reading.surplusCharge != null) {
            reading.surplusCharge - adjacent.surplusCharge
        } else {
            null
        }
    val deltaText =
        delta?.let {
            val prefix = if (it > 0) "+" else ""
            "$prefix${String.format(Locale.US, "%.2f", it)}"
        } ?: "—"
    val deltaColor =
        when {
            delta == null || kotlin.math.abs(delta) < 0.005 ->
                MaterialTheme.colorScheme.onSurfaceVariant
            delta > 0 -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.error
        }
    val background =
        if (index % 2 == 0) {
            MaterialTheme.colorScheme.surface
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f)
        }
    val rowDescription =
        remember(reading.id, reading.epoch, reading.surplusCharge, reading.totalUsage, deltaText) {
            buildString {
                append("时间 ${formatFullDateTime(reading.epoch)}，")
                append("余额 ${formatBalance(reading.surplusCharge)} 千瓦时，")
                append("总用电 ${formatBalance(reading.totalUsage)} 千瓦时，")
                append("较上次变化 $deltaText")
            }
        }
    val timeLabel = remember(reading.epoch) { shortTime(reading.epoch) }

    Column(modifier = Modifier.fillMaxWidth().background(background)) {
        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .clickable(onClickLabel = if (expanded) "收起详情" else "展开详情", onClick = onClick)
                    .semantics(mergeDescendants = true) {
                        stateDescription = if (expanded) "已展开" else "已收起"
                        contentDescription = rowDescription
                    }
                    .padding(horizontal = 12.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BodyCell(timeLabel, 1.45f)
            BodyCell(formatBalance(reading.surplusCharge), 0.85f, TextAlign.End)
            BodyCell(formatBalance(reading.totalUsage), 0.85f, TextAlign.End)
            BodyCell(deltaText, 0.85f, TextAlign.End, deltaColor)
        }
        if (expanded) {
            ExpandedReadingDetails(reading, onCopy)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
    }
}

@Composable
private fun RowScope.BodyCell(
    text: String,
    weight: Float,
    textAlign: TextAlign = TextAlign.Start,
    color: Color = MaterialTheme.colorScheme.onSurface,
) {
    Text(
        text = text,
        modifier = Modifier.weight(weight),
        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
        color = color,
        textAlign = textAlign,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun ExpandedReadingDetails(reading: Reading, onCopy: () -> Unit) {
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = formatFullDateTime(reading.epoch),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
        reading.show.forEach { (label, value) ->
            Row(
                modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(text = value, style = MaterialTheme.typography.bodySmall)
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onCopy) { Text("复制本行") }
        }
    }
}

private fun shortTime(epochSeconds: Long): String = formatFullDateTime(epochSeconds).drop(5)

private fun Reading.toClipboardText(): String = buildString {
    append(formatFullDateTime(epoch))
    append('\t')
    append(formatBalance(surplusCharge))
    append('\t')
    append(formatBalance(totalUsage))
    show.forEach { (key, value) ->
        append('\t')
        append(key)
        append('=')
        append(value)
    }
}
