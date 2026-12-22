package com.micov.wxxyshall.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.PackageInfoCompat
import com.micov.wxxyshall.ui.components.AdaptiveDialogActions
import com.micov.wxxyshall.ui.components.InfoBanner
import com.micov.wxxyshall.ui.components.KeyValueRow
import com.micov.wxxyshall.ui.components.OnResume
import com.micov.wxxyshall.ui.components.PageTopBar
import com.micov.wxxyshall.ui.components.Panel
import com.micov.wxxyshall.ui.components.SectionHeading
import com.micov.wxxyshall.ui.components.StatusPill
import com.micov.wxxyshall.update.AppUpdateUiState
import com.micov.wxxyshall.update.GitHubReleaseUpdater
import com.micov.wxxyshall.update.isReleaseNewer
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal const val GITHUB_PROFILE_URL = "https://github.com/mico-v"
internal const val GITHUB_REPO_URL = "https://github.com/mico-v/wxxyshall_monitoring"
internal const val GITHUB_RELEASES_URL = "https://github.com/mico-v/wxxyshall_monitoring/releases"
internal const val GITHUB_ISSUES_URL = "https://github.com/mico-v/wxxyshall_monitoring/issues"

private data class AboutLinkItem(
    val title: String,
    val subtitle: String,
    val url: String,
    val icon: ImageVector,
)

