package com.micov.wxxyshall.ui.screens

import android.content.Intent
import android.provider.Settings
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.micov.wxxyshall.domain.RECENT_READING_LIMIT_OPTIONS
import com.micov.wxxyshall.domain.ThemeMode
import com.micov.wxxyshall.ui.AppViewModel
import com.micov.wxxyshall.ui.components.AppFilterChip
import com.micov.wxxyshall.ui.components.PageTopBar
import com.micov.wxxyshall.ui.components.Panel
import com.micov.wxxyshall.ui.components.SectionHeading
import com.micov.wxxyshall.ui.components.StatusPill

@Composable
fun SettingsScreen(viewModel: AppViewModel, onAbout: () -> Unit = {}) {
    val session by viewModel.session.collectAsStateWithLifecycle()
    val biometricEnabled by viewModel.biometricPaymentsEnabled.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val recentReadingLimit by viewModel.recentReadingLimit.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var notificationsEnabled by remember { mutableStateOf(true) }
    com.micov.wxxyshall.ui.components.OnResume {
        notificationsEnabled =
            androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
    var confirmLogout by remember { mutableStateOf(false) }
    var category by rememberSaveable { mutableIntStateOf(0) }
    val categories = listOf("外观", "配置", "安全", "调试")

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
                            title = "外观",
                            supportingText = "状态栏、导航栏和所有页面会同步切换",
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
