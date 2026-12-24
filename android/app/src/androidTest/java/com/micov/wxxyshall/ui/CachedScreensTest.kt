package com.micov.wxxyshall.ui

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.micov.wxxyshall.domain.Target
import com.micov.wxxyshall.security.SecureSessionStore
import com.micov.wxxyshall.ui.screens.AboutScreen
import com.micov.wxxyshall.ui.screens.AddRoomScreen
import com.micov.wxxyshall.ui.screens.CampusCardScreen
import com.micov.wxxyshall.ui.screens.OrdersScreen
import com.micov.wxxyshall.ui.screens.SettingsScreen
import com.micov.wxxyshall.ui.theme.WxxyshallTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** No school account or network is required for editing saved configuration or viewing settings. */
@RunWith(AndroidJUnit4::class)
class CachedScreensTest {
    @get:Rule val rule = createComposeRule()

    @Before
    fun useOfflineSession() = runBlocking {
        SecureSessionStore(InstrumentationRegistry.getInstrumentation().targetContext).clear()
    }

    @Test
    fun existingRoomRendersImmediatelyWithoutLoadingSchoolOptions() {
        val target =
            Target(
                key = "cached-campus|cached-building|cached-room",
                campus = "cached-campus",
                building = "cached-building",
                room = "cached-room",
                label = "本地宿舍",
            )
        rule.setContent {
            val vm: AppViewModel = viewModel()
            WxxyshallTheme {
                AddRoomScreen(viewModel = vm, existing = target, onBack = {}, onSaved = {})
            }
        }
        rule.onNodeWithText("编辑宿舍").assertIsDisplayed()
        rule.onNodeWithText(target.campus).assertIsDisplayed()
        rule.onNodeWithText(target.building).assertIsDisplayed()
        rule.onNodeWithText(target.room).assertIsDisplayed()
        rule.onNodeWithContentDescription("正在加载宿舍选项").assertDoesNotExist()
        rule.onNodeWithText("刷新校区、楼栋和房间选项").assertDoesNotExist()
        // The lazy item may not exist yet on compact CI screens. Scroll the container by key
        // before looking up the save button, rather than requiring it to be precomposed.
        rule.onNode(hasScrollToIndexAction()).performScrollToKey("save")
        rule.onNodeWithText("保存配置").assertIsDisplayed().assertIsEnabled()
    }

    @Test
    fun offlineOrderStatusSwitchDoesNotLeaveALoadingSpinner() {
        rule.setContent {
            val vm: AppViewModel = viewModel()
            WxxyshallTheme { OrdersScreen(vm, onOrder = {}) }
        }
        rule.onNodeWithText("待支付").performClick()
        rule.onNodeWithContentDescription("正在刷新学校订单").assertDoesNotExist()
        rule.onNodeWithText("请先登录学校账号后刷新订单").assertIsDisplayed()
        rule.onNodeWithText("已支付").performClick()
        rule.onNodeWithContentDescription("正在刷新学校订单").assertDoesNotExist()
    }

    @Test
    fun offlineCampusCardDoesNotLeaveALoadingSpinner() {
        rule.setContent {
            val vm: AppViewModel = viewModel()
            WxxyshallTheme { CampusCardScreen(vm) }
        }
        rule.onNodeWithText("校园卡").assertIsDisplayed()
        rule.onNodeWithContentDescription("正在刷新校园卡").assertDoesNotExist()
        rule.onNodeWithText("请先登录学校账号后刷新校园卡").assertIsDisplayed()
        rule.onNodeWithContentDescription("上个月").performClick()
        rule.onNodeWithContentDescription("正在刷新校园卡").assertDoesNotExist()
    }

    @Test
    fun settingsListNavigatesIntoDeduplicatedSubScreensAndKeepsAboutOnlyAtBottom() {
        rule.setContent {
            val vm: AppViewModel = viewModel()
            WxxyshallTheme { SettingsScreen(vm) }
        }
        rule.onNodeWithText("账号").assertIsDisplayed()
        rule.onNodeWithText("外观").assertIsDisplayed()
        rule.onNodeWithText("配置").assertIsDisplayed()
        rule.onNodeWithText("安全").assertIsDisplayed()
        rule.onNodeWithText("调试").assertIsDisplayed()
        rule.onNode(hasScrollToIndexAction()).performScrollToKey("about-entry")
        rule.onNodeWithText("关于与项目信息").assertIsDisplayed()

        rule.onNode(hasScrollToIndexAction()).performScrollToKey("settings-sections")
        rule.onNodeWithText("账号").performClick()
        rule.onNodeWithText("已保存账号").assertIsDisplayed()
        rule.onNodeWithText("密码登录").assertIsDisplayed()
        rule.onNodeWithText("导入凭证").assertIsDisplayed()
        rule.onNodeWithText("关于与项目信息").assertDoesNotExist()
        rule.onNodeWithContentDescription("返回").performClick()

        rule.onNodeWithText("外观").performClick()
        rule.onNodeWithText("纯黑深色背景（OLED）").assertIsDisplayed()
        rule.onNodeWithText("主题配色").assertIsDisplayed()
        rule.onNodeWithText("关于与项目信息").assertDoesNotExist()
        rule.onNodeWithContentDescription("返回").performClick()

        rule.onNodeWithText("配置").performClick()
        rule.onNodeWithText("每日消耗列表").assertIsDisplayed()
        rule.onNodeWithText("多宿舍首页布局").assertIsDisplayed()
        rule.onNodeWithText("桌面小组件").assertIsDisplayed()
        rule.onNodeWithText("关于与项目信息").assertDoesNotExist()
        rule.onNodeWithContentDescription("返回").performClick()

        rule.onNodeWithText("安全").performClick()
        rule.onNodeWithText("充值身份验证").assertIsDisplayed()
        rule.onNodeWithText("导入凭证").assertDoesNotExist()
        rule.onNodeWithText("导出凭证").assertDoesNotExist()
        rule.onNodeWithText("关于与项目信息").assertDoesNotExist()
        rule.onNodeWithContentDescription("返回").performClick()

        rule.onNodeWithText("调试").performClick()
        rule.onNodeWithText("Debug 诊断模式").assertIsDisplayed()
        rule.onNodeWithText("记录读数与预测评估数据").assertIsDisplayed()
        rule.onNodeWithText("关于与项目信息").assertDoesNotExist()
    }

    @Test
    fun aboutScreenDisplaysUpdatePanelAndGithubLinks() {
        rule.setContent { WxxyshallTheme { AboutScreen(onBack = {}) } }
        rule.onNodeWithText("关于与项目信息").assertIsDisplayed()
        rule.onNodeWithText("应用更新").assertIsDisplayed()
        rule.onNodeWithText("检查更新").assertIsDisplayed()
        rule.onNode(hasScrollToIndexAction()).performScrollToKey("github-links")
        rule.onNodeWithText("作者 GitHub 主页").assertIsDisplayed()
        rule.onNodeWithText("项目开源仓库").assertIsDisplayed()
    }
}
