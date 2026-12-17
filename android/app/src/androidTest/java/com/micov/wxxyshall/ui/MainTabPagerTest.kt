package com.micov.wxxyshall.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.micov.wxxyshall.ui.components.MainTabPager
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainTabPagerTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun draggingShowsBothAdjacentPagesAndSettlesAcrossAllFourTabs() {
        rule.setContent {
            val pager = rememberPagerState(pageCount = { 4 })
            MainTabPager(pager, Modifier.fillMaxSize().testTag("pager")) { page ->
                Box(Modifier.fillMaxSize().testTag("page-$page")) { Text("Page $page") }
            }
        }
        rule.onNodeWithTag("page-0").assertIsDisplayed()
        rule.onNodeWithTag("pager").performTouchInput {
            down(Offset(width * .85f, centerY))
            moveTo(Offset(width * .75f, centerY))
            moveTo(Offset(width * .2f, centerY), delayMillis = 400)
        }
        rule.onNodeWithTag("page-0").assertIsDisplayed()
        rule.onNodeWithTag("page-1").assertIsDisplayed()
        rule.onNodeWithTag("pager").performTouchInput { up() }
        rule.waitForIdle()
        rule.onNodeWithTag("page-1").assertIsDisplayed()
        rule.onNodeWithTag("pager").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        rule.onNodeWithTag("page-2").assertIsDisplayed()
        rule.onNodeWithTag("pager").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        rule.onNodeWithTag("page-3").assertIsDisplayed()
    }
}
