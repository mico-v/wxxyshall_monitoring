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

    @Test
    fun computesDayNightPowerPeakDaysAndThresholdRunway() {
        // UTC day 1 (1970-01-01): 02:00-04:00 (night, 1 kWh -> 0.5 kW), 04:00-10:00 (day, 0 kWh), 10:00-12:00 (day, 4 kWh -> 2.0 kW)
        // Gap 12:00 -> day 2 14:00 (26h > 24h max interval, excluded)
        // UTC day 2 (1970-01-02): 14:00-16:00 (day, 2 kWh -> 1.0 kW)
        val readings =
            listOf(
                reading(2 * 3_600L, balance = 40.0, total = 100.0),
                reading(4 * 3_600L, balance = 39.0, total = 100.0),
                reading(10 * 3_600L, balance = 39.0, total = 100.0),
                reading(12 * 3_600L, balance = 35.0, total = 100.0),
                reading(38 * 3_600L, balance = 35.0, total = 100.0),
                reading(40 * 3_600L, balance = 33.0, total = 100.0),
            )

        val summary =
            UsageAnalytics.summarize(
                readings,
                currentBalance = 33.0,
                zoneId = ZoneOffset.UTC,
            )

        assertEquals(5.0, summary.yesterdayConsumptionKwh ?: 0.0, 0.001)
        assertEquals(2.0, summary.todayConsumptionKwh, 0.001)
        assertEquals(7.0, summary.last7DaysConsumptionKwh, 0.001)
        assertEquals(3.5, summary.averageDailyKwh, 0.001)
        assertEquals(LocalDate.of(1970, 1, 1), summary.peakDaily?.day)
        assertEquals(LocalDate.of(1970, 1, 2), summary.minDaily?.day)
        assertEquals(2.0, summary.peakPowerKw ?: 0.0, 0.001)
        assertEquals(0.5, summary.nighttimePowerKw ?: 0.0, 0.001)
        // Daytime intervals: 04:00-10:00 (0 kWh, 6h) + 10:00-12:00 (4 kWh, 2h) + 10:00-12:00 day2 (2 kWh, 2h) = 6 kWh / 10h = 0.6 kW
        assertEquals(0.6, summary.daytimePowerKw ?: 0.0, 0.001)
        assertEquals(
            (33.0 - 10.0) / 3.5,
            summary.estimatedDaysToThreshold(33.0, 10.0) ?: 0.0,
            0.001,
        )
        assertNotNull(summary.projectedThresholdEpoch(33.0, 10.0))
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
