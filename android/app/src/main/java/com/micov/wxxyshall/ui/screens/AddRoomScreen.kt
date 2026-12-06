package com.micov.wxxyshall.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.micov.wxxyshall.data.cache.SchoolOptionKeys
import com.micov.wxxyshall.domain.NotificationMode
import com.micov.wxxyshall.domain.Option
import com.micov.wxxyshall.domain.Target
import com.micov.wxxyshall.domain.TargetDraft
import com.micov.wxxyshall.ui.AppViewModel
import com.micov.wxxyshall.ui.components.AppFilterChip
import com.micov.wxxyshall.ui.components.PageTopBar
import com.micov.wxxyshall.ui.components.Panel
import com.micov.wxxyshall.ui.components.StatusPill
import kotlinx.coroutines.launch

private val NOTIFY_TIME_REGEX = Regex("^([01]\\d|2[0-3]):[0-5]\\d$")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddRoomScreen(
    viewModel: AppViewModel,
    existing: Target?,
    onBack: () -> Unit,
    onSaved: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val optionSnapshots by viewModel.optionSnapshots.collectAsStateWithLifecycle()
    var campus by rememberSaveable(existing?.key) { mutableStateOf(existing?.campus.orEmpty()) }
    var building by rememberSaveable(existing?.key) { mutableStateOf(existing?.building.orEmpty()) }
    var room by rememberSaveable(existing?.key) { mutableStateOf(existing?.room.orEmpty()) }
    var label by rememberSaveable(existing?.key) { mutableStateOf(existing?.label.orEmpty()) }
    var interval by
        rememberSaveable(existing?.key) {
            mutableStateOf((existing?.pollIntervalMinutes ?: 60).toString())
        }
    var notifyMode by
        rememberSaveable(existing?.key) {
            mutableStateOf(existing?.notifyMode ?: NotificationMode.ALERT)
        }
    var notifyTime by
        rememberSaveable(existing?.key) { mutableStateOf(existing?.notifyTime ?: "08:00") }
    var threshold by
        rememberSaveable(existing?.key) {
            mutableStateOf((existing?.lowBalanceThreshold ?: 10.0).toString())
        }
    val campuses = optionSnapshots[SchoolOptionKeys.CAMPUSES]?.options.orEmpty()
    val buildings = optionSnapshots[SchoolOptionKeys.buildings(campus)]?.options.orEmpty()
    val rooms = optionSnapshots[SchoolOptionKeys.rooms(campus, building)]?.options.orEmpty()
    var loadingOptions by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    val intervalValue = interval.toIntOrNull()
    val intervalInvalid =
        interval.isNotBlank() && (intervalValue == null || intervalValue !in 15..10_080)
    val thresholdValue = threshold.toDoubleOrNull()
    val thresholdInvalid =
        threshold.isNotBlank() &&
            (thresholdValue == null || !thresholdValue.isFinite() || thresholdValue < 0.0)
    val notifyTimeInvalid =
        notifyMode == NotificationMode.DAILY &&
            notifyTime.isNotBlank() &&
            !NOTIFY_TIME_REGEX.matches(notifyTime)

    suspend fun loadInitialOptions() {
        loadingOptions = true
        error = ""
        try {
            viewModel.loadCampuses(force = true).onFailure { error = it.message ?: "校区加载失败" }
            if (campus.isNotBlank()) {
                viewModel.loadBuildings(campus, force = true).onFailure {
                    error = it.message ?: "楼栋加载失败"
                }
            }
            if (campus.isNotBlank() && building.isNotBlank()) {
                viewModel.loadRooms(campus, building, force = true).onFailure {
                    error = it.message ?: "房间加载失败"
                }
            }
        } finally {
            loadingOptions = false
        }
    }

    // Existing room/configuration is already local. Load choices only when a selector opens.
    fun loadChoices(level: Int, force: Boolean = false) {
        if (loadingOptions) return
        scope.launch {
            loadingOptions = true
            error = ""
            try {
                val result =
                    when (level) {
                        0 -> viewModel.loadCampuses(force)
                        1 -> viewModel.loadBuildings(campus, force)
                        else -> viewModel.loadRooms(campus, building, force)
                    }
                result.onFailure { error = it.message ?: "选项加载失败，当前配置仍可编辑和保存" }
            } finally {
                loadingOptions = false
            }
        }
    }

    Scaffold(
        topBar = {
            Column {
                PageTopBar(
                    title = if (existing == null) "添加宿舍" else "编辑宿舍",
                    subtitle =
                        if (existing == null) {
                            "选择学校房间并设置后台采集与提醒"
                        } else {
                            "${existing.campus} · ${existing.building} ${existing.room}"
                        },
                    onBack = onBack,
                )
                if (loadingOptions || saving) {
                    LinearProgressIndicator(
                        modifier =
                            Modifier.fillMaxWidth().semantics {
                                contentDescription = if (saving) "正在保存宿舍配置" else "正在加载宿舍选项"
                            }
                    )
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "intro") {
                Panel(tonal = true) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = if (existing == null) "监控目标" else "已保存配置",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.semantics { heading() },
                            )
                            Text(
                                text =
                                    if (existing == null) {
                                        "保存后会立即加入后台采集队列，数据仅保存在本机。"
                                    } else {
                                        "不会重复请求完整房间列表；展开选择框时才刷新学校选项。"
                                    },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        StatusPill(
                            text = if (existing == null) "新建" else "已保存",
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }
            item(key = "campus") {
                SelectionField(
                    label = "校区",
                    value = optionName(campuses, campus),
                    options = campuses,
                    enabled = !saving,
                    loading = loadingOptions,
                    onOpen = { loadChoices(0) },
                    onRefresh = { loadChoices(0, force = true) },
                    onSelected = { option ->
                        if (option.value != campus) {
                            campus = option.value
                            building = ""
                            room = ""
                        }
                    },
                )
            }
            item(key = "building") {
                SelectionField(
                    label = "楼栋",
                    value = optionName(buildings, building),
                    options = buildings,
                    enabled = campus.isNotBlank() && !saving,
                    loading = loadingOptions,
                    onOpen = { loadChoices(1) },
                    onRefresh = { loadChoices(1, force = true) },
                    onSelected = { option ->
                        if (option.value != building) {
                            building = option.value
                            room = ""
                        }
                    },
                )
            }
            item(key = "room") {
                SelectionField(
                    label = "房间",
                    value = optionName(rooms, room),
                    options = rooms,
                    enabled = building.isNotBlank() && !saving,
                    loading = loadingOptions,
                    onOpen = { loadChoices(2) },
                    onRefresh = { loadChoices(2, force = true) },
                    onSelected = { room = it.value },
                )
            }
            if (!loadingOptions && error.isNotBlank()) {
                item(key = "retry-options") {
                    OutlinedButton(
                        onClick = { scope.launch { loadInitialOptions() } },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("刷新校区、楼栋和房间选项")
                    }
                }
            }
            item(key = "label") {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("显示名称") },
                    placeholder = { Text("例如：3 号楼 502") },
                    enabled = !saving,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item(key = "interval") {
                OutlinedTextField(
                    value = interval,
                    onValueChange = { interval = it.filter(Char::isDigit) },
                    label = { Text("采集周期（分钟）") },
                    isError = intervalInvalid,
                    enabled = !saving,
                    supportingText = {
                        Text(
                            if (intervalInvalid) {
                                "请输入 15 到 10080 之间的分钟数"
                            } else {
                                "Android 后台最短为 15 分钟"
                            }
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item(key = "notify-mode") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "通知方式",
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.semantics { heading() },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NotificationMode.entries.forEach { mode ->
                            AppFilterChip(
                                selected = notifyMode == mode,
                                onClick = { notifyMode = mode },
                                enabled = !saving,
                                label = {
                                    Text(
                                        when (mode) {
                                            NotificationMode.ALERT -> "低余额"
                                            NotificationMode.DAILY -> "每日"
                                            NotificationMode.NONE -> "关闭"
                                        }
                                    )
                                },
                            )
                        }
                    }
                }
            }
            item(key = "threshold") {
                OutlinedTextField(
                    value = threshold,
                    onValueChange = { threshold = it.replace(',', '.') },
                    label = { Text("低余额阈值（kWh）") },
                    isError = thresholdInvalid,
                    enabled = !saving,
                    supportingText =
                        if (thresholdInvalid) {
                            { Text("请输入大于或等于 0 的数字") }
                        } else {
                            null
                        },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (notifyMode == NotificationMode.DAILY) {
                item(key = "notify-time") {
                    OutlinedTextField(
                        value = notifyTime,
                        onValueChange = { notifyTime = it },
                        label = { Text("每日通知时间（HH:MM）") },
                        placeholder = { Text("例如：08:00") },
                        isError = notifyTimeInvalid,
                        enabled = !saving,
                        supportingText =
                            if (notifyTimeInvalid) {
                                { Text("请输入有效的 24 小时制时间，例如 08:00 或 21:30") }
                            } else {
                                null
                            },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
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
            item(key = "save") {
                val formValid =
                    campus.isNotBlank() &&
                        building.isNotBlank() &&
                        room.isNotBlank() &&
                        !intervalInvalid &&
                        intervalValue != null &&
                        !thresholdInvalid &&
                        thresholdValue != null &&
                        !notifyTimeInvalid &&
                        (notifyMode != NotificationMode.DAILY ||
                            NOTIFY_TIME_REGEX.matches(notifyTime))
                Button(
                    enabled = !saving && formValid,
                    onClick = {
                        val draft =
                            TargetDraft(
                                campus = campus,
                                building = building,
                                room = room,
                                label = label,
                                pollIntervalMinutes = intervalValue ?: 0,
                                notifyMode = notifyMode,
                                notifyTime = notifyTime,
                                lowBalanceThreshold = thresholdValue ?: -1.0,
                            )
                        scope.launch {
                            saving = true
                            error = ""
                            try {
                                viewModel
                                    .saveTarget(existing, draft)
                                    .onSuccess { onSaved() }
                                    .onFailure { error = it.message ?: "保存失败" }
                            } finally {
                                saving = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                ) {
                    Text(if (saving) "保存中…" else "保存配置")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionField(
    label: String,
    value: String,
    options: List<Option>,
    enabled: Boolean = true,
    loading: Boolean = false,
    onOpen: () -> Unit = {},
    onRefresh: () -> Unit = {},
    onSelected: (Option) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = {
            if (enabled) {
                expanded = it
                if (it) onOpen()
            }
        },
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            label = { Text(label) },
            trailingIcon = { Icon(Icons.Outlined.ArrowDropDown, contentDescription = null) },
            modifier = Modifier.fillMaxWidth().menuAnchor(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (loading) DropdownMenuItem(text = { Text("正在更新选项…") }, onClick = {}, enabled = false)
            if (!loading && options.isEmpty())
                DropdownMenuItem(text = { Text("暂无选项，可关闭后重试") }, onClick = {}, enabled = false)
            DropdownMenuItem(text = { Text("刷新选项") }, onClick = onRefresh, enabled = !loading)
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.name) },
                    onClick = {
                        expanded = false
                        onSelected(option)
                    },
                )
            }
        }
    }
}

private fun optionName(options: List<Option>, value: String): String =
    options.firstOrNull { it.value == value }?.name ?: value
