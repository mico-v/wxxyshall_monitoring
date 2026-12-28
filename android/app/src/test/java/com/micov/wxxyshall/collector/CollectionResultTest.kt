package com.micov.wxxyshall.collector

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CollectionResultTest {
    @Test
    fun noOpAndBusyRunsDoNotRewriteStatusOrRefreshWidgets() {
        assertFalse(CollectionResult(0, 0, emptyList()).hasChangesToPublish())
        assertFalse(
            CollectionResult(
                success = 0,
                failed = 0,
                errors = listOf("busy"),
                busy = true,
            )
            .hasChangesToPublish()
        )

        assertTrue(CollectionResult(1, 0, emptyList()).hasChangesToPublish())
        assertTrue(CollectionResult(0, 1, listOf("failed")).hasChangesToPublish())
        assertTrue(
            CollectionResult(
                success = 0,
                failed = 0,
                errors = emptyList(),
                authExpired = true,
            )
            .hasChangesToPublish()
        )
    }
}
