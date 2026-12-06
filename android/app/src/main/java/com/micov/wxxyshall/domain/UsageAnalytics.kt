package com.micov.wxxyshall.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ceil
import kotlin.math.max

data class UsageInterval(
    val startEpoch: Long,
    val endEpoch: Long,
    val consumptionKwh: Double,
    val rechargeKwh: Double,
    val averagePowerKw: Double,
)

data class DailyUsage(
    val day: LocalDate,
    val consumptionKwh: Double,
    val rechargeKwh: Double,
    val endBalance: Double?,
    val averagePowerKw: Double?,
    val intervals: Int,
    val samples: Int,
)

data class UsageSummary(
    val intervals: List<UsageInterval> = emptyList(),
    val daily: List<DailyUsage> = emptyList(),
    val latestDelta: Double? = null,
    val todayConsumptionKwh: Double = 0.0,
    val averageDailyKwh: Double = 0.0,
    val latestPowerKw: Double? = null,
    val lastRechargeEpoch: Long? = null,
    val daysSinceRecharge: Int? = null,
    val consumptionSinceRechargeKwh: Double = 0.0,
    val estimatedDaysRemaining: Double? = null,
    val projectedEmptyEpoch: Long? = null,
)

object UsageAnalytics {
    private const val MIN_INTERVAL_SECONDS = 300L
    private const val MAX_INTERVAL_SECONDS = 86_400L
    private const val FORECAST_WINDOW_DAYS = 14

    fun summarize(
        readings: List<Reading>,
        currentBalance: Double? = readings.lastOrNull()?.surplusCharge,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): UsageSummary {
        if (readings.isEmpty()) return UsageSummary()

        val ordered = readings.sortedWith(compareBy<Reading>({ it.epoch }, { it.id }))
        val intervals = ordered.zipWithNext().mapNotNull { (previous, current) ->
            buildInterval(previous, current)
        }
        val daily =
            ordered
                .groupBy { Instant.ofEpochSecond(it.epoch).atZone(zoneId).toLocalDate() }
                .toSortedMap()
                .map { (day, rows) ->
                    val dayIntervals = intervals.filter {
                        Instant.ofEpochSecond(it.endEpoch).atZone(zoneId).toLocalDate() == day
                    }
                    val consumed = dayIntervals.sumOf { it.consumptionKwh }
                    val recharged = dayIntervals.sumOf { it.rechargeKwh }
                    val elapsed = dayIntervals.sumOf { it.endEpoch - it.startEpoch }
                    DailyUsage(
                        day = day,
                        consumptionKwh = consumed,
                        rechargeKwh = recharged,
                        endBalance = rows.lastOrNull()?.surplusCharge,
                        averagePowerKw =
                            if (elapsed > 0) consumed * 3_600.0 / elapsed else null,
                        intervals = dayIntervals.size,
                        samples = rows.size,
                    )
                }

        val latest = ordered.last()
        val latestDate = Instant.ofEpochSecond(latest.epoch).atZone(zoneId).toLocalDate()
        val recentDays =
            daily
                .takeLast(FORECAST_WINDOW_DAYS)
                .filter { it.intervals > 0 }
                .map { it.consumptionKwh }
        val averageDaily = if (recentDays.isNotEmpty()) recentDays.average() else 0.0
        val lastRechargeIndex = intervals.indexOfLast { it.rechargeKwh > 0.01 }
        val lastRecharge = intervals.getOrNull(lastRechargeIndex)
        val consumptionSinceRecharge =
            if (lastRechargeIndex >= 0) {
                intervals.drop(lastRechargeIndex + 1).sumOf { it.consumptionKwh }
            } else {
                intervals.sumOf { it.consumptionKwh }
            }
        val balance = currentBalance ?: latest.surplusCharge
        val estimatedDays =
            balance?.takeIf { it >= 0 && averageDaily > 0.01 }?.div(averageDaily)
        val projectedEmptyEpoch =
            estimatedDays?.let { latest.epoch + ceil(it * 86_400.0).toLong() }

        return UsageSummary(
            intervals = intervals,
            daily = daily,
            latestDelta =
                if (ordered.size >= 2) {
                    val previous = ordered[ordered.size - 2].surplusCharge
                    if (previous != null && latest.surplusCharge != null) {
                        latest.surplusCharge - previous
                    } else {
                        null
                    }
                } else {
                    null
                },
            todayConsumptionKwh =
                daily.firstOrNull { it.day == latestDate }?.consumptionKwh ?: 0.0,
            averageDailyKwh = averageDaily,
            latestPowerKw = intervals.lastOrNull()?.averagePowerKw,
            lastRechargeEpoch = lastRecharge?.endEpoch,
            daysSinceRecharge =
                lastRecharge?.let { max(0, ((latest.epoch - it.endEpoch) / 86_400L).toInt()) },
            consumptionSinceRechargeKwh = consumptionSinceRecharge,
            estimatedDaysRemaining = estimatedDays,
            projectedEmptyEpoch = projectedEmptyEpoch,
        )
    }

    private fun buildInterval(previous: Reading, current: Reading): UsageInterval? {
        val elapsed = current.epoch - previous.epoch
        if (elapsed < MIN_INTERVAL_SECONDS || elapsed > MAX_INTERVAL_SECONDS) return null
        val previousTotal = previous.totalUsage ?: return null
        val currentTotal = current.totalUsage ?: return null
        val previousBalance = previous.surplusCharge ?: return null
        val currentBalance = current.surplusCharge ?: return null
        if (currentTotal < previousTotal) return null
        val totalDelta = currentTotal - previousTotal
        val balanceDelta = currentBalance - previousBalance
        val consumption = max(0.0, totalDelta - balanceDelta)
        if (!consumption.isFinite() || !totalDelta.isFinite()) return null
        return UsageInterval(
            startEpoch = previous.epoch,
            endEpoch = current.epoch,
            consumptionKwh = consumption,
            rechargeKwh = max(0.0, totalDelta),
            averagePowerKw = consumption * 3_600.0 / elapsed,
        )
    }
}
