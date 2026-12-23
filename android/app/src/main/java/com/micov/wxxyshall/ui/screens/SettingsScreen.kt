package com.micov.wxxyshall.ui.screens

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.micov.wxxyshall.diagnostics.Diagnostics
import com.micov.wxxyshall.domain.RECENT_READING_LIMIT_OPTIONS
import com.micov.wxxyshall.domain.ThemeMode
import com.micov.wxxyshall.domain.ThemePalette
import com.micov.wxxyshall.ui.AppViewModel
import com.micov.wxxyshall.ui.components.AdaptiveDialogActions
import com.micov.wxxyshall.ui.components.AppFilterChip
import com.micov.wxxyshall.ui.components.AppIcons
import com.micov.wxxyshall.ui.components.ColorSwatchOption
import com.micov.wxxyshall.ui.components.ColorWheelPickerDialog
import com.micov.wxxyshall.ui.components.ExportSessionDialog
import com.micov.wxxyshall.ui.components.ImportSessionDialog
import com.micov.wxxyshall.ui.components.OnResume
import com.micov.wxxyshall.ui.components.PageTopBar
import com.micov.wxxyshall.ui.components.Panel
import com.micov.wxxyshall.ui.components.SectionHeading
import com.micov.wxxyshall.ui.components.StatusPill
import com.micov.wxxyshall.widget.DormWidgetConfigActivity
import com.micov.wxxyshall.widget.DormWidgetUpdater
import kotlinx.coroutines.launch

enum class SettingsSection(
    val route: String,
    val title: String,
    val subtitle: String,
) {
    APPEARANCE("settings-appearance", "外观", "明暗模式、OLED 纯黑背景与主题颜色轮盘"),
    CONFIG("settings-config", "配置", "最近读数条数、桌面小组件与系统通知"),
    SECURITY("settings-security", "安全", "充值身份验证、登录 Cookie 导入与导出"),
    DEBUG("settings-debug", "调试", "Debug 诊断模式、读数与预测模型准确度记录"),
}

private val PRESET_PALETTES =
    listOf(
        ThemePalette.EMERALD,
        ThemePalette.WALLPAPER,
        ThemePalette.MIST,
        ThemePalette.IRIS,
        ThemePalette.ROSE,
        ThemePalette.SAND,
    )

