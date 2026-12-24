package com.micov.wxxyshall.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.material3.SnackbarHostState
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.micov.wxxyshall.ui.screens.LoginContent
import com.micov.wxxyshall.ui.theme.WxxyshallTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LoginScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun loginScreenRendersForFreshInstall() {
        composeRule.setContent {
            WxxyshallTheme {
                LoginContent(
                    busy = false,
                    snackbar = SnackbarHostState(),
                    onLogin = { _, _ -> },
                )
            }
        }
        composeRule.onNodeWithText("宿舍电费").assertIsDisplayed()
        composeRule.onNodeWithText("学校账号").assertIsDisplayed()
        composeRule.onNodeWithText("学校密码").assertIsDisplayed()
        composeRule.onNodeWithText("密码登录").assertIsDisplayed()
        composeRule.onNodeWithText("凭证登录").assertIsDisplayed()
    }
}
