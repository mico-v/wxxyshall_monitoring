package com.micov.wxxyshall.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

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
    val coveredSeconds: Long = 0L,
)

data class UsageSummary(
    val intervals: List<UsageInterval> = emptyList(),
    val daily: List<DailyUsage> = emptyList(),
    val latestDelta: Double? = null,
    val todayConsumptionKwh: Double = 0.0,
    val yesterdayConsumptionKwh: Double? = null,
    val last7DaysConsumptionKwh: Double = 0.0,
    val last7DaysAverageDailyKwh: Double = 0.0,
    val averageDailyKwh: Double = 0.0,
    val latestPowerKw: Double? = null,
    val averagePowerKw: Double? = null,
    val peakPowerKw: Double? = null,
    val daytimePowerKw: Double? = null,
    val nighttimePowerKw: Double? = null,
    val peakDaily: DailyUsage? = null,
    val minDaily: DailyUsage? = null,
    val rechargeCount: Int = 0,
    val totalRechargedKwh: Double = 0.0,
    val lastRechargeKwh: Double? = null,
    val lastRechargeEpoch: Long? = null,
    val daysSinceRecharge: Int? = null,
    val consumptionSinceRechargeKwh: Double = 0.0,
    val estimatedDaysRemaining: Double? = null,
    val projectedEmptyEpoch: Long? = null,
    val sampleCount: Int = 0,
    val firstEpoch: Long? = null,
    val lastEpoch: Long? = null,
) {
    fun estimatedDaysToThreshold(currentBalance: Double?, threshold: Double): Double? {
        val balance = currentBalance ?: return null
        if (!balance.isFinite() || !threshold.isFinite() || averageDailyKwh <= 0.01) return null
        if (balance <= threshold) return 0.0
        return (balance - threshold) / averageDailyKwh
    }

    fun projectedThresholdEpoch(currentBalance: Double?, threshold: Double): Long? {
        val anchor = lastEpoch ?: return null
        val days = estimatedDaysToThreshold(currentBalance, threshold) ?: return null
        return anchor + ceil(days * 86_400.0).toLong()
    }
}

object UsageAnalytics {
    private const val MIN_INTERVAL_SECONDS = 300L
    internal const val MAX_POWER_INTERVAL_SECONDS = 86_400L
    internal const val MAX_ENERGY_INTERVAL_SECONDS = 7L * 86_400L
    private const val FORECAST_WINDOW_DAYS = 14
    private const val FORECAST_WINDOW_SECONDS = FORECAST_WINDOW_DAYS * 86_400L
    private const val EWMA_HALF_LIFE_SECONDS = 3.5 * 86_400.0
    private const val RECENT_EXTREMA_WINDOW_DAYS = 30
    private const val RECHARGE_EPSILON_KWH = 0.01

    private class DayAccumulator(
        var consumed: Double = 0.0,
        var recharged: Double = 0.0,
        var coveredSeconds: Long = 0L,
        var intervals: Int = 0,
    )

