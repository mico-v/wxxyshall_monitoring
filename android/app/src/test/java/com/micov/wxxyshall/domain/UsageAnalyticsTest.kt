package com.micov.wxxyshall.domain

import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class UsageAnalyticsTest {
    @Test
    fun derivesConsumptionAndRechargeFromMeterTotalAndBalance() {
        val readings =
            listOf(
                reading(0, balance = 20.0, total = 100.0),
                reading(3_600, balance = 19.0, total = 100.0),
                reading(7_200, balance = 69.0, total = 150.0),
                reading(10_800, balance = 67.5, total = 150.0),
            )

        val summary =
            UsageAnalytics.summarize(
                readings,
                currentBalance = 67.5,
                zoneId = ZoneOffset.UTC,
            )

        assertEquals(3, summary.intervals.size)
        assertEquals(1.0, summary.intervals[0].consumptionKwh, 0.001)
        assertEquals(50.0, summary.intervals[1].rechargeKwh, 0.001)
        assertEquals(1.5, summary.intervals[2].consumptionKwh, 0.001)
        assertEquals(1.5, summary.consumptionSinceRechargeKwh, 0.001)
        assertEquals(1.5, summary.latestPowerKw ?: 0.0, 0.001)
    }

    @Test
    fun ignoresUnsafeIntervalsAndBuildsDailyAverage() {
        val readings =
            listOf(
                reading(0, balance = 30.0, total = 200.0),
                reading(120, balance = 29.9, total = 200.0),
                reading(3_600, balance = 28.0, total = 200.0),
                reading(95_000, balance = 27.0, total = 200.0),
                reading(98_600, balance = 26.0, total = 200.0),
            )

        val summary =
            UsageAnalytics.summarize(
                readings,
                currentBalance = 26.0,
                zoneId = ZoneOffset.UTC,
            )

        assertEquals(2, summary.intervals.size)
        assertEquals(1.45, summary.averageDailyKwh, 0.001)
        assertEquals(26.0 / 1.45, summary.estimatedDaysRemaining ?: 0.0, 0.001)
        assertNotNull(summary.projectedEmptyEpoch)
        assertEquals(LocalDate.of(1970, 1, 2), summary.daily.last().day)
    }

    private fun reading(epoch: Long, balance: Double, total: Double) =
        Reading(
            surplusCharge = balance,
            storedTotalUsage = total,
            show = emptyMap(),
            raw = emptyMap(),
            epoch = epoch,
        )
}
