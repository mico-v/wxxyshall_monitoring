package com.micov.wxxyshall.ui.components

import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Real edge-to-edge paging without keeping inactive tabs composed while idle. */
@Composable
fun MainTabPager(
    state: PagerState,
    modifier: Modifier = Modifier,
    content: @Composable (Int) -> Unit,
) {
    HorizontalPager(
        state = state,
        modifier = modifier,
        beyondViewportPageCount = 0,
        key = { it },
    ) { page ->
        content(page)
    }
}
