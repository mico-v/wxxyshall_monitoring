package com.micov.wxxyshall.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.micov.wxxyshall.diagnostics.Diagnostics
import com.micov.wxxyshall.ui.AppViewModel
import com.micov.wxxyshall.ui.components.AppFilterChip
import com.micov.wxxyshall.ui.components.InfoBanner
import com.micov.wxxyshall.ui.components.PageTopBar
import com.micov.wxxyshall.ui.components.Panel
import com.micov.wxxyshall.ui.components.StatusPill

@Composable
fun LoginScreen(viewModel: AppViewModel, snackbar: SnackbarHostState) {
    LaunchedEffect(Unit) {
        Diagnostics.screen("login")
    }
    val busy by viewModel.loginBusy.collectAsStateWithLifecycle()
    LoginContent(
        busy = busy,
        snackbar = snackbar,
        onLogin = viewModel::login,
        onCredentialLogin = viewModel::loginWithCredential,
        onOffline = viewModel::continueOffline,
    )
}

@Composable
internal fun LoginContent(
    busy: Boolean,
    snackbar: SnackbarHostState,
    onLogin: (String, String) -> Unit,
    onCredentialLogin: (String, String) -> Unit = { _, _ -> },
    onOffline: () -> Unit = {},
) {
    val clipboard = LocalClipboardManager.current
    var loginMode by rememberSaveable { mutableIntStateOf(0) } // 0 = 账号密码, 1 = Cookie / 凭证
    var username by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var credentialText by remember { mutableStateOf("") }
    var optionalSno by rememberSaveable { mutableStateOf("") }

    val canSubmitPassword = !busy && username.isNotBlank() && password.isNotBlank()
    val canSubmitCredential = !busy && credentialText.isNotBlank()

    fun submitPassword() {
        if (!canSubmitPassword) return
        val currentPassword = password
        password = ""
        onLogin(username.trim(), currentPassword)
    }

    fun submitCredential() {
        if (!canSubmitCredential) return
        val payload = credentialText
        credentialText = ""
        onCredentialLogin(payload, optionalSno.trim())
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            Column {
                PageTopBar(
                    title = "宿舍电费",
                    subtitle = "本地校园电费监控",
                )
                if (busy) {
                    LinearProgressIndicator(
                        modifier =
                            Modifier.fillMaxWidth().semantics {
                                contentDescription = "正在登录学校账号"
                            }
                    )
                }
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier =
                    Modifier.widthIn(max = 560.dp)
                        .fillMaxWidth()
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Panel(tonal = true, modifier = Modifier.weight(1f)) {
                        Row(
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
                                    "学校账号登录",
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.semantics { heading() },
                                )
                                Text(
                                    "登录后在本机采集学校余额，不经过项目服务器。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusPill(
                                text = "纯本地",
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            StatusPill(
                                text = "Keystore 加密",
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            StatusPill(
                                text = "支持服务端 Cookie",
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                Panel {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AppFilterChip(
                            selected = loginMode == 0,
                            onClick = { loginMode = 0 },
                            enabled = !busy,
                            label = { Text("账号密码登录") },
                        )
                        AppFilterChip(
                            selected = loginMode == 1,
                            onClick = { loginMode = 1 },
                            enabled = !busy,
                            label = { Text("Cookie / 凭证登录") },
                        )
                    }
                    Spacer(Modifier.height(12.dp))

                    if (loginMode == 0) {
                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = { Text("学校账号") },
                            placeholder = { Text("请输入学号") },
                            enabled = !busy,
                            singleLine = true,
                            keyboardOptions =
                                KeyboardOptions(
                                    keyboardType = KeyboardType.Ascii,
                                    imeAction = ImeAction.Next,
                                ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("学校密码") },
                            enabled = !busy,
                            singleLine = true,
                            visualTransformation =
                                if (passwordVisible) {
                                    VisualTransformation.None
                                } else {
                                    PasswordVisualTransformation()
                                },
                            trailingIcon = {
                                TextButton(
                                    onClick = { passwordVisible = !passwordVisible },
                                    enabled = !busy,
                                    modifier =
                                        Modifier.semantics {
                                            contentDescription =
                                                if (passwordVisible) "隐藏密码" else "显示密码"
                                        },
                                ) {
                                    Text(if (passwordVisible) "隐藏" else "显示")
                                }
                            },
                            keyboardOptions =
                                KeyboardOptions(
                                    keyboardType = KeyboardType.Password,
                                    imeAction = ImeAction.Done,
                                ),
                            keyboardActions = KeyboardActions(onDone = { submitPassword() }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(
                            onClick = ::submitPassword,
                            enabled = canSubmitPassword,
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                        ) {
                            Text(if (busy) "正在登录…" else "登录并开始采集")
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "支持 Web 服务端 token.json、浏览器 Cookie 或 synjones-auth",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = {
                                    val clip = clipboard.getText()?.text?.trim().orEmpty()
                                    if (clip.isNotEmpty()) credentialText = clip
                                },
                                enabled = !busy,
                            ) {
                                Text("粘贴剪贴板")
                            }
                        }
                        OutlinedTextField(
                            value = credentialText,
                            onValueChange = { credentialText = it },
                            label = { Text("登录 Cookie / token.json") },
                            placeholder = {
                                Text("粘贴服务端 token.json、synjones-auth=bearer ... 或 access_token")
                            },
                            enabled = !busy,
                            minLines = 4,
                            maxLines = 7,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = optionalSno,
                            onValueChange = { optionalSno = it },
                            label = { Text("学号（选填，token.json / JWT 自动识别）") },
                            placeholder = { Text("仅粘贴纯 Cookie 且无法自动识别时填写") },
                            enabled = !busy,
                            singleLine = true,
                            keyboardOptions =
                                KeyboardOptions(
                                    keyboardType = KeyboardType.Ascii,
                                    imeAction = ImeAction.Done,
                                ),
                            keyboardActions = KeyboardActions(onDone = { submitCredential() }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(
                            onClick = ::submitCredential,
                            enabled = canSubmitCredential,
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                        ) {
                            Text(if (busy) "正在校验凭证…" else "导入 Cookie 并登录")
                        }
                    }

                    OutlinedButton(
                        onClick = onOffline,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    ) {
                        Text("离线查看本机历史")
                    }
                }

                InfoBanner(
                    text =
                        if (loginMode == 1) {
                            "直接复用 Web 服务端已有 Cookie / token.json 登录，可与服务端共享同一有效会话，不会挤掉服务端在线状态。"
                        } else {
                            "学校对同一账号只保留一个设备会话。使用账号密码重新登录会使其他设备或服务器上的旧会话失效；如需共存请切换到“Cookie / 凭证登录”。"
                        },
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    action = { Icon(Icons.Outlined.Info, contentDescription = null) },
                )
                Text(
                    text = "登录密码与导入原文不会明文落盘。学校 token 使用 Android Keystore AES-GCM 加密保存，并可在设置中随时导出。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