@Composable
fun SettingsScreen(
    viewModel: AppViewModel,
    onAbout: () -> Unit = {},
    onOpenSection: ((SettingsSection) -> Unit)? = null,
) {
    var localSection by rememberSaveable { mutableStateOf<SettingsSection?>(null) }
    if (onOpenSection == null && localSection != null) {
        BackHandler { localSection = null }
        SettingsSectionScreen(
            section = localSection!!,
            viewModel = viewModel,
            onBack = { localSection = null },
        )
        return
    }

    val session by viewModel.session.collectAsStateWithLifecycle()
    val loginBusy by viewModel.loginBusy.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val themePalette by viewModel.themePalette.collectAsStateWithLifecycle()
    val customThemeHex by viewModel.customThemeHex.collectAsStateWithLifecycle()
    val pureBlackDark by viewModel.pureBlackDark.collectAsStateWithLifecycle()
    val recentReadingLimit by viewModel.recentReadingLimit.collectAsStateWithLifecycle()
    val biometricEnabled by viewModel.biometricPaymentsEnabled.collectAsStateWithLifecycle()
    val diagEnabled by Diagnostics.enabled.collectAsStateWithLifecycle()
    val dataRecording by Diagnostics.dataRecordingEnabled.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var widgetCount by remember { mutableStateOf(DormWidgetUpdater.activeWidgetIds(context).size) }
    var notificationsEnabled by remember { mutableStateOf(true) }
    OnResume {
        notificationsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        widgetCount = DormWidgetUpdater.activeWidgetIds(context).size
    }

    var confirmLogout by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }

    val navigateSection: (SettingsSection) -> Unit = { section ->
        if (onOpenSection != null) {
            onOpenSection(section)
        } else {
            localSection = section
        }
    }

    val appearanceSummary =
        remember(themeMode, themePalette, customThemeHex, pureBlackDark) {
            val modeLabel =
                when (themeMode) {
                    ThemeMode.SYSTEM -> "跟随系统"
                    ThemeMode.LIGHT -> "亮色"
                    ThemeMode.DARK -> if (pureBlackDark) "暗色（OLED 纯黑）" else "暗色"
                }
            val paletteLabel =
                if (themePalette == ThemePalette.CUSTOM) "#$customThemeHex"
                else themePalette.label
            "$modeLabel · $paletteLabel"
        }
    val configSummary =
        remember(recentReadingLimit, widgetCount, notificationsEnabled) {
            val widgetPart = if (widgetCount > 0) "$widgetCount 个小组件" else "桌面小组件"
            val notifPart = if (notificationsEnabled) "通知已开" else "通知未开"
            "最近读数 $recentReadingLimit 条 · $widgetPart · $notifPart"
        }
    val securitySummary =
        remember(biometricEnabled, session) {
            val bio = if (biometricEnabled) "充值验证已开启" else "充值验证未开启"
            val cred = if (session != null) "可导出/导入登录 Cookie" else "支持导入服务端 Cookie"
            "$bio · $cred"
        }
    val debugSummary =
        remember(diagEnabled, dataRecording) {
            when {
                diagEnabled && dataRecording -> "诊断与读数评估记录中 · 预测模型回测"
                diagEnabled -> "Debug 诊断记录中 · 预测模型回测"
                else -> "Debug 诊断已关闭 · 预测模型准确度回测"
            }
        }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            PageTopBar(
                title = "应用设置",
                subtitle = "账号会话、外观配色、桌面小组件与诊断工具",
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "account") {
                Panel(tonal = true) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "学校账号",
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.semantics { heading() },
                                    )
                                    StatusPill(
                                        text = if (session == null) "未登录" else "已连接",
                                        containerColor =
                                            if (session == null) {
                                                MaterialTheme.colorScheme.surfaceContainerHigh
                                            } else {
                                                MaterialTheme.colorScheme.primaryContainer
                                            },
                                        contentColor =
                                            if (session == null) {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            } else {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            },
                                    )
                                }
                                Text(
                                    text = session?.sno.orEmpty().ifBlank { "登录后开始采集" },
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                val days =
                                    session?.let { (it.secondsLeft() / 86_400).toInt() } ?: 0
                                Text(
                                    text =
                                        if (session == null) {
                                            "离线仍可查看本机历史；支持账号密码或导入服务端 Cookie 登录"
                                        } else {
                                            "登录状态约剩 $days 天"
                                        },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (session == null) {
                                Button(onClick = viewModel::requestLogin) { Text("登录") }
                            } else {
                                OutlinedButton(onClick = { confirmLogout = true }) {
                                    Text("退出登录")
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (session != null) {
                                OutlinedButton(
                                    onClick = { showExportDialog = true },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("导出登录 Cookie")
                                }
                            }
                            OutlinedButton(
                                onClick = { showImportDialog = true },
                                enabled = !loginBusy,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("导入 Cookie / 凭证")
                            }
                        }
                    }
                }
            }

            item(key = "settings-sections") {
                Panel {
                    SettingActionRow(
                        icon = {
                            Icon(
                                AppIcons.PaletteOutlined,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        },
                        title = SettingsSection.APPEARANCE.title,
                        supportingText = appearanceSummary,
                        onClick = { navigateSection(SettingsSection.APPEARANCE) },
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 8.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                    )
                    SettingActionRow(
                        icon = {
                            Icon(
                                Icons.Outlined.Settings,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        },
                        title = SettingsSection.CONFIG.title,
                        supportingText = configSummary,
                        onClick = { navigateSection(SettingsSection.CONFIG) },
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 8.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                    )
                    SettingActionRow(
                        icon = {
                            Icon(
                                Icons.Outlined.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        },
                        title = SettingsSection.SECURITY.title,
                        supportingText = securitySummary,
                        onClick = { navigateSection(SettingsSection.SECURITY) },
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 8.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                    )
                    SettingActionRow(
                        icon = {
                            Icon(
                                AppIcons.AnalyticsOutlined,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        },
                        title = SettingsSection.DEBUG.title,
                        supportingText = debugSummary,
                        onClick = { navigateSection(SettingsSection.DEBUG) },
                    )
                }
            }

            item(key = "privacy-note") {
                Panel {
                    Text(
                        text = "本地数据",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = "本应用不使用项目服务器。学校接口由本机直接访问，历史读数、订单缓存和设置仅保存在当前设备。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item(key = "about-entry") {
                Panel {
                    SettingActionRow(
                        icon = {
                            Icon(
                                Icons.Outlined.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        },
                        title = "关于与项目信息",
                        supportingText = "检查版本更新、查看架构说明，并前往 @mico-v GitHub 与开源仓库",
                        onClick = onAbout,
                    )
                }
            }
        }
    }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("退出登录") },
            text = { Text("退出后将清除本机保存的学校登录会话与订单缓存，已保存的宿舍历史读数仍保留在本地。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmLogout = false
                        viewModel.logout()
                    }
                ) {
                    Text("确认退出", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("取消") } },
        )
    }

    val activeSession = session
    if (showExportDialog && activeSession != null) {
        ExportSessionDialog(
            session = activeSession,
            onDismiss = { showExportDialog = false },
            onCopied = { msg -> scope.launch { snackbar.showSnackbar(msg) } },
        )
    }

    if (showImportDialog) {
        ImportSessionDialog(
            busy = loginBusy,
            onDismiss = { showImportDialog = false },
            onImport = viewModel::loginWithCredential,
        )
    }
}

@Composable
fun SettingsSectionScreen(
    section: SettingsSection,
    viewModel: AppViewModel,
    onBack: () -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            PageTopBar(
                title = section.title,
                subtitle = section.subtitle,
                onBack = onBack,
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (section) {
                SettingsSection.APPEARANCE -> {
                    item(key = "appearance-content") {
                        AppearanceSettingsContent(viewModel = viewModel)
                    }
                }
                SettingsSection.CONFIG -> {
                    item(key = "config-content") {
                        ConfigSettingsContent(viewModel = viewModel)
                    }
                }
                SettingsSection.SECURITY -> {
                    item(key = "security-content") {
                        SecuritySettingsContent(viewModel = viewModel, snackbar = snackbar)
                    }
                }
                SettingsSection.DEBUG -> {
                    item(key = "debug-content") {
                        DiagnosticsCard(viewModel = viewModel)
                    }
                }
            }
        }
    }
}

