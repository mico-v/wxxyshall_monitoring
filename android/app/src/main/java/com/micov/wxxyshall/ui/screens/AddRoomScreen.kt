package com.micov.wxxyshall.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.micov.wxxyshall.data.cache.SchoolOptionKeys
import com.micov.wxxyshall.domain.NotificationMode
import com.micov.wxxyshall.domain.Option
import com.micov.wxxyshall.domain.Target
import com.micov.wxxyshall.domain.TargetDraft
import com.micov.wxxyshall.ui.AppViewModel
import com.micov.wxxyshall.ui.components.AdaptiveDialogActions
import com.micov.wxxyshall.ui.components.AppFilterChip
import com.micov.wxxyshall.ui.components.PageTopBar
import com.micov.wxxyshall.ui.components.Panel
import com.micov.wxxyshall.ui.components.StatusPill
import kotlinx.coroutines.launch

private val NOTIFY_TIME_REGEX = Regex("^([01]\\d|2[0-3]):[0-5]\\d$")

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
    var dormColorHex by
        rememberSaveable(existing?.key) {
            mutableStateOf(com.micov.wxxyshall.domain.normalizeHexColor(existing?.colorHex).orEmpty())
        }
    var showColorWheel by remember { mutableStateOf(false) }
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

    com.micov.wxxyshall.ui.theme.DormThemeOverride(dormColorHex) {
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
            item(key = "dorm-color") {
                Panel {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "宿舍专属颜色",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text =
                                if (dormColorHex.isEmpty()) {
                                    "当前跟随应用全局主题色；可为不同宿舍指定独立颜色与桌面小组件配色"
                                } else {
                                    "已启用宿舍独立配色（#$dormColorHex），同步应用于总览、详情页与绑定小组件"
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val presetDormColors =
                            remember {
                                listOf(
                                    com.micov.wxxyshall.domain.ThemePalette.EMERALD,
                                    com.micov.wxxyshall.domain.ThemePalette.MIST,
                                    com.micov.wxxyshall.domain.ThemePalette.IRIS,
                                    com.micov.wxxyshall.domain.ThemePalette.ROSE,
                                    com.micov.wxxyshall.domain.ThemePalette.SAND,
                                )
                            }
                        val presetHexSet =
                            remember(presetDormColors) {
                                presetDormColors
                                    .map { "%06X".format(it.seedRgb and 0xFFFFFFL) }
                                    .toSet()
                            }
                        Row(
                            modifier =
                                Modifier.fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            com.micov.wxxyshall.ui.components.ColorSwatchOption(
                                label = "跟随主题",
                                swatchColor = null,
                                selected = dormColorHex.isEmpty(),
                                onClick = { if (!saving) dormColorHex = "" },
                            )
                            presetDormColors.forEach { preset ->
                                val hex = "%06X".format(preset.seedRgb and 0xFFFFFFL)
                                com.micov.wxxyshall.ui.components.ColorSwatchOption(
                                    label = preset.label,
                                    swatchColor = androidx.compose.ui.graphics.Color(preset.seedRgb),
                                    selected = dormColorHex == hex,
                                    onClick = { if (!saving) dormColorHex = hex },
                                )
                            }
                            val isCustomWheel =
                                dormColorHex.isNotEmpty() && dormColorHex !in presetHexSet
                            com.micov.wxxyshall.ui.components.ColorSwatchOption(
                                label = if (isCustomWheel) "#$dormColorHex" else "颜色轮盘",
                                swatchColor =
                                    dormColorHex
                                        .takeIf { it.isNotEmpty() }
                                        ?.let {
                                            androidx.compose.ui.graphics.Color(
                                                0xFF000000L or it.toLong(16)
                                            )
                                        },
                                selected = isCustomWheel,
                                rainbowRing = true,
                                onClick = { if (!saving) showColorWheel = true },
                            )
                        }
                    }
                }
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
                                colorHex = dormColorHex,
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

    if (showColorWheel) {
        com.micov.wxxyshall.ui.components.ColorWheelPickerDialog(
            title = "选择宿舍专属颜色",
            initialHex =
                dormColorHex.ifBlank {
                    com.micov.wxxyshall.domain.DEFAULT_CUSTOM_THEME_HEX
                },
            onDismiss = { showColorWheel = false },
            onConfirm = { pickedHex ->
                dormColorHex = pickedHex
                showColorWheel = false
            },
            onResetDefault =
                if (dormColorHex.isNotEmpty()) {
                    { dormColorHex = "" }
                } else {
                    null
                },
        )
    }
}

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
    var dialogOpen by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    LaunchedEffect(interactionSource, enabled) {
        interactionSource.interactions.collect { interaction ->
            if (interaction is PressInteraction.Release && enabled) {
                dialogOpen = true
                onOpen()
            }
        }
    }

    OutlinedTextField(
        value = value,
        onValueChange = {},
        readOnly = true,
        enabled = enabled,
        interactionSource = interactionSource,
        label = { Text(label) },
        trailingIcon = {
            IconButton(
                onClick = {
                    if (enabled) {
                        dialogOpen = true
                        onOpen()
                    }
                },
                enabled = enabled,
            ) {
                Icon(Icons.Outlined.ArrowDropDown, contentDescription = "选择$label")
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )

    if (dialogOpen) {
        OptionPickerDialog(
            label = label,
            selectedName = value,
            options = options,
            loading = loading,
            onRefresh = onRefresh,
            onDismiss = { dialogOpen = false },
            onSelected = { option ->
                dialogOpen = false
                onSelected(option)
            },
        )
    }
}

@Composable
private fun OptionPickerDialog(
    label: String,
    selectedName: String,
    options: List<Option>,
    loading: Boolean,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
    onSelected: (Option) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val filtered =
        remember(options, query) {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) options
            else
                options.filter {
                    it.name.contains(trimmed, ignoreCase = true) ||
                        it.value.contains(trimmed, ignoreCase = true)
                }
        }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "选择$label",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.semantics { heading() },
                        )
                        if (options.isNotEmpty()) {
                            Text(
                                text = "共 ${options.size} 项可选",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    IconButton(
                        onClick = onRefresh,
                        enabled = !loading,
                    ) {
                        Icon(
                            Icons.Outlined.Refresh,
                            contentDescription = "刷新${label}选项",
                        )
                    }
                }

                if (loading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                if (options.size > 8) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        placeholder = { Text("搜索$label") },
                        leadingIcon = {
                            Icon(
                                Icons.Outlined.Search,
                                contentDescription = null,
                            )
                        },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { query = "" }) {
                                    Icon(
                                        Icons.Outlined.Clear,
                                        contentDescription = "清除搜索",
                                    )
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                when {
                    loading && options.isEmpty() -> {
                        Text(
                            text = "正在更新${label}选项…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 16.dp),
                        )
                    }
                    options.isEmpty() -> {
                        Text(
                            text = "暂无可选$label，请确认已登录学校账号后点击右上角刷新重试。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 16.dp),
                        )
                    }
                    filtered.isEmpty() -> {
                        Text(
                            text = "没有匹配“${query.trim()}”的$label",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 16.dp),
                        )
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            items(
                                items = filtered,
                                key = { it.value },
                            ) { option ->
                                val isCurrent =
                                    option.name == selectedName || option.value == selectedName
                                Surface(
                                    onClick = { onSelected(option) },
                                    shape = MaterialTheme.shapes.small,
                                    color =
                                        if (isCurrent) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier =
                                            Modifier.fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 11.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = option.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color =
                                                if (isCurrent) {
                                                    MaterialTheme.colorScheme.onPrimaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                },
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (isCurrent) {
                                            Icon(
                                                Icons.Outlined.Check,
                                                contentDescription = "已选择",
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                AdaptiveDialogActions(
                    secondary = { mod ->
                        OutlinedButton(onClick = onRefresh, enabled = !loading, modifier = mod) {
                            Text("刷新选项")
                        }
                    },
                    primary = { mod ->
                        Button(onClick = onDismiss, modifier = mod) { Text("关闭") }
                    },
                )
            }
        }
    }
}

private fun optionName(options: List<Option>, value: String): String =
    options.firstOrNull { it.value == value }?.name ?: value
