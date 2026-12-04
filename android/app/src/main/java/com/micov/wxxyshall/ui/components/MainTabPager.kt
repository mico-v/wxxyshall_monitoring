package com.micov.wxxyshall.ui.components

import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Real edge-to-edge paging: neighboring pages remain visible throughout a drag. */
@Composable
fun MainTabPager(
    state: PagerState,
    modifier: Modifier = Modifier,
    content: @Composable (Int) -> Unit,
) {
    HorizontalPager(
        state = state,
        modifier = modifier,
        beyondViewportPageCount = 1,
        key = { it },
    ) { page ->
        content(page)
    }
}
