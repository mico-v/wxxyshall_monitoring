package com.micov.wxxyshall.ui.components

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.micov.wxxyshall.domain.SchoolSession
import com.micov.wxxyshall.domain.SessionCodec

/** Copies sensitive authentication material with Android 13+ clipboard popup masking. */
internal fun copySensitiveText(context: Context, label: String, text: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    val clip = ClipData.newPlainText(label, text)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras =
            PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
    }
    manager.setPrimaryClip(clip)
}

private fun maskCredentialPreview(raw: String): String {
    if (raw.length <= 24) return "•".repeat(raw.length.coerceAtLeast(8))
    return "${raw.take(16)}\n  ••••••••（已隐藏中间敏感字符）••••••••\n${raw.takeLast(14)}"
}

@Composable
fun ExportSessionDialog(
    session: SchoolSession,
    onDismiss: () -> Unit,
    onCopied: (String) -> Unit = {},
) {
    val context = LocalContext.current
    var formatIndex by rememberSaveable { mutableIntStateOf(0) } // 0 = token.json, 1 = Cookie
    var revealed by remember { mutableStateOf(false) }

    val exportedText =
        remember(session, formatIndex) {
            if (formatIndex == 0) {
                SessionCodec.exportTokenJson(session)
            } else {
                SessionCodec.exportCookieString(session)
            }
        }
    val daysLeft = remember(session) { (session.secondsLeft() / 86_400L).toInt() }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth().widthIn(max = 460.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "导出登录凭证",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() },
                )
                InfoBanner(
                    text = "此凭证等同于账号 ${session.sno} 的当前登录态（约剩 $daysLeft 天），请勿发给他人。导入到你自己的 Go 服务端（token.json）或其他设备可共享会话不互踢。",
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AppFilterChip(
                        selected = formatIndex == 0,
                        onClick = { formatIndex = 0 },
                        label = { Text("服务端 token.json") },
                    )
                    AppFilterChip(
                        selected = formatIndex == 1,
                        onClick = { formatIndex = 1 },
                        label = { Text("浏览器 Cookie") },
                    )
                }

                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text =
                                    if (formatIndex == 0) {
                                        "可直接保存为服务端 data/token.json"
                                    } else {
                                        "可直接用于 synjones-auth Cookie 或请求头"
                                    },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(onClick = { revealed = !revealed }) {
                                Text(if (revealed) "隐藏明文" else "显示完整内容")
                            }
                        }
                        if (revealed) {
                            SelectionContainer {
                                Text(
                                    text = exportedText,
                                    style =
                                        MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = FontFamily.Monospace
                                        ),
                                )
                            }
                        } else {
                            Text(
                                text = maskCredentialPreview(exportedText),
                                style =
                                    MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = FontFamily.Monospace
                                    ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(2.dp))
                AdaptiveDialogActions(
                    secondary = { mod ->
                        OutlinedButton(onClick = onDismiss, modifier = mod) {
                            Text("关闭")
                        }
                    },
                    primary = { mod ->
                        Button(
                            onClick = {
                                copySensitiveText(
                                    context,
                                    if (formatIndex == 0) "wxxyshall-token-json"
                                    else "wxxyshall-cookie",
                                    exportedText,
                                )
                                onCopied(
                                    if (formatIndex == 0) {
                                        "已复制 token.json 登录凭证到剪贴板"
                                    } else {
                                        "已复制 synjones-auth Cookie 到剪贴板"
                                    }
                                )
                                onDismiss()
                            },
                            modifier = mod,
                        ) {
                            Text("复制到剪贴板")
                        }
                    },
                )
            }
        }
    }
}

@Composable
fun ImportSessionDialog(
    busy: Boolean,
    onDismiss: () -> Unit,
    onImport: (String, String) -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var rawText by remember { mutableStateOf("") }
    var fallbackSno by rememberSaveable { mutableStateOf("") }

    Dialog(onDismissRequest = { if (!busy) onDismiss() }) {
        Surface(
            modifier = Modifier.fillMaxWidth().widthIn(max = 460.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "导入登录凭证",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            val clip = clipboard.getText()?.text?.trim().orEmpty()
                            if (clip.isNotEmpty()) rawText = clip
                        },
                    ) {
                        Text("粘贴", maxLines = 1, softWrap = false)
                    }
                }
                Text(
                    text = "粘贴 Web 服务端导出的 token.json、浏览器 synjones-auth Cookie 或 Bearer Token，可在不挤掉原服务端会话的前提下同步登录。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = rawText,
                    onValueChange = { rawText = it },
                    label = { Text("Cookie / token.json 内容") },
                    placeholder = { Text("粘贴 token.json 或 synjones-auth=bearer ...") },
                    enabled = !busy,
                    minLines = 4,
                    maxLines = 7,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = fallbackSno,
                    onValueChange = { fallbackSno = it },
                    label = { Text("学号（选填，自动识别失败时使用）") },
                    enabled = !busy,
                    singleLine = true,
                    keyboardOptions =
                        KeyboardOptions(
                            keyboardType = KeyboardType.Ascii,
                            imeAction = ImeAction.Done,
                        ),
                    modifier = Modifier.fillMaxWidth(),
                )
                AdaptiveDialogActions(
                    secondary = { mod ->
                        OutlinedButton(
                            onClick = onDismiss,
                            enabled = !busy,
                            modifier = mod,
                        ) {
                            Text("取消", maxLines = 1, softWrap = false)
                        }
                    },
                    primary = { mod ->
                        Button(
                            onClick = {
                                val payload = rawText
                                rawText = ""
                                onImport(payload, fallbackSno.trim())
                                onDismiss()
                            },
                            enabled = !busy && rawText.isNotBlank(),
                            modifier = mod,
                        ) {
                            Text(
                                text = if (busy) "校验中…" else "导入登录",
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    },
                )
            }
        }
    }
}