@Composable
private fun AppearanceSettingsContent(viewModel: AppViewModel) {
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val themePalette by viewModel.themePalette.collectAsStateWithLifecycle()
    val customThemeHex by viewModel.customThemeHex.collectAsStateWithLifecycle()
    val pureBlackDark by viewModel.pureBlackDark.collectAsStateWithLifecycle()
    var showColorWheel by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsCard(
            title = "外观与明暗",
            supportingText = "状态栏、导航栏、页面与未指定独立配色的桌面小组件同步切换",
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ThemeMode.entries.forEach { mode ->
                    AppFilterChip(
                        selected = themeMode == mode,
                        onClick = { viewModel.setThemeMode(mode) },
                        label = {
                            Text(
                                when (mode) {
                                    ThemeMode.SYSTEM -> "跟随系统"
                                    ThemeMode.LIGHT -> "亮色"
                                    ThemeMode.DARK -> "暗色"
                                }
                            )
                        },
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier =
                    Modifier.fillMaxWidth()
                        .toggleable(
                            value = pureBlackDark,
                            role = Role.Switch,
                            onValueChange = viewModel::setPureBlackDark,
                        )
                        .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "纯黑深色背景（OLED）",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = "暗色模式下使用纯黑底色，降低 OLED 屏幕显示功耗",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = pureBlackDark, onCheckedChange = null)
            }
        }

        SettingsCard(
            title = "主题配色",
            supportingText =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    "支持 Android 12+ 壁纸动态取色、柔和预设色与弹出式颜色轮盘（含 HEX 输入）"
                } else {
                    "支持柔和预设色与弹出式颜色轮盘（含 HEX 输入）"
                },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PRESET_PALETTES.forEach { option ->
                    if (
                        option == ThemePalette.WALLPAPER &&
                            Build.VERSION.SDK_INT < Build.VERSION_CODES.S
                    ) {
                        return@forEach
                    }
                    ColorSwatchOption(
                        label = option.label,
                        swatchColor = Color(option.seedRgb),
                        selected = themePalette == option,
                        onClick = { viewModel.setThemePalette(option) },
                    )
                }
                val isCustom = themePalette == ThemePalette.CUSTOM
                ColorSwatchOption(
                    label = if (isCustom) "#$customThemeHex" else "颜色轮盘",
                    swatchColor = Color(0xFF000000L or customThemeHex.toLong(16)),
                    selected = isCustom,
                    rainbowRing = true,
                    onClick = { showColorWheel = true },
                )
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = { showColorWheel = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    if (themePalette == ThemePalette.CUSTOM) {
                        "打开颜色轮盘调整（当前 #$customThemeHex）"
                    } else {
                        "打开颜色轮盘自选颜色"
                    }
                )
            }
        }
    }

    if (showColorWheel) {
        ColorWheelPickerDialog(
            title = "选择全局主题颜色",
            initialHex = customThemeHex,
            onDismiss = { showColorWheel = false },
            onConfirm = { pickedHex ->
                viewModel.setCustomThemeHex(pickedHex)
                viewModel.setThemePalette(ThemePalette.CUSTOM)
                showColorWheel = false
            },
        )
    }
}

