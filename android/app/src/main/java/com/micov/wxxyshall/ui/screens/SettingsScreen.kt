package com.micov.wxxyshall.ui.screens

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.micov.wxxyshall.diagnostics.Diagnostics
import com.micov.wxxyshall.domain.DAILY_USAGE_DAYS_OPTIONS
import com.micov.wxxyshall.domain.SchoolSession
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
import com.micov.wxxyshall.ui.components.InfoBanner
import com.micov.wxxyshall.ui.components.KeyValueRow
import com.micov.wxxyshall.ui.components.OnResume
import com.micov.wxxyshall.ui.components.PageTopBar
import com.micov.wxxyshall.ui.components.Panel
import com.micov.wxxyshall.ui.components.SectionHeading
import com.micov.wxxyshall.ui.components.StatusPill
import com.micov.wxxyshall.ui.components.formatDateTime
import com.micov.wxxyshall.widget.DormWidgetConfigActivity
import com.micov.wxxyshall.widget.DormWidgetUpdater
import kotlinx.coroutines.launch

enum class SettingsSection(
    val route: String,
    val title: String,
    val subtitle: String,
) {
    ACCOUNT("settings-account", "账号", "多账号切换、添加账号与登录凭证导入导出"),
    APPEARANCE("settings-appearance", "外观", "明暗模式、OLED 纯黑背景与主题颜色轮盘"),
    CONFIG("settings-config", "配置", "每日消耗天数、首页卡片布局、桌面小组件与通知"),
    SECURITY("settings-security", "安全", "校园卡充值身份验证与支付安全保护"),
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
    val savedAccounts by viewModel.savedAccounts.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val themePalette by viewModel.themePalette.collectAsStateWithLifecycle()
    val customThemeHex by viewModel.customThemeHex.collectAsStateWithLifecycle()
    val pureBlackDark by viewModel.pureBlackDark.collectAsStateWithLifecycle()
    val dailyUsageDays by viewModel.dailyUsageDays.collectAsStateWithLifecycle()
    val dashboardGridMode by viewModel.dashboardGridMode.collectAsStateWithLifecycle()
    val biometricEnabled by viewModel.biometricPaymentsEnabled.collectAsStateWithLifecycle()
    val diagEnabled by Diagnostics.enabled.collectAsStateWithLifecycle()
    val dataRecording by Diagnostics.dataRecordingEnabled.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var widgetCount by remember { mutableStateOf(DormWidgetUpdater.activeWidgetIds(context).size) }
    var notificationsEnabled by remember { mutableStateOf(true) }
    OnResume {
        notificationsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        widgetCount = DormWidgetUpdater.activeWidgetIds(context).size
    }

    val navigateSection: (SettingsSection) -> Unit = { section ->
        if (onOpenSection != null) {
            onOpenSection(section)
        } else {
            localSection = section
        }
    }

    val accountSummary =
        remember(session, savedAccounts) {
            when {
                session != null && savedAccounts.size > 1 ->
                    "当前 ${session!!.sno} · 已保存 ${savedAccounts.size} 个账号"
                session != null -> {
                    val days = (session!!.secondsLeft() / 86_400L).toInt()
                    "当前 ${session!!.sno} · 约剩 $days 天"
                }
                savedAccounts.isNotEmpty() ->
                    "离线模式 · 已保存 ${savedAccounts.size} 个账号可切换"
                else -> "未登录 · 点击登录或导入凭证"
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
        remember(dailyUsageDays, dashboardGridMode, widgetCount, notificationsEnabled) {
            val layout = if (dashboardGridMode) "双列卡片" else "单列列表"
            val widgetPart = if (widgetCount > 0) "$widgetCount 个小组件" else "桌面小组件"
            val notifPart = if (notificationsEnabled) "通知已开" else "通知未开"
            "每日消耗 $dailyUsageDays 天 · $layout · $widgetPart · $notifPart"
        }
    val securitySummary =
        remember(biometricEnabled) {
            if (biometricEnabled) "充值验证已开启 · 支付界面防截屏"
            else "充值验证未开启 · 支付界面防截屏"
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
        topBar = {
            PageTopBar(
                title = "应用设置",
                subtitle = "账号管理、外观配色、显示偏好与诊断工具",
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "settings-sections") {
                Panel {
                    SettingActionRow(
                        icon = {
                            Icon(
                                Icons.Outlined.Person,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        },
                        title = SettingsSection.ACCOUNT.title,
                        supportingText = accountSummary,
                        onClick = { navigateSection(SettingsSection.ACCOUNT) },
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 8.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                    )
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
                        supportingText = "检查版本更新、查看架构说明与开源仓库",
                        onClick = onAbout,
                    )
                }
            }
        }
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
                SettingsSection.ACCOUNT -> {
                    item(key = "account-content") {
                        AccountSettingsContent(viewModel = viewModel, snackbar = snackbar)
                    }
                }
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
                        SecuritySettingsContent(viewModel = viewModel)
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
private fun AccountSettingsContent(
    viewModel: AppViewModel,
    snackbar: SnackbarHostState,
) {
    val session by viewModel.session.collectAsStateWithLifecycle()
    val savedAccounts by viewModel.savedAccounts.collectAsStateWithLifecycle()
    val loginBusy by viewModel.loginBusy.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var showPasswordDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var exportingAccount by remember { mutableStateOf<SchoolSession?>(null) }
    var removingAccount by remember { mutableStateOf<SchoolSession?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsCard(
            title = "已保存账号",
            supportingText = "切换账号会自动切换对应的充值订单与校园卡账单缓存；本机宿舍读数历史保留共享",
        ) {
            if (savedAccounts.isEmpty()) {
                InfoBanner(text = "当前尚未保存学校账号，可通过下方密码登录或导入凭证添加。")
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    savedAccounts.forEach { account ->
                        val isActive = account.sno == session?.sno
                        val isExpired = account.isExpired()
                        val daysLeft = (account.secondsLeft() / 86_400L).toInt()
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                            color =
                                if (isActive) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                            border =
                                BorderStroke(
                                    1.dp,
                                    if (isActive) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                                    },
                                ),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = account.sno,
                                        style =
                                            MaterialTheme.typography.titleMedium.copy(
                                                fontFeatureSettings = "tnum"
                                            ),
                                        modifier = Modifier.weight(1f),
                                    )
                                    StatusPill(
                                        text =
                                            when {
                                                isActive -> "当前使用"
                                                isExpired -> "已过期"
                                                else -> "约剩 $daysLeft 天"
                                            },
                                        containerColor =
                                            when {
                                                isActive ->
                                                    MaterialTheme.colorScheme.primaryContainer
                                                isExpired ->
                                                    MaterialTheme.colorScheme.errorContainer
                                                else ->
                                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                            },
                                        contentColor =
                                            when {
                                                isActive ->
                                                    MaterialTheme.colorScheme.onPrimaryContainer
                                                isExpired ->
                                                    MaterialTheme.colorScheme.onErrorContainer
                                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                    )
                                }
                                Text(
                                    text =
                                        if (isExpired) {
                                            "会话已过期，可重新登录或导入新凭证更新"
                                        } else {
                                            "有效期约剩 $daysLeft 天 · 登录于 ${formatDateTime(account.loginTime)}"
                                        },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (!isActive) {
                                        Button(
                                            onClick = { viewModel.switchAccount(account.sno) },
                                            enabled = !loginBusy,
                                            contentPadding =
                                                PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        ) {
                                            Text("切换", maxLines = 1, softWrap = false)
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = { exportingAccount = account },
                                        contentPadding =
                                            PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    ) {
                                        Text("导出凭证", maxLines = 1, softWrap = false)
                                    }
                                    Spacer(Modifier.weight(1f))
                                    TextButton(
                                        onClick = { removingAccount = account },
                                        contentPadding =
                                            PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    ) {
                                        Text(
                                            text = "移除",
                                            color = MaterialTheme.colorScheme.error,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        SettingsCard(
            title = "添加或更新账号",
            supportingText = "支持保存多个学校账号；导入服务端 token.json 或浏览器 Cookie 可共享登录态不互踢",
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = { showPasswordDialog = true },
                    enabled = !loginBusy,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("密码登录", maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = { showImportDialog = true },
                    enabled = !loginBusy,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("导入凭证", maxLines = 1, softWrap = false)
                }
            }
            if (session != null) {
                Spacer(Modifier.height(6.dp))
                TextButton(
                    onClick = viewModel::disconnectActiveAccount,
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Text("切换为离线模式（保留已存账号）", maxLines = 1, softWrap = false)
                }
            }
        }
    }

    if (showPasswordDialog) {
        AddPasswordAccountDialog(
            busy = loginBusy,
            onDismiss = { showPasswordDialog = false },
            onSubmit = { sno, pwd ->
                viewModel.login(sno, pwd)
                showPasswordDialog = false
            },
        )
    }

    val toExport = exportingAccount
    if (toExport != null) {
        ExportSessionDialog(
            session = toExport,
            onDismiss = { exportingAccount = null },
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

    val toRemove = removingAccount
    if (toRemove != null) {
        AlertDialog(
            onDismissRequest = { removingAccount = null },
            title = { Text("移除账号") },
            text = {
                Text("移除账号 ${toRemove.sno} 并清除其订单与校园卡缓存？本机宿舍电费历史读数仍保留。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        removingAccount = null
                        viewModel.removeAccount(toRemove.sno)
                    }
                ) {
                    Text("确认移除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { removingAccount = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun AddPasswordAccountDialog(
    busy: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (String, String) -> Unit,
) {
    var username by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    val canSubmit = !busy && username.isNotBlank() && password.isNotBlank()

    fun submit() {
        if (!canSubmit) return
        val pwd = password
        password = ""
        onSubmit(username.trim(), pwd)
    }

    Dialog(onDismissRequest = { if (!busy) onDismiss() }) {
        Surface(
            modifier = Modifier.fillMaxWidth().widthIn(max = 440.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "添加学校账号",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = "使用账号密码登录会替换该账号在学校侧的旧会话；如需与 Web 服务端共存，请使用“导入凭证”。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("学号") },
                    enabled = !busy,
                    singleLine = true,
                    keyboardOptions =
                        KeyboardOptions(
                            keyboardType = KeyboardType.Ascii,
                            imeAction = ImeAction.Next,
                        ),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("密码") },
                    enabled = !busy,
                    singleLine = true,
                    visualTransformation =
                        if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        TextButton(onClick = { visible = !visible }, enabled = !busy) {
                            Text(if (visible) "隐藏" else "显示", maxLines = 1, softWrap = false)
                        }
                    },
                    keyboardOptions =
                        KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done,
                        ),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                AdaptiveDialogActions(
                    secondary = { mod ->
                        OutlinedButton(onClick = onDismiss, enabled = !busy, modifier = mod) {
                            Text("取消", maxLines = 1, softWrap = false)
                        }
                    },
                    primary = { mod ->
                        Button(onClick = ::submit, enabled = canSubmit, modifier = mod) {
                            Text("登录并添加", maxLines = 1, softWrap = false)
                        }
                    },
                )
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
                                },
                                maxLines = 1,
                                softWrap = false,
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
                    },
                    maxLines = 1,
                    softWrap = false,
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
    val dailyUsageDays by viewModel.dailyUsageDays.collectAsStateWithLifecycle()
    val dashboardGridMode by viewModel.dashboardGridMode.collectAsStateWithLifecycle()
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
            title = "每日消耗列表",
            supportingText = "宿舍详情页展示最近多少天的每日用电消耗",
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DAILY_USAGE_DAYS_OPTIONS.forEach { days ->
                    AppFilterChip(
                        selected = dailyUsageDays == days,
                        onClick = { viewModel.setDailyUsageDays(days) },
                        label = { Text("$days 天", maxLines = 1, softWrap = false) },
                    )
                }
            }
        }

        SettingsCard(
            title = "多宿舍首页布局",
            supportingText = "存在多间宿舍时，首页卡片排列方式（单宿舍默认直达详情页）",
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AppFilterChip(
                    selected = dashboardGridMode,
                    onClick = { viewModel.setDashboardGridMode(true) },
                    label = { Text("双列卡片", maxLines = 1, softWrap = false) },
                )
                AppFilterChip(
                    selected = !dashboardGridMode,
                    onClick = { viewModel.setDashboardGridMode(false) },
                    label = { Text("单列列表", maxLines = 1, softWrap = false) },
                )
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
                    Text("同步显示", maxLines = 1, softWrap = false)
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
                        Text("更换宿舍", maxLines = 1, softWrap = false)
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
                                Text("关闭", maxLines = 1, softWrap = false)
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SecuritySettingsContent(viewModel: AppViewModel) {
    val biometricEnabled by viewModel.biometricPaymentsEnabled.collectAsStateWithLifecycle()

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
            title = "支付界面保护",
            supportingText = "支付流程的内置防护措施",
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                KeyValueRow("防截屏保护", "充值页自动启用 FLAG_SECURE")
                KeyValueRow("支付键盘", "每次支付拉取学校随机键位，密码不落盘")
            }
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
