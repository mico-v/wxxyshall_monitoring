package com.micov.wxxyshall.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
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
import com.micov.wxxyshall.ui.components.PageTopBar

@Composable
fun SettingsScreen(viewModel: AppViewModel) {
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

    Scaffold(topBar = { PageTopBar("设置") }) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(320.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "account", span = { GridItemSpan(maxLineSpan) }) {
                SettingsCard("学校账号") {
                    Text(
                        text = session?.sno.orEmpty().ifBlank { "未获取到学号" },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val days = session?.let { (it.secondsLeft() / 86_400).toInt() } ?: 0
                    Text(
                        text = if (session == null) "未登录" else "登录状态约剩 $days 天",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = {
                            if (session == null) viewModel.requestLogin() else confirmLogout = true
                        }
                    ) {
                        Text(if (session == null) "登录学校账号" else "退出登录")
                    }
                }
            }
            item(key = "categories", span = { GridItemSpan(maxLineSpan) }) {
                ScrollableTabRow(selectedTabIndex = category, edgePadding = 0.dp) {
                    categories.forEachIndexed { index, title ->
                        Tab(
                            selected = category == index,
                            onClick = { category = index },
                            text = { Text(title) },
                        )
                    }
                }
            }
            when (category) {
                0 -> {
                    item(key = "theme") {
                        SettingsCard("外观") {
                            Row(
                                modifier =
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ThemeMode.entries.forEach { mode ->
                                    FilterChip(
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
                        SettingsCard("最近读数") {
                            Text(
                                text = "宿舍详情中显示的最近读数条数",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Row(
                                modifier =
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                RECENT_READING_LIMIT_OPTIONS.forEach { limit ->
                                    FilterChip(
                                        selected = recentReadingLimit == limit,
                                        onClick = { viewModel.setRecentReadingLimit(limit) },
                                        label = { Text("$limit 条") },
                                    )
                                }
                            }
                        }
                    }
                    item(key = "notifications") {
                        Card(
                            onClick = {
                                val intent =
                                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                context.startActivity(intent)
                            },
                            colors =
                                CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surface
                                ),
                            modifier = Modifier.semantics(mergeDescendants = true) {},
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Outlined.Notifications,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Column(Modifier.weight(1f)) {
                                    Text("系统通知", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text =
                                            if (notificationsEnabled) "通知总开关已开启；可进入检查各提醒渠道"
                                            else "通知未开启，无法收到余额或登录失效提醒",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall,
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
                2 -> {
                    item(key = "biometric") {
                        Card(
                            colors =
                                CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surface
                                )
                        ) {
                            Row(
                                modifier =
                                    Modifier.fillMaxWidth()
                                        .toggleable(
                                            value = biometricEnabled,
                                            role = Role.Switch,
                                            onValueChange = viewModel::setBiometricPaymentsEnabled,
                                        )
                                        .padding(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Outlined.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Column(Modifier.weight(1f)) {
                                    Text("充值身份验证", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = "开启后进入充值和最终扣款前需要指纹或锁屏凭据，默认关闭",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall,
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
            item(key = "privacy-note", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = "本应用不使用项目服务器。学校接口由本机直接访问，历史读数、订单缓存和设置仅保存在当前设备。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
private fun SettingsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            content()
        }
    }
}