    fun summarize(
        readings: List<Reading>,
        currentBalance: Double? = readings.lastOrNull()?.surplusCharge,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): UsageSummary {
        if (readings.isEmpty()) return UsageSummary()

        val ordered =
            if (isOrdered(readings)) readings
            else readings.sortedWith(compareBy<Reading>({ it.epoch }, { it.id }))
        val intervals = ArrayList<UsageInterval>(max(0, ordered.size - 1))
        var anchor = ordered[0]
        for (i in 1 until ordered.size) {
            val current = ordered[i]
            val elapsed = current.epoch - anchor.epoch
            if (elapsed < MIN_INTERVAL_SECONDS) {
                val anchorTotal = anchor.totalUsage
                val currentTotal = current.totalUsage
                if (anchorTotal != null && currentTotal != null && currentTotal < anchorTotal) {
                    anchor = current
                }
                continue
            }
            buildInterval(anchor, current)?.let(intervals::add)
            anchor = current
        }

        // Prorate multi-hour and multi-day intervals across local midnight boundaries.
        val dayAccumulators = HashMap<LocalDate, DayAccumulator>()
        for (interval in intervals) {
            val span = interval.endEpoch - interval.startEpoch
            if (span <= 0L) continue
            if (interval.rechargeKwh > RECHARGE_EPSILON_KWH) {
                val endDay = Instant.ofEpochSecond(interval.endEpoch).atZone(zoneId).toLocalDate()
                dayAccumulators.getOrPut(endDay) { DayAccumulator() }.recharged +=
                    interval.rechargeKwh
            }
            var day = Instant.ofEpochSecond(interval.startEpoch).atZone(zoneId).toLocalDate()
            val lastDay =
                Instant.ofEpochSecond(interval.endEpoch - 1L).atZone(zoneId).toLocalDate()
            while (!day.isAfter(lastDay)) {
                val dayStart = day.atStartOfDay(zoneId).toEpochSecond()
                val dayEnd = day.plusDays(1).atStartOfDay(zoneId).toEpochSecond()
                val overlap = min(interval.endEpoch, dayEnd) - max(interval.startEpoch, dayStart)
                if (overlap > 0L) {
                    val acc = dayAccumulators.getOrPut(day) { DayAccumulator() }
                    acc.consumed += interval.consumptionKwh * (overlap.toDouble() / span.toDouble())
                    acc.coveredSeconds += overlap
                    acc.intervals++
                }
                day = day.plusDays(1)
            }
        }

        val rowsByDay =
            ordered.groupBy { Instant.ofEpochSecond(it.epoch).atZone(zoneId).toLocalDate() }
        val allDays = sortedSetOf<LocalDate>().apply {
            addAll(dayAccumulators.keys)
            addAll(rowsByDay.keys)
        }
        val daily =
            allDays.map { day ->
                val acc = dayAccumulators[day]
                val rows = rowsByDay[day].orEmpty()
                val covered = acc?.coveredSeconds ?: 0L
                val consumed = acc?.consumed ?: 0.0
                DailyUsage(
                    day = day,
                    consumptionKwh = consumed,
                    rechargeKwh = acc?.recharged ?: 0.0,
                    endBalance = rows.lastOrNull()?.surplusCharge,
                    averagePowerKw = if (covered > 0L) consumed * 3_600.0 / covered else null,
                    intervals = acc?.intervals ?: 0,
                    samples = rows.size,
                    coveredSeconds = covered,
                )
            }

        val latest = ordered.last()
        val latestDate = Instant.ofEpochSecond(latest.epoch).atZone(zoneId).toLocalDate()
        val yesterdayDate = latestDate.minusDays(1)

        // EWMA rate over the last 14 days (half-life = 3.5 days) avoids partial-day dilution.
        val cutoff14d = latest.epoch - FORECAST_WINDOW_SECONDS
        val decayLambda = ln(2.0) / EWMA_HALF_LIFE_SECONDS
        var ewmaConsumed = 0.0
        var ewmaSeconds = 0.0
        for (interval in intervals) {
            if (interval.endEpoch <= cutoff14d) continue
            val elapsed = interval.endEpoch - interval.startEpoch
            if (elapsed <= 0L) continue
            val mid = interval.startEpoch + elapsed / 2L
            val ageSec = max(0L, latest.epoch - mid).toDouble()
            val weight = exp(-decayLambda * ageSec)
            ewmaConsumed += interval.consumptionKwh * weight
            ewmaSeconds += elapsed.toDouble() * weight
        }
        val recentActiveDaily = daily.takeLast(FORECAST_WINDOW_DAYS).filter { it.intervals > 0 }
        val averageDaily =
            if (ewmaSeconds > 0.0) {
                ewmaConsumed * 86_400.0 / ewmaSeconds
            } else if (recentActiveDaily.isNotEmpty()) {
                recentActiveDaily.sumOf { it.consumptionKwh } / recentActiveDaily.size
            } else {
                0.0
            }

        val last7Daily = daily.takeLast(7)
        val last7Active = last7Daily.filter { it.intervals > 0 }
        val last7Total = last7Active.sumOf { it.consumptionKwh }
        val last7Average = if (last7Active.isNotEmpty()) last7Total / last7Active.size else 0.0

        val extremaWindow = daily.takeLast(RECENT_EXTREMA_WINDOW_DAYS).filter { it.intervals > 0 }
        val peakDaily = extremaWindow.maxByOrNull { it.consumptionKwh }
        val minDaily = extremaWindow.minByOrNull { it.consumptionKwh }

        var totalConsumed = 0.0
        var totalElapsed = 0L
        var peakPower: Double? = null
        var dayConsumed = 0.0
        var dayElapsed = 0L
        var nightConsumed = 0.0
        var nightElapsed = 0L
        var rechargeCount = 0
        var totalRecharged = 0.0
        var lastRechargeIndex = -1

        for (index in intervals.indices) {
            val interval = intervals[index]
            val elapsed = interval.endEpoch - interval.startEpoch
            totalConsumed += interval.consumptionKwh
            totalElapsed += elapsed
            if (elapsed <= MAX_POWER_INTERVAL_SECONDS) {
                if (peakPower == null || interval.averagePowerKw > peakPower) {
                    peakPower = interval.averagePowerKw
                }
                val midEpoch = interval.startEpoch + elapsed / 2L
                val hour = Instant.ofEpochSecond(midEpoch).atZone(zoneId).hour
                if (hour in 6..21) {
                    dayConsumed += interval.consumptionKwh
                    dayElapsed += elapsed
                } else {
                    nightConsumed += interval.consumptionKwh
                    nightElapsed += elapsed
                }
            }
            if (interval.rechargeKwh > RECHARGE_EPSILON_KWH) {
                rechargeCount++
                totalRecharged += interval.rechargeKwh
                lastRechargeIndex = index
            }
        }

        val lastRecharge = intervals.getOrNull(lastRechargeIndex)
        val consumptionSinceRecharge =
            if (lastRechargeIndex >= 0) {
                var sum = 0.0
                for (i in (lastRechargeIndex + 1) until intervals.size) {
                    sum += intervals[i].consumptionKwh
                }
                sum
            } else {
                totalConsumed
            }

        val balance = currentBalance ?: latest.surplusCharge
        val estimatedDays =
            balance?.takeIf { it >= 0 && averageDaily > 0.01 }?.div(averageDaily)
        val projectedEmptyEpoch =
            estimatedDays?.let { latest.epoch + ceil(it * 86_400.0).toLong() }

        val todayEntry = daily.lastOrNull { it.day == latestDate }
        val yesterdayEntry = daily.lastOrNull { it.day == yesterdayDate && it.intervals > 0 }
        val latestPower =
            intervals.lastOrNull { it.endEpoch - it.startEpoch <= MAX_POWER_INTERVAL_SECONDS }
                ?.averagePowerKw ?: intervals.lastOrNull()?.averagePowerKw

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
            todayConsumptionKwh = todayEntry?.consumptionKwh ?: 0.0,
            yesterdayConsumptionKwh = yesterdayEntry?.consumptionKwh,
            last7DaysConsumptionKwh = last7Total,
            last7DaysAverageDailyKwh = last7Average,
            averageDailyKwh = averageDaily,
            latestPowerKw = latestPower,
            averagePowerKw = if (totalElapsed > 0L) totalConsumed * 3_600.0 / totalElapsed else null,
            peakPowerKw = peakPower,
            daytimePowerKw = if (dayElapsed > 0L) dayConsumed * 3_600.0 / dayElapsed else null,
            nighttimePowerKw =
                if (nightElapsed > 0L) nightConsumed * 3_600.0 / nightElapsed else null,
            peakDaily = peakDaily,
            minDaily = minDaily,
            rechargeCount = rechargeCount,
            totalRechargedKwh = totalRecharged,
            lastRechargeKwh = lastRecharge?.rechargeKwh,
            lastRechargeEpoch = lastRecharge?.endEpoch,
            daysSinceRecharge =
                lastRecharge?.let { max(0, ((latest.epoch - it.endEpoch) / 86_400L).toInt()) },
            consumptionSinceRechargeKwh = consumptionSinceRecharge,
            estimatedDaysRemaining = estimatedDays,
            projectedEmptyEpoch = projectedEmptyEpoch,
            sampleCount = ordered.size,
            firstEpoch = ordered.first().epoch,
            lastEpoch = latest.epoch,
        )
    }

    private fun isOrdered(readings: List<Reading>): Boolean {
        for (i in 1 until readings.size) {
            val prev = readings[i - 1]
            val curr = readings[i]
            if (prev.epoch > curr.epoch || (prev.epoch == curr.epoch && prev.id > curr.id)) {
                return false
            }
        }
        return true
    }

    private fun buildInterval(previous: Reading, current: Reading): UsageInterval? {
        val elapsed = current.epoch - previous.epoch
        if (elapsed < MIN_INTERVAL_SECONDS || elapsed > MAX_ENERGY_INTERVAL_SECONDS) return null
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