private val ABOUT_LINKS =
    listOf(
        AboutLinkItem(
            title = "作者 GitHub 主页",
            subtitle = "@mico-v · github.com/mico-v",
            url = GITHUB_PROFILE_URL,
            icon = Icons.Outlined.Person,
        ),
        AboutLinkItem(
            title = "项目开源仓库",
            subtitle = "mico-v/wxxyshall_monitoring",
            url = GITHUB_REPO_URL,
            icon = Icons.Outlined.Info,
        ),
        AboutLinkItem(
            title = "发行版与更新日志",
            subtitle = "查看最新 APK 与服务端 Release",
            url = GITHUB_RELEASES_URL,
            icon = Icons.Outlined.Share,
        ),
        AboutLinkItem(
            title = "问题反馈与建议",
            subtitle = "提交 Bug、诊断报告或功能想法",
            url = GITHUB_ISSUES_URL,
            icon = Icons.Outlined.Info,
        ),
    )

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val updater = remember { GitHubReleaseUpdater() }
    var updateState by remember { mutableStateOf(AppUpdateUiState()) }
    var waitingForInstallPermission by remember { mutableStateOf(false) }

    val packageMeta =
        remember(context) {
            runCatching {
                    val info = context.packageManager.getPackageInfo(context.packageName, 0)
                    val versionName = info.versionName.orEmpty().ifBlank { "0.5.5" }
                    val versionCode = PackageInfoCompat.getLongVersionCode(info)
                    versionName to versionCode
                }
                .getOrDefault("0.5.5" to 8L)
        }
    val versionName = packageMeta.first
    val versionCode = packageMeta.second

    fun openExternalUrl(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        val opened = runCatching { context.startActivity(intent) }.isSuccess
        if (!opened) {
            clipboard.setText(AnnotatedString(url))
            scope.launch { snackbar.showSnackbar("未找到可用浏览器，已复制链接：$url") }
        }
    }

    fun launchVerifiedInstall(apkPath: String) {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !context.packageManager.canRequestPackageInstalls()
        ) {
            waitingForInstallPermission = true
            runCatching {
                    context.startActivity(
                        Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:${context.packageName}"),
                            )
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
                .onFailure {
                    waitingForInstallPermission = false
                    updateState =
                        updateState.copy(statusMessage = "请在系统设置中允许此应用安装更新安装包")
                }
            return
        }
        waitingForInstallPermission = false
        runCatching {
                val installIntent =
                    GitHubReleaseUpdater.buildVerifiedInstallIntent(context, File(apkPath))
                context.startActivity(installIntent)
            }
            .onFailure { error ->
                updateState =
                    updateState.copy(statusMessage = error.message ?: "无法启动系统安装程序")
            }
    }

    OnResume {
        val downloaded = updateState.downloadedApkPath
        if (waitingForInstallPermission && downloaded != null) {
            waitingForInstallPermission = false
            if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                    context.packageManager.canRequestPackageInstalls()
            ) {
                launchVerifiedInstall(downloaded)
            } else {
                updateState =
                    updateState.copy(statusMessage = "尚未授予安装未知应用权限，授权后可再次点击安装")
            }
        }
    }

    fun checkForUpdates() {
        if (updateState.checking || updateState.downloading) return
        updateState = AppUpdateUiState(checking = true, statusMessage = "正在查询 GitHub 正式版…")
        scope.launch {
            try {
                val latest = updater.fetchLatest(userAgentVersion = versionName)
                updateState =
                    when {
                        latest == null ->
                            AppUpdateUiState(statusMessage = "暂未查询到正式发行版")
                        isReleaseNewer(latest, versionName, versionCode) ->
                            AppUpdateUiState(
                                statusMessage = "发现新版本 ${latest.tagName}",
                                available = latest,
                            )
                        else ->
                            AppUpdateUiState(
                                statusMessage = "当前已是最新版本（${latest.tagName}）"
                            )
                    }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                updateState =
                    AppUpdateUiState(
                        statusMessage = error.message ?: "检查更新失败，请检查网络或稍后重试"
                    )
            }
        }
    }

    fun downloadUpdate() {
        val release = updateState.available ?: return
        if (updateState.downloading) return
        updateState =
            updateState.copy(
                downloading = true,
                progressPercent = 0,
                downloadedApkPath = null,
                statusMessage = "正在下载并实时校验 SHA-256…",
            )
        scope.launch {
            try {
                val apkFile =
                    updater.downloadVerifiedApk(
                        release = release,
                        cacheDir = context.cacheDir,
                        userAgentVersion = versionName,
                    ) { pct ->
                        updateState = updateState.copy(progressPercent = pct)
                    }
                updateState =
                    updateState.copy(
                        downloading = false,
                        progressPercent = 100,
                        downloadedApkPath = apkFile.absolutePath,
                        statusMessage = "下载完成且 SHA-256 校验通过，点击安装将继续核验签名证书",
                    )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                updateState =
                    updateState.copy(
                        downloading = false,
                        statusMessage = error.message ?: "下载安装包失败，请稍后重试",
                    )
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            PageTopBar(
                title = "关于与项目信息",
                subtitle = "宿舍电费 · v$versionName (Build $versionCode)",
                onBack = onBack,
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "identity") {
                Panel(tonal = true) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.size(52.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "电",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontSize = 22.sp,
                                )
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "宿舍电费",
                                    style = MaterialTheme.typography.titleLarge,
                                )
                                StatusPill(
                                    text = "v$versionName",
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "纯本地 Android 宿舍电费监控、用电分析、桌面小组件、一卡通账单查询与校园卡充值客户端，直接访问学校接口，不经过任何第三方服务器。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item(key = "app-update") {
                Panel {
                    SectionHeading(
                        title = "应用更新",
                        supportingText = "从官方 GitHub Releases 检查正式版，核验 SHA-256 与签名证书后安装",
                    )
                    Spacer(Modifier.height(10.dp))
                    if (updateState.checking || updateState.downloading) {
                        if (updateState.downloading) {
                            LinearProgressIndicator(
                                progress = { updateState.progressPercent / 100f },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    if (updateState.statusMessage.isNotBlank()) {
                        InfoBanner(
                            text =
                                if (updateState.downloading) {
                                    "${updateState.statusMessage}（${updateState.progressPercent}%）"
                                } else {
                                    updateState.statusMessage
                                },
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    updateState.available?.let { release ->
                        if (release.notesSummary.isNotBlank()) {
                            Text(
                                text = release.notesSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(6.dp))
                        }
                        release.sha256?.let { sha ->
                            Text(
                                text = "SHA-256: ${sha.take(16)}…${sha.takeLast(8)}",
                                style =
                                    MaterialTheme.typography.labelSmall.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                    }

                    val available = updateState.available
                    val downloadedPath = updateState.downloadedApkPath
                    if (available == null) {
                        Button(
                            onClick = ::checkForUpdates,
                            enabled = !updateState.checking,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null)
                            Text(
                                text = if (updateState.checking) "正在检查…" else "检查更新",
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    } else {
                        AdaptiveDialogActions(
                            secondary = { mod ->
                                OutlinedButton(
                                    onClick = { openExternalUrl(available.htmlUrl) },
                                    modifier = mod,
                                ) {
                                    Text("打开发布页")
                                }
                            },
                            primary = { mod ->
                                Button(
                                    onClick = {
                                        if (downloadedPath != null) {
                                            launchVerifiedInstall(downloadedPath)
                                        } else {
                                            downloadUpdate()
                                        }
                                    },
                                    enabled =
                                        !updateState.downloading &&
                                            (downloadedPath != null ||
                                                (available.apkUrl != null &&
                                                    available.sha256 != null)),
                                    modifier = mod,
                                ) {
                                    Text(
                                        when {
                                            updateState.downloading ->
                                                "下载中 ${updateState.progressPercent}%"
                                            downloadedPath != null -> "校验签名并安装"
                                            available.sha256 == null -> "请从发布页下载"
                                            else -> "下载更新 (${available.tagName})"
                                        }
                                    )
                                }
                            },
                        )
                    }
                }
            }

            item(key = "github-links") {
                Panel {
                    SectionHeading(
                        title = "GitHub 与开源项目",
                        supportingText = "点击直接跳转浏览器访问，或复制项目链接",
                    )
                    Spacer(Modifier.height(8.dp))
                    ABOUT_LINKS.forEachIndexed { index, item ->
                        if (index > 0) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                            )
                        }
                        AboutLinkRow(
                            item = item,
                            onClick = { openExternalUrl(item.url) },
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(GITHUB_PROFILE_URL))
                                scope.launch { snackbar.showSnackbar("已复制作者 GitHub 主页地址") }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("复制主页地址")
                        }
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(GITHUB_REPO_URL))
                                scope.launch { snackbar.showSnackbar("已复制项目仓库地址") }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("复制仓库地址")
                        }
                    }
                }
            }

            item(key = "architecture") {
                Panel {
                    SectionHeading(
                        title = "架构与数据边界",
                        supportingText = "面向长期低功耗采集与账号安全设计",
                    )
                    Spacer(Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        KeyValueRow("运行架构", "纯本地直连，无中转服务器")
                        KeyValueRow("会话加密", "Android Keystore AES-GCM")
                        KeyValueRow("密码策略", "随机安全键盘本地映射，不落盘")
                        KeyValueRow("后台采集", "WorkManager（最短 15 分钟周期）")
                        KeyValueRow("数据分析", "全部基于本地 Room 真实读数推算")
                    }
                }
            }

            item(key = "device-info") {
                Panel {
                    SectionHeading(
                        title = "版本与运行环境",
                        supportingText = "反馈问题时可参考以下信息",
                    )
                    Spacer(Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        KeyValueRow("客户端版本", "v$versionName (Build $versionCode)")
                        KeyValueRow("应用包名", context.packageName)
                        KeyValueRow("系统版本", "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                        KeyValueRow("当前设备", "${Build.MANUFACTURER} ${Build.MODEL}")
                        KeyValueRow("核心技术栈", "Kotlin · Compose M3 · Room · OkHttp")
                    }
                }
            }
        }
    }
}

@Composable
private fun AboutLinkRow(item: AboutLinkItem, onClick: () -> Unit) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .clickable(onClickLabel = "打开 ${item.title}", onClick = onClick)
                .semantics(mergeDescendants = true) {}
                .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = item.icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = item.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
