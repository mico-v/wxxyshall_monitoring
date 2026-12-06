package com.micov.wxxyshall.ui.screens

import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.micov.wxxyshall.diagnostics.Diagnostics
import com.micov.wxxyshall.ui.components.Panel
import com.micov.wxxyshall.ui.components.SectionHeading
import com.micov.wxxyshall.ui.components.StatusPill
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun DiagnosticsCard() {
    val enabled by Diagnostics.enabled.collectAsStateWithLifecycle()
    val storageError by Diagnostics.storageError.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmEnable by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }

    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionHeading(
                title = "Debug 诊断模式",
                supportingText = "本机脱敏记录，关闭后停止采集但保留可导出报告",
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
            Row(Modifier.fillMaxWidth()) {
                Text(if (enabled) "已开启诊断记录" else "默认关闭", modifier = Modifier.weight(1f))
                Switch(
                    checked = enabled,
                    enabled = !busy,
                    onCheckedChange = {
                        if (it) confirmEnable = true else Diagnostics.setEnabled(false)
                    },
                    modifier = Modifier.semantics { contentDescription = "Debug 诊断模式" },
                )
            }
            Text(
                "记录关键操作、网络状态与耗时、异常堆栈符号、后台采集结果，以及前台每 30 秒的内存、CPU 和帧耗时。不会读取其他应用或系统完整日志。",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "日志仅存本机，最多 4 × 1 MiB，旧记录自动覆盖；关闭后停止采集但保留报告。不会记录账号、密码、令牌、宿舍/订单编号、支付键盘或请求正文，也不会自动上传。报告包含机型、系统和测试时间。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "诊断本身会有少量性能开销。发现问题后请及时导出，并附上测试时长、操作步骤、网络环境和异常发生时间。",
                style = MaterialTheme.typography.bodySmall,
            )
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            OutlinedButton(
                enabled = !busy,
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
                            feedback = "报告已生成，请在分享面板保存或发送。建议发送前检查报告内容。"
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
                Text("导出诊断报告 ZIP")
            }
            TextButton(enabled = !busy, onClick = { confirmClear = true }) { Text("清除诊断日志与已导出报告") }
            (storageError ?: feedback)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
    if (confirmEnable)
        AlertDialog(
            onDismissRequest = { confirmEnable = false },
            title = { Text("开启 Debug 诊断模式？") },
            text = { Text("仅在本机记录脱敏后的程序事件与性能数据，可能产生少量耗电和存储开销。无需额外权限，不会上传数据。测试完成后可关闭并导出报告。") },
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
    if (confirmClear)
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清除本机诊断记录？") },
            text = { Text("将删除日志与缓存中的诊断 ZIP，不会删除电量历史、登录会话或已发送的报告。诊断仍开启时会继续生成新日志。") },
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
