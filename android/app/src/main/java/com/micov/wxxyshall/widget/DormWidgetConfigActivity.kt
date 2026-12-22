package com.micov.wxxyshall.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.micov.wxxyshall.MainActivity
import com.micov.wxxyshall.WxxyshallApp
import com.micov.wxxyshall.ui.components.EmptyBlock
import com.micov.wxxyshall.ui.components.PageTopBar
import com.micov.wxxyshall.ui.components.formatBalance
import com.micov.wxxyshall.ui.theme.WxxyshallTheme
import kotlinx.coroutines.launch

/**
 * Configuration Activity launched when adding or reconfiguring a home screen AppWidget, or when
 * changing a widget's bound dormitory from Settings.
 */
class DormWidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)

        val widgetId =
            intent.getIntExtra(
                AppWidgetManager.EXTRA_APPWIDGET_ID,
                AppWidgetManager.INVALID_APPWIDGET_ID,
            )
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        val container = (application as WxxyshallApp).container
        val settings = container.appSettings

        setContent {
            val themeMode by settings.themeMode.collectAsStateWithLifecycle()
            val themePalette by settings.themePalette.collectAsStateWithLifecycle()
            val customThemeHex by settings.customThemeHex.collectAsStateWithLifecycle()
            val pureBlackDark by settings.pureBlackDark.collectAsStateWithLifecycle()
            val targets by container.targetRepository.targets.collectAsStateWithLifecycle(emptyList())
            val latestMap by
                container.readingRepository.observeLatest().collectAsStateWithLifecycle(emptyMap())
            val scope = rememberCoroutineScope()

            var selectedKey by remember {
                mutableStateOf(
                    DormWidgetUpdater.boundTargetKey(this@DormWidgetConfigActivity, widgetId)
                        .takeIf { it.isNotBlank() }
                )
            }
            var saving by remember { mutableStateOf(false) }

            LaunchedEffect(targets) {
                if (targets.isNotEmpty() && targets.none { it.key == selectedKey }) {
                    selectedKey = targets.first().key
                }
            }

            WxxyshallTheme(
                appearance =
                    com.micov.wxxyshall.domain.ThemeAppearance(
                        mode = themeMode,
                        palette = themePalette,
                        customHex = customThemeHex,
                        pureBlackDark = pureBlackDark,
                    )
            ) {
                Scaffold(
                    topBar = {
                        PageTopBar(
                            title = "选择小组件宿舍",
                            subtitle = "每个桌面小组件可独立绑定不同宿舍",
                            onBack = { finish() },
                        )
                    },
                    bottomBar = {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 2.dp,
                        ) {
                            Row(
                                modifier =
                                    Modifier.fillMaxWidth()
                                        .navigationBarsPadding()
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                OutlinedButton(
                                    onClick = { finish() },
                                    enabled = !saving,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("取消")
                                }
                                Button(
                                    onClick = {
                                        val chosen = selectedKey ?: return@Button
                                        saving = true
                                        scope.launch {
                                            DormWidgetUpdater.bindTargetKey(
                                                this@DormWidgetConfigActivity,
                                                widgetId,
                                                chosen,
                                            )
                                            DormWidgetUpdater.refreshFromLocal(
                                                applicationContext,
                                                intArrayOf(widgetId),
                                            )
                                            setResult(
                                                RESULT_OK,
                                                Intent()
                                                    .putExtra(
                                                        AppWidgetManager.EXTRA_APPWIDGET_ID,
                                                        widgetId,
                                                    ),
                                            )
                                            finish()
                                        }
                                    },
                                    enabled = !saving && selectedKey != null && targets.isNotEmpty(),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(if (saving) "保存中…" else "确认使用")
                                }
                            }
                        }
                    },
                ) { padding ->
                    if (targets.isEmpty()) {
                        Column(
                            modifier =
                                Modifier.fillMaxSize()
                                    .padding(padding)
                                    .padding(horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            EmptyBlock(
                                text = "尚未添加监控宿舍",
                                supportingText = "请先打开应用添加宿舍，添加后即可在桌面小组件中选择展示。",
                            )
                            Spacer(Modifier.height(12.dp))
                            Button(
                                onClick = {
                                    startActivity(
                                        Intent(
                                            this@DormWidgetConfigActivity,
                                            MainActivity::class.java,
                                        )
                                    )
                                }
                            ) {
                                Text("打开应用添加宿舍")
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize().padding(padding),
                            contentPadding =
                                PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(targets, key = { it.key }) { target ->
                                val isSelected = target.key == selectedKey
                                val surplus = latestMap[target.key]?.surplusCharge
                                Surface(
                                    onClick = { selectedKey = target.key },
                                    shape = MaterialTheme.shapes.medium,
                                    color =
                                        if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surface,
                                    border =
                                        BorderStroke(
                                            1.dp,
                                            if (isSelected) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.outlineVariant,
                                        ),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                text = target.label,
                                                style = MaterialTheme.typography.titleMedium,
                                            )
                                            Text(
                                                text =
                                                    "${target.campus} · ${target.building} ${target.room}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            Text(
                                                text = "当前余电 ${formatBalance(surplus)} kWh",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        if (isSelected) {
                                            Icon(
                                                imageVector = Icons.Outlined.Check,
                                                contentDescription = "已选择",
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
