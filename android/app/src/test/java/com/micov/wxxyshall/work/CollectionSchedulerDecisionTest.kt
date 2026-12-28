package com.micov.wxxyshall.work

import com.micov.wxxyshall.domain.Target
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CollectionSchedulerDecisionTest {
    @Test
    fun onlyDueTargetsTriggerImmediateOneTimeCollection() {
        val target =
            Target(
                key = "A|B|101",
                campus = "A",
                building = "B",
                room = "101",
                label = "101",
                nextDueAt = 10_000L,
            )

        assertFalse(hasDueTargets(emptyList(), now = 10_000L))
        assertFalse(hasDueTargets(listOf(target), now = 9_999L))
        assertTrue(hasDueTargets(listOf(target), now = 10_000L))
        assertTrue(hasDueTargets(listOf(target), now = 10_001L))
    }
}