@Composable
private fun ConfigSettingsContent(viewModel: AppViewModel) {
    val targets by viewModel.targets.collectAsStateWithLifecycle()
    val recentReadingLimit by viewModel.recentReadingLimit.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var notificationsEnabled by remember { mutableStateOf(true) }
    var widgetIds by remember { mutableStateOf(DormWidgetUpdater.activeWidgetIds(context)) }
    var choosingWidgetDialog by remember { mutableStateOf(false) }

    OnResume {
        notificationsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        widgetIds = DormWidgetUpdater.activeWidgetIds(context)
    }

    fun openWidgetConfig(widgetId: Int) {
        context.startActivity(
            Intent(context, DormWidgetConfigActivity::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsCard(
            title = "最近读数",
            supportingText = "宿舍详情显示最近读取的记录条数",
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RECENT_READING_LIMIT_OPTIONS.forEach { limit ->
                    AppFilterChip(
                        selected = recentReadingLimit == limit,
                        onClick = { viewModel.setRecentReadingLimit(limit) },
                        label = { Text("$limit 条") },
                    )
                }
            }
        }

        SettingsCard(
            title = "桌面小组件",
            supportingText =
                if (widgetIds.isEmpty()) {
                    "长按系统主屏幕即可添加“宿舍电费”小组件，实时展示本地余电、续航与宿舍独立配色"
                } else {
                    "当前主屏幕已添加 ${widgetIds.size} 个小组件，复用本地读数零额外网络请求"
                },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { DormWidgetUpdater.enqueueLocalRefresh(context) },
                    enabled = widgetIds.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("同步显示")
                }
                if (widgetIds.isNotEmpty()) {
                    Button(
                        onClick = {
                            if (widgetIds.size == 1) {
                                openWidgetConfig(widgetIds.first())
                            } else {
                                choosingWidgetDialog = true
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("更换宿舍")
                    }
                }
            }
        }

        SettingsCard(
            title = "通知与提醒",
            supportingText = "低余额、每日余额和登录失效均使用系统通知",
        ) {
            SettingActionRow(
                icon = {
                    Icon(
                        Icons.Outlined.Notifications,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                },
                title = "系统通知",
                supportingText =
                    if (notificationsEnabled) {
                        "通知总开关已开启，可进入检查各提醒渠道"
                    } else {
                        "通知未开启，无法收到余额或登录失效提醒"
                    },
                onClick = {
                    val intent =
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    context.startActivity(intent)
                },
            )
        }
    }

    if (choosingWidgetDialog && widgetIds.isNotEmpty()) {
        val targetsByKey = remember(targets) { targets.associateBy { it.key } }
        Dialog(onDismissRequest = { choosingWidgetDialog = false }) {
            Surface(
                modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 6.dp,
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "选择要配置的小组件",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = "主屏幕存在多个宿舍电费小组件，请选择需要更换绑定宿舍的一项：",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        widgetIds.forEachIndexed { index, id ->
                            val boundKey = DormWidgetUpdater.boundTargetKey(context, id)
                            val boundTarget = targetsByKey[boundKey] ?: targets.firstOrNull()
                            val roomDesc =
                                if (boundTarget != null) {
                                    val title = boundTarget.label.ifBlank { boundTarget.room }
                                    "$title（${boundTarget.campus} · ${boundTarget.building} ${boundTarget.room}）"
                                } else {
                                    "未绑定宿舍"
                                }
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surface,
                                modifier =
                                    Modifier.fillMaxWidth().clickable {
                                        choosingWidgetDialog = false
                                        openWidgetConfig(id)
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = "小组件 #${index + 1}",
                                            style = MaterialTheme.typography.titleSmall,
                                        )
                                        Text(
                                            text = roomDesc,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Icon(
                                        Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                    AdaptiveDialogActions(
                        primary = { actionModifier ->
                            OutlinedButton(
                                onClick = { choosingWidgetDialog = false },
                                modifier = actionModifier,
                            ) {
                                Text("关闭")
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SecuritySettingsContent(
    viewModel: AppViewModel,
    snackbar: SnackbarHostState,
) {
    val session by viewModel.session.collectAsStateWithLifecycle()
    val loginBusy by viewModel.loginBusy.collectAsStateWithLifecycle()
    val biometricEnabled by viewModel.biometricPaymentsEnabled.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var showExport by remember { mutableStateOf(false) }
    var showImport by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsCard(
            title = "充值安全",
            supportingText = "进入充值和最终扣款前可要求系统身份验证",
        ) {
            Row(
                modifier =
                    Modifier.fillMaxWidth()
                        .toggleable(
                            value = biometricEnabled,
                            role = Role.Switch,
                            onValueChange = viewModel::setBiometricPaymentsEnabled,
                        )
                        .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        "充值身份验证",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = "默认关闭；开启后使用指纹、面容或锁屏凭据",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = biometricEnabled, onCheckedChange = null)
            }
        }

        SettingsCard(
            title = "登录 Cookie 与跨端会话共享",
            supportingText = "学校同一账号仅保留一个有效 token；通过导入或导出 Cookie / token.json 可与 Go Web 服务端共享同一登录态而不互踢",
        ) {
            AdaptiveDialogActions(
                secondary = { mod ->
                    OutlinedButton(
                        onClick = { showImport = true },
                        enabled = !loginBusy,
                        modifier = mod,
                    ) {
                        Text("导入 Cookie / 凭证")
                    }
                },
                primary = { mod ->
                    Button(
                        onClick = { showExport = true },
                        enabled = session != null,
                        modifier = mod,
                    ) {
                        Text("导出当前登录 Cookie")
                    }
                },
            )
        }
    }

    val activeSession = session
    if (showExport && activeSession != null) {
        ExportSessionDialog(
            session = activeSession,
            onDismiss = { showExport = false },
            onCopied = { msg -> scope.launch { snackbar.showSnackbar(msg) } },
        )
    }

    if (showImport) {
        ImportSessionDialog(
            busy = loginBusy,
            onDismiss = { showImport = false },
            onImport = viewModel::loginWithCredential,
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    supportingText: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Panel {
        SectionHeading(title = title, supportingText = supportingText)
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@Composable
private fun SettingActionRow(
    icon: @Composable () -> Unit,
    title: String,
    supportingText: String,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .clickable(onClick = onClick)
                .semantics(mergeDescendants = true) {}
                .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                supportingText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
