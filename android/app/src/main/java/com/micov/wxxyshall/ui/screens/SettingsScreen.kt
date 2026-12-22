package com.micov.wxxyshall.ui.screens

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.micov.wxxyshall.domain.RECENT_READING_LIMIT_OPTIONS
import com.micov.wxxyshall.domain.ThemeMode
import com.micov.wxxyshall.domain.ThemePalette
import com.micov.wxxyshall.domain.normalizeHexColor
import com.micov.wxxyshall.ui.AppViewModel
import com.micov.wxxyshall.ui.components.AdaptiveDialogActions
import com.micov.wxxyshall.ui.components.AppFilterChip
import com.micov.wxxyshall.ui.components.PageTopBar
import com.micov.wxxyshall.ui.components.Panel
import com.micov.wxxyshall.ui.components.SectionHeading
import com.micov.wxxyshall.ui.components.StatusPill
import com.micov.wxxyshall.widget.DormWidgetConfigActivity
import com.micov.wxxyshall.widget.DormWidgetUpdater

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
fun SettingsScreen(viewModel: AppViewModel, onAbout: () -> Unit = {}) {
    val session by viewModel.session.collectAsStateWithLifecycle()
    val targets by viewModel.targets.collectAsStateWithLifecycle()
    val biometricEnabled by viewModel.biometricPaymentsEnabled.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val themePalette by viewModel.themePalette.collectAsStateWithLifecycle()
    val customThemeHex by viewModel.customThemeHex.collectAsStateWithLifecycle()
    val pureBlackDark by viewModel.pureBlackDark.collectAsStateWithLifecycle()
    val recentReadingLimit by viewModel.recentReadingLimit.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var notificationsEnabled by remember { mutableStateOf(true) }
    var widgetIds by remember { mutableStateOf(DormWidgetUpdater.activeWidgetIds(context)) }
    com.micov.wxxyshall.ui.components.OnResume {
        notificationsEnabled =
            androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()
        widgetIds = DormWidgetUpdater.activeWidgetIds(context)
    }
    var confirmLogout by remember { mutableStateOf(false) }
    var choosingWidgetDialog by remember { mutableStateOf(false) }
    var hexInput by rememberSaveable(customThemeHex) { mutableStateOf(customThemeHex) }
    var category by rememberSaveable { mutableIntStateOf(0) }
    val categories = listOf("外观", "配置", "安全", "调试")

    fun openWidgetConfig(widgetId: Int) {
        context.startActivity(
            Intent(context, DormWidgetConfigActivity::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        )
    }

    Scaffold(
        topBar = {
            PageTopBar(
                title = "应用设置",
                subtitle = "账号会话、通知、外观与本地数据",
                actions = {
                    IconButton(onClick = onAbout) {
                        Icon(Icons.Outlined.Info, contentDescription = "关于与项目信息")
                    }
                },
            )
        }
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(340.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "account", span = { GridItemSpan(maxLineSpan) }) {
                Panel(tonal = true) {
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
                            val days = session?.let { (it.secondsLeft() / 86_400).toInt() } ?: 0
                            Text(
                                text = if (session == null) "离线仍可查看本机历史" else "登录状态约剩 $days 天",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (session == null) {
                            Button(onClick = viewModel::requestLogin) { Text("登录") }
                        } else {
                            OutlinedButton(onClick = { confirmLogout = true }) { Text("退出登录") }
                        }
                    }
                }
            }
            item(key = "categories", span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    categories.forEachIndexed { index, title ->
                        AppFilterChip(
                            selected = category == index,
                            onClick = { category = index },
                            label = { Text(title) },
                        )
                    }
                }
            }
            when (category) {
                0 -> {
                    item(key = "theme") {
                        SettingsCard(
                            title = "外观与明暗",
                            supportingText = "状态栏、导航栏、页面与桌面小组件同步切换",
                        ) {
                            Row(
                                modifier =
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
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
                    }
                    item(key = "palette") {
                        SettingsCard(
                            title = "主题配色",
                            supportingText =
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    "支持 Android 12+ 壁纸动态取色、柔和预设色与自选 HEX"
                                } else {
                                    "柔和预设色与自选 HEX（Android 12+ 额外支持壁纸取色）"
                                },
                        ) {
                            Row(
                                modifier =
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                PRESET_PALETTES.forEach { option ->
                                    if (
                                        option == ThemePalette.WALLPAPER &&
                                            Build.VERSION.SDK_INT < Build.VERSION_CODES.S
                                    ) {
                                        return@forEach
                                    }
                                    PaletteSwatchItem(
                                        palette = option,
                                        selected = themePalette == option,
                                        onClick = { viewModel.setThemePalette(option) },
                                    )
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            val normalizedHex = normalizeHexColor(hexInput)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OutlinedTextField(
                                    value = hexInput,
                                    onValueChange = {
                                        hexInput = it.trim().removePrefix("#").take(6).uppercase()
                                    },
                                    label = { Text("自选颜色 HEX") },
                                    prefix = { Text("#") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                Button(
                                    onClick = {
                                        val valid = normalizedHex ?: return@Button
                                        viewModel.setCustomThemeHex(valid)
                                        viewModel.setThemePalette(ThemePalette.CUSTOM)
                                    },
                                    enabled = normalizedHex != null,
                                ) {
                                    Text(
                                        if (
                                            themePalette == ThemePalette.CUSTOM &&
                                                normalizedHex == customThemeHex
                                        ) {
                                            "已应用"
                                        } else {
                                            "应用"
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
                1 -> {
                    item(key = "recent-limit") {
                        SettingsCard(
                            title = "最近读数",
                            supportingText = "宿舍详情显示最近读取的记录条数",
                        ) {
                            Row(
                                modifier =
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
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
                    }
                    item(key = "home-widgets") {
                        SettingsCard(
                            title = "桌面小组件",
                            supportingText =
                                if (widgetIds.isEmpty()) {
                                    "长按系统主屏幕即可添加“宿舍电费”小组件，实时展示本地余电与续航"
                                } else {
                                    "当前主屏幕已添加 ${widgetIds.size} 个小组件，复用本地读数零额外网络请求"
                                },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        DormWidgetUpdater.enqueueLocalRefresh(context)
                                    },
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
                    }
                    item(key = "notifications") {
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
                }
                2 -> {
                    item(key = "biometric") {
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
                    }
                }
                3 -> {
                    item(key = "diagnostics", span = { GridItemSpan(maxLineSpan) }) {
                        DiagnosticsCard()
                    }
                }
            }
            item(key = "about-entry", span = { GridItemSpan(maxLineSpan) }) {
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
                        supportingText = "查看版本、架构说明，并前往 @mico-v GitHub 与开源仓库",
                        onClick = onAbout,
                    )
                }
            }
            item(key = "privacy-note", span = { GridItemSpan(maxLineSpan) }) {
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
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "退出登录会清除学校会话和当前账号订单缓存，已保存宿舍历史仍保留。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
private fun PaletteSwatchItem(
    palette: ThemePalette,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val swatchColor = Color(palette.seedRgb)
    val borderColor =
        if (selected) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.outlineVariant
    Surface(
        shape = MaterialTheme.shapes.medium,
        color =
            if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.surfaceContainerLow,
        modifier =
            Modifier.semantics(mergeDescendants = true) {
                    role = Role.RadioButton
                    this.selected = selected
                    contentDescription = palette.label
                }
                .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier =
                    Modifier.size(32.dp)
                        .background(swatchColor, CircleShape)
                        .border(
                            width = if (selected) 2.dp else 1.dp,
                            color = borderColor,
                            shape = CircleShape,
                        ),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Text(
                text = palette.label,
                style = MaterialTheme.typography.labelMedium,
                color =
                    if (selected) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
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
