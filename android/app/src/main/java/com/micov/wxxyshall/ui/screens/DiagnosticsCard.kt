package com.micov.wxxyshall.ui.screens

import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.micov.wxxyshall.diagnostics.AnalyticsUploader
import com.micov.wxxyshall.diagnostics.Diagnostics
import com.micov.wxxyshall.domain.DormForecastBacktest
import com.micov.wxxyshall.domain.Target
import com.micov.wxxyshall.ui.AppViewModel
import com.micov.wxxyshall.ui.components.InfoBanner
import com.micov.wxxyshall.ui.components.KeyValueRow
import com.micov.wxxyshall.ui.components.Panel
import com.micov.wxxyshall.ui.components.SectionHeading
import com.micov.wxxyshall.ui.components.StatusPill
import com.micov.wxxyshall.ui.components.formatSigned
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun DiagnosticsCard(viewModel: AppViewModel? = null) {
    val enabled by Diagnostics.enabled.collectAsStateWithLifecycle()
    val dataRecording by Diagnostics.dataRecordingEnabled.collectAsStateWithLifecycle()
    val storageError by Diagnostics.storageError.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmEnable by remember { mutableStateOf(false) }
    var confirmEnableData by remember { mutableStateOf(false) }
    var confirmUpload by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var uploading by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var backtests by remember { mutableStateOf<List<Pair<Target, DormForecastBacktest>>>(emptyList()) }
    var loadingBacktest by remember { mutableStateOf(false) }
    val uploader = remember { AnalyticsUploader() }
    val packageMeta =
        remember(context) {
            runCatching {
                    val info = context.packageManager.getPackageInfo(context.packageName, 0)
                    (info.versionName.orEmpty().ifBlank { "0.7.1" }) to context.packageName
                }
                .getOrDefault("0.7.1" to context.packageName)
        }

    LaunchedEffect(viewModel, dataRecording) {
        if (viewModel != null) {
            loadingBacktest = true
            try {
                backtests = viewModel.loadForecastBacktests()
            } finally {
                loadingBacktest = false
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeading(
                    title = "Debug 诊断模式",
                    supportingText = "本机记录运行耗时与帧率，关闭后停止采集但保留可导出报告",
                    action = {
                        StatusPill(
                            text = if (enabled) "记录中" else "已关闭",
                            containerColor =
                                if (enabled) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                            contentColor =
                                if (enabled) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                        )
                    },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(if (enabled) "已开启运行诊断记录" else "默认关闭", modifier = Modifier.weight(1f))
                    Switch(
                        checked = enabled,
                        enabled = !busy && !uploading,
                        onCheckedChange = {
                            if (it) confirmEnable = true else Diagnostics.setEnabled(false)
                        },
                        modifier = Modifier.semantics { contentDescription = "Debug 诊断模式" },
                    )
                }

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                )

                Row(
                    modifier =
                        Modifier.fillMaxWidth()
                            .toggleable(
                                value = dataRecording,
                                enabled = !busy && !uploading,
                                role = Role.Switch,
                                onValueChange = { next ->
                                    if (next) confirmEnableData = true
                                    else Diagnostics.setDataRecordingEnabled(false)
                                },
                            )
                            .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "记录读数与预测评估数据",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "导出 ZIP 或手动上传时附带匿名化电表序列（readings_dataset.csv）与预测算法准确度回测（forecast_evaluation.json），用于调优续航模型",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = dataRecording,
                        onCheckedChange = null,
                        enabled = !busy && !uploading,
                    )
                }

                Text(
                    "记录关键操作、网络状态与耗时、异常堆栈符号、后台采集结果，以及前台每 30 秒的内存、CPU 和帧耗时。即使开启读数记录模式，也绝不记录学号、密码、Cookie/Token、订单编号、真实房间名或支付键盘。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (busy || uploading) LinearProgressIndicator(Modifier.fillMaxWidth())
                OutlinedButton(
                    enabled = !busy && !uploading,
                    onClick = {
                        busy = true
                        feedback = null
                        scope.launch {
                            try {
                                val file = Diagnostics.export()
                                val uri =
                                    FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.files",
                                        file,
                                    )
                                val share =
                                    Intent(Intent.ACTION_SEND).apply {
                                        type = "application/zip"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        clipData = ClipData.newRawUri("诊断报告", uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                context.startActivity(Intent.createChooser(share, "保存或分享诊断报告"))
                                feedback =
                                    if (dataRecording) {
                                        "报告已生成（含匿名读数序列与预测算法回测报告），请在分享面板保存或发送。"
                                    } else {
                                        "报告已生成，请在分享面板保存或发送。建议发送前检查报告内容。"
                                    }
                            } catch (error: CancellationException) {
                                throw error
                            } catch (_: Exception) {
                                feedback = "导出失败，请检查存储空间或是否有可接收 ZIP 文件的应用。"
                            } finally {
                                busy = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (dataRecording) "导出诊断与预测评估 ZIP" else "导出诊断报告 ZIP"
                    )
                }
                OutlinedButton(
                    enabled = dataRecording && !busy && !uploading,
                    onClick = { confirmUpload = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (uploading) "正在上传匿名分析数据…" else "上传匿名分析数据")
                }
                if (!dataRecording) {
                    Text(
                        "开启“记录读数与预测评估数据”后可手动上传匿名分析包。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(enabled = !busy && !uploading, onClick = { confirmClear = true }) {
                    Text("清除诊断日志与已导出报告")
                }
                (storageError ?: feedback)?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        if (viewModel != null) {
            Panel {
                SectionHeading(
                    title = "预测模型准确度回测",
                    supportingText = "基于本机历史读数进行 24h / 72h 无未来信息滚动回测（MAE 越低越准）",
                    action = {
                        OutlinedButton(
                            enabled = !loadingBacktest,
                            onClick = {
                                scope.launch {
                                    loadingBacktest = true
                                    try {
                                        backtests = viewModel.loadForecastBacktests()
                                    } finally {
                                        loadingBacktest = false
                                    }
                                }
                            },
                        ) {
                            Text("刷新回测")
                        }
                    },
                )
                Spacer(Modifier.height(8.dp))
                if (loadingBacktest) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else if (backtests.isEmpty()) {
                    InfoBanner(text = "尚未添加监控宿舍；添加并积累超过 42 小时读数后可查看预测误差回测。")
                } else {
                    backtests.forEachIndexed { idx, (target, report) ->
                        if (idx > 0) {
                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 10.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                            )
                        }
                        Text(
                            text = "${target.label}（样本 ${report.totalReadings} 条 · 跨度 ${String.format(Locale.US, "%.1f", report.spanHours)}h）",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Spacer(Modifier.height(4.dp))
                        val checkpoints = report.models.firstOrNull()?.checkpoints24h ?: 0
                        if (checkpoints == 0) {
                            Text(
                                text = "当前连续读数跨度尚不足以完成 24h 滚动检验（需至少 18h 历史 + 后续 24h 实际观测）；仍会导出原始序列供离线分析。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            report.models.forEach { metric ->
                                val isBest = metric.modelId == report.recommendedModelId
                                val mapeText =
                                    metric.mape24hPercent?.let {
                                        " · MAPE ${String.format(Locale.US, "%.1f%%", it)}"
                                    }.orEmpty()
                                KeyValueRow(
                                    label =
                                        if (isBest) "★ ${metric.label}" else metric.label,
                                    value =
                                        "MAE ${String.format(Locale.US, "%.2f", metric.mae24hKwh)} kWh" +
                                            " · 偏差 ${formatSigned(metric.bias24hKwh)} kWh" +
                                            mapeText,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmEnable) {
        AlertDialog(
            onDismissRequest = { confirmEnable = false },
            title = { Text("开启 Debug 诊断模式？") },
            text = {
                Text(
                    "仅在本机记录脱敏后的程序事件与性能数据，可能产生少量耗电和存储开销。无需额外权限，不会上传数据。测试完成后可关闭并导出报告。"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmEnable = false
                        Diagnostics.setEnabled(true)
                    }
                ) {
                    Text("开启")
                }
            },
            dismissButton = { TextButton(onClick = { confirmEnable = false }) { Text("取消") } },
        )
    }

    if (confirmEnableData) {
        AlertDialog(
            onDismissRequest = { confirmEnableData = false },
            title = { Text("开启读数与预测评估记录？") },
            text = {
                Text(
                    "开启后将同时启用 Debug 诊断，并在本机日志与导出的 ZIP 中包含匿名化电表读数（时间戳、剩余电量、总用电量）与预测误差回测结果，便于分析与优化续航算法。不包含学号、密码、Cookie/Token、订单号或真实房间名称，也不会自动上传。"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmEnableData = false
                        Diagnostics.setDataRecordingEnabled(true)
                    }
                ) {
                    Text("开启记录")
                }
            },
            dismissButton = { TextButton(onClick = { confirmEnableData = false }) { Text("取消") } },
        )
    }

    if (confirmUpload) {
        AlertDialog(
            onDismissRequest = { confirmUpload = false },
            title = { Text("上传匿名分析数据？") },
            text = {
                Text(
                    "本次会生成并上传一个 ZIP，只包含匿名宿舍槽位读数序列、预测算法回测结果，以及应用版本、导出时间和隐私说明。不会上传诊断日志、设备型号、账号、密码、Token、订单号、真实房间名或 HTTP 内容。文件将保存到 wxxyshall.mioc.cc 的 Cloudflare R2 存储，整个过程需要你手动确认。"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmUpload = false
                        uploading = true
                        feedback = null
                        scope.launch {
                            try {
                                val bundle = Diagnostics.exportAnalytics()
                                val requestId =
                                    uploader.upload(
                                        bundle = bundle,
                                        appVersion = packageMeta.first,
                                        packageName = packageMeta.second,
                                    )
                                feedback =
                                    "匿名分析数据已上传（编号 ${requestId.take(8)}，${bundle.size} 字节）。"
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                feedback = error.message ?: "匿名分析数据上传失败，请稍后重试。"
                            } finally {
                                uploading = false
                            }
                        }
                    }
                ) {
                    Text("确认上传")
                }
            },
            dismissButton = { TextButton(onClick = { confirmUpload = false }) { Text("取消") } },
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清除本机诊断记录？") },
            text = {
                Text(
                    "将删除日志与缓存中的诊断 ZIP，不会删除电量历史、登录会话或已发送的报告。诊断仍开启时会继续生成新日志。"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClear = false
                        busy = true
                        scope.launch {
                            try {
                                Diagnostics.clear()
                                feedback = "本机诊断记录已清除。"
                            } catch (error: CancellationException) {
                                throw error
                            } catch (_: Exception) {
                                feedback = "清除失败，请稍后重试。"
                            } finally {
                                busy = false
                            }
                        }
                    }
                ) {
                    Text("清除")
                }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消") } },
        )
    }
}
