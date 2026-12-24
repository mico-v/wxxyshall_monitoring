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
                reading(900_000, balance = 27.0, total = 200.0),
                reading(903_600, balance = 26.0, total = 200.0),
            )

        val summary =
            UsageAnalytics.summarize(
                readings,
                currentBalance = 26.0,
                zoneId = ZoneOffset.UTC,
            )

        // Rapid <5m refresh retains anchor (0 -> 3600 = 2.0 kWh); 900000s (~10.4d) > 7d cap is ignored.
        assertEquals(2, summary.intervals.size)
        assertEquals(2.0, summary.intervals[0].consumptionKwh, 0.001)
        assertEquals(1.0, summary.intervals[1].consumptionKwh, 0.001)
        // EWMA (half-life 3.5d) weights the recent 1.0 kWh/h (= 24 kWh/d) interval over the ~10.4d-old 2.0 kWh/h (= 48 kWh/d) interval.
        val lambda = kotlin.math.ln(2.0) / (3.5 * 86_400.0)
        val wOld = kotlin.math.exp(-lambda * (903_600.0 - 1_800.0))
        val wNew = kotlin.math.exp(-lambda * 1_800.0)
        val expectedDaily = ((2.0 * wOld + 1.0 * wNew) / (3_600.0 * (wOld + wNew))) * 86_400.0
        assertEquals(expectedDaily, summary.averageDailyKwh, 0.001)
        assertNotNull(summary.estimatedDaysRemaining)
        assertNotNull(summary.projectedEmptyEpoch)
    }

    @Test
    fun preservesEnergyAcrossMultiDayGapAndProratesMidnightBoundaries() {
        // Day 1 12:00 UTC -> Day 3 12:00 UTC (48h gap, 10 kWh consumed, +50 kWh recharge)
        // Day 3 12:00 UTC -> Day 11 12:00 UTC (8d gap > 7d cap, excluded)
        val readings =
            listOf(
                reading(12 * 3_600L, balance = 20.0, total = 100.0),
                reading(60 * 3_600L, balance = 60.0, total = 150.0),
                reading((10 * 24 + 12) * 3_600L, balance = 10.0, total = 150.0),
            )

        val summary =
            UsageAnalytics.summarize(
                readings,
                currentBalance = 10.0,
                zoneId = ZoneOffset.UTC,
            )

        assertEquals(1, summary.intervals.size)
        assertEquals(10.0, summary.intervals[0].consumptionKwh, 0.001)
        assertEquals(50.0, summary.intervals[0].rechargeKwh, 0.001)
        // 48h split across Day 1 (12h = 2.5 kWh), Day 2 (24h = 5.0 kWh), Day 3 (12h = 2.5 kWh).
        val byDay = summary.daily.associateBy { it.day }
        assertEquals(2.5, byDay.getValue(LocalDate.of(1970, 1, 1)).consumptionKwh, 0.001)
        assertEquals(5.0, byDay.getValue(LocalDate.of(1970, 1, 2)).consumptionKwh, 0.001)
        assertEquals(2.5, byDay.getValue(LocalDate.of(1970, 1, 3)).consumptionKwh, 0.001)
        assertEquals(50.0, byDay.getValue(LocalDate.of(1970, 1, 3)).rechargeKwh, 0.001)
    }

    @Test
    fun computesDayNightPowerPeakDaysAndThresholdRunway() {
        // UTC day 1 (1970-01-01): 02:00-04:00 (night, 1 kWh -> 0.5 kW), 04:00-10:00 (day, 0 kWh), 10:00-12:00 (day, 4 kWh -> 2.0 kW)
        // Gap day 1 12:00 -> day 2 14:00 (26h <= 7d energy cap, > 24h power cap -> included in energy/daily proration, excluded from power!)
        //   26h contains 0 kWh consumption (balance 35->35), prorated across day 1 (12h) and day 2 (14h).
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
        assertEquals(LocalDate.of(1970, 1, 1), summary.peakDaily?.day)
        assertEquals(LocalDate.of(1970, 1, 2), summary.minDaily?.day)
        assertEquals(2.0, summary.peakPowerKw ?: 0.0, 0.001)
        assertEquals(0.5, summary.nighttimePowerKw ?: 0.0, 0.001)
        // Daytime intervals (<=24h): 04:00-10:00 (0 kWh, 6h) + 10:00-12:00 (4 kWh, 2h) + 14:00-16:00 day2 (2 kWh, 2h) = 6 kWh / 10h = 0.6 kW
        assertEquals(0.6, summary.daytimePowerKw ?: 0.0, 0.001)
        assertEquals(
            (33.0 - 10.0) / summary.averageDailyKwh,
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
