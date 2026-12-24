package com.micov.wxxyshall.domain

import java.time.ZoneOffset
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForecastEvaluatorTest {
    @Test
    fun walkForwardBacktestDetectsPartialDayDilutionAndAnonymizesExport() {
        val target =
            Target(
                key = "石湖校区|3号楼|502",
                campus = "石湖校区",
                building = "3号楼",
                room = "502",
                label = "主卧502",
                pollIntervalMinutes = 60,
                lowBalanceThreshold = 10.0,
            )

        // Start collection at 22:00 UTC on Day 1 (partial 2-hour first day!), consuming steady
        // 0.25 kWh/hour (= 6.0 kWh/day) for 5 days, with a +50 kWh recharge in the middle.
        val startEpoch = 22L * 3_600L
        var balance = 40.0
        var total = 100.0
        val readings =
            buildList {
                for (hour in 0..120) {
                    if (hour > 0) {
                        balance -= 0.25
                        if (hour == 48) {
                            balance += 50.0
                            total += 50.0
                        }
                    }
                    add(
                        Reading(
                            id = (hour + 1).toLong(),
                            surplusCharge = balance,
                            storedTotalUsage = total,
                            show = emptyMap(),
                            raw = emptyMap(),
                            epoch = startEpoch + hour * 3_600L,
                        )
                    )
                }
            }

        val slot = ForecastEvaluator.anonymizedDormSlot(0, target.key)
        val backtest = ForecastEvaluator.evaluateDorm(slot, target, readings, ZoneOffset.UTC)
        assertTrue(backtest.validIntervals >= 100)
        assertNotNull(backtest.recommendedModelId)

        val byId = backtest.models.associateBy { it.modelId }
        val calendarMetric = byId.getValue(ForecastEvaluator.MODEL_CALENDAR_14D)
        val timeWeightedMetric = byId.getValue(ForecastEvaluator.MODEL_TIME_WEIGHTED_14D)
        val ewmaMetric = byId.getValue(ForecastEvaluator.MODEL_EWMA_3D5)

        assertTrue(calendarMetric.checkpoints24h >= 8)
        assertTrue(calendarMetric.checkpoints72h >= 2)
        // Because Day 1 only had 2 hours (0.5 kWh), calendar-day averaging underestimates true 6.0 kWh/day,
        // whereas time-weighted and EWMA rates recover 6.0 kWh/day with near-zero error!
        // Production UsageAnalytics now uses EWMA (3.5d half-life), eliminating partial-day dilution!
        val liveAverage = UsageAnalytics.summarize(readings, zoneId = ZoneOffset.UTC).averageDailyKwh
        assertTrue("Expected live EWMA ~6.0 kWh/day but got $liveAverage", kotlin.math.abs(liveAverage - 6.0) < 0.05)
        assertTrue(timeWeightedMetric.mae24hKwh < 0.05)
        assertTrue(ewmaMetric.mae24hKwh < 0.05)
        assertTrue(timeWeightedMetric.mae24hKwh < calendarMetric.mae24hKwh)

        val artifacts =
            ForecastEvaluator.buildExportArtifacts(
                listOf(target to readings),
                nowEpochSec = 1_766_000_000L,
                zoneId = ZoneOffset.UTC,
            )
        val jsonText = artifacts.getValue("forecast_evaluation.json").toString(Charsets.UTF_8)
        val csvText = artifacts.getValue("readings_dataset.csv").toString(Charsets.UTF_8)
        assertTrue(jsonText.contains(slot))
        assertTrue(csvText.contains("dorm_slot,epoch,surplus_kwh,total_usage_kwh"))
        assertFalse(jsonText.contains("石湖校区"))
        assertFalse(jsonText.contains("502"))
        assertFalse(csvText.contains("石湖校区"))
        assertFalse(csvText.contains("502"))
    }
}
