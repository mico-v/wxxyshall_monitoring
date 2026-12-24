package com.micov.wxxyshall.domain

import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class ForecastModelMetrics(
    val modelId: String,
    val label: String,
    val checkpoints24h: Int,
    val mae24hKwh: Double,
    val rmse24hKwh: Double,
    val mape24hPercent: Double?,
    val bias24hKwh: Double,
    val checkpoints72h: Int,
    val mae72hDailyKwh: Double?,
    val latestPredictedDailyKwh: Double,
)

@Serializable
data class ForecastCheckpointRecord(
    val epoch: Long,
    val balanceKwh: Double?,
    val actualNext24hKwh: Double,
    val currentCalendar14dKwh: Double,
    val timeWeighted14dKwh: Double,
    val ewmaHalfLife3d5Kwh: Double,
    val diurnal7dKwh: Double,
)

@Serializable
data class DormForecastBacktest(
    val dormSlot: String,
    val pollIntervalMinutes: Int,
    val lowBalanceThresholdKwh: Double,
    val totalReadings: Int,
    val validIntervals: Int,
    val spanHours: Double,
    val recommendedModelId: String?,
    val models: List<ForecastModelMetrics>,
    val recentCheckpoints: List<ForecastCheckpointRecord>,
)

@Serializable
data class ForecastEvaluationReport(
    val generatedAtEpoch: Long,
    val dormCount: Int,
    val dorms: List<DormForecastBacktest>,
)

/**
 * Walk-forward backtester for dormitory electricity depletion forecasting.
 *
 * Evaluates the current calendar-day baseline against candidate predictors (time-weighted rate,
 * exponentially decayed rate, and daytime/nighttime diurnal profile) strictly out-of-sample using
 * historical intervals, without leaking future readings or sensitive room/account identifiers.
 */
object ForecastEvaluator {
    const val MODEL_CALENDAR_14D = "current_14d_calendar_mean"
    const val MODEL_TIME_WEIGHTED_14D = "time_weighted_14d_rate"
    const val MODEL_EWMA_3D5 = "ewma_half_life_3d5"
    const val MODEL_DIURNAL_7D = "diurnal_day_night_7d"

    private const val HORIZON_24H_SEC = 86_400L
    private const val HORIZON_72H_SEC = 3L * 86_400L
    private const val MIN_HISTORY_SEC = 18L * 3_600L
    private const val CHECKPOINT_STRIDE_SEC = 6L * 3_600L
    private const val MIN_COVERAGE_RATIO = 0.72
    private const val EWMA_HALF_LIFE_SEC = 3.5 * 86_400.0
    private val exportJson = Json { prettyPrint = true }

    fun anonymizedDormSlot(index: Int, targetKey: String): String {
        val hash6 =
            MessageDigest.getInstance("SHA-256")
                .digest(targetKey.toByteArray(Charsets.UTF_8))
                .take(3)
                .joinToString("") { "%02x".format(it) }
        return "dorm_${index + 1}_$hash6"
    }

    /** Computes candidate daily consumption rates (kWh/day) at the tail of [readings]. */
    fun predictCandidateRates(
        readings: List<Reading>,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Map<String, Double> {
        if (readings.size < 2) {
            return mapOf(
                MODEL_CALENDAR_14D to 0.0,
                MODEL_TIME_WEIGHTED_14D to 0.0,
                MODEL_EWMA_3D5 to 0.0,
                MODEL_DIURNAL_7D to 0.0,
            )
        }
        val summary = UsageAnalytics.summarize(readings, zoneId = zoneId)
        val intervals = summary.intervals
        val anchorEpoch = summary.lastEpoch ?: readings.last().epoch
        val legacyBaseline = legacyCalendar14dMean(intervals, zoneId)
        return computeRatesAt(legacyBaseline, intervals, anchorEpoch, zoneId)
    }

    fun evaluateDorm(
        dormSlot: String,
        target: Target,
        readings: List<Reading>,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): DormForecastBacktest {
        val ordered =
            readings.sortedWith(compareBy<Reading>({ it.epoch }, { it.id }))
        val fullSummary = UsageAnalytics.summarize(ordered, zoneId = zoneId)
        val allIntervals = fullSummary.intervals
        val firstEpoch = ordered.firstOrNull()?.epoch ?: 0L
        val lastEpoch = ordered.lastOrNull()?.epoch ?: 0L
        val spanHours =
            if (ordered.size >= 2 && lastEpoch > firstEpoch) {
                round3((lastEpoch - firstEpoch) / 3_600.0)
            } else {
                0.0
            }
        val latestRates =
            if (ordered.size >= 2) {
                computeRatesAt(
                    legacyCalendar14dMean(allIntervals, zoneId),
                    allIntervals,
                    lastEpoch,
                    zoneId,
                )
            } else {
                emptyMap()
            }

        val errors24h =
            linkedMapOf<String, MutableList<Pair<Double, Double>>>(
                MODEL_CALENDAR_14D to mutableListOf(),
                MODEL_TIME_WEIGHTED_14D to mutableListOf(),
                MODEL_EWMA_3D5 to mutableListOf(),
                MODEL_DIURNAL_7D to mutableListOf(),
            )
        val errors72h =
            linkedMapOf<String, MutableList<Pair<Double, Double>>>(
                MODEL_CALENDAR_14D to mutableListOf(),
                MODEL_TIME_WEIGHTED_14D to mutableListOf(),
                MODEL_EWMA_3D5 to mutableListOf(),
                MODEL_DIURNAL_7D to mutableListOf(),
            )
        val checkpointRecords = mutableListOf<ForecastCheckpointRecord>()

        if (ordered.size >= 4 && allIntervals.size >= 2) {
            var lastCheckpointEpoch = Long.MIN_VALUE / 2
            var intervalPrefixEnd = 0
            for (idx in 1 until ordered.size) {
                val checkpoint = ordered[idx]
                val t = checkpoint.epoch
                if (t - firstEpoch < MIN_HISTORY_SEC) continue
                if (t - lastCheckpointEpoch < CHECKPOINT_STRIDE_SEC) continue
                if (t + HORIZON_24H_SEC > lastEpoch) break

                val actual24h =
                    observedHorizonKwh(allIntervals, t, t + HORIZON_24H_SEC, HORIZON_24H_SEC)
                        ?: continue
                lastCheckpointEpoch = t

                while (
                    intervalPrefixEnd < allIntervals.size &&
                        allIntervals[intervalPrefixEnd].endEpoch <= t
                ) {
                    intervalPrefixEnd++
                }
                val historyIntervals = allIntervals.subList(0, intervalPrefixEnd)
                if (historyIntervals.isEmpty()) continue

                val baselineCalendar = legacyCalendar14dMean(historyIntervals, zoneId)
                val rates = computeRatesAt(baselineCalendar, historyIntervals, t, zoneId)

                rates.forEach { (modelId, predDaily) ->
                    errors24h[modelId]?.add(predDaily to actual24h)
                }

                if (t + HORIZON_72H_SEC <= lastEpoch) {
                    val actual72hTotal =
                        observedHorizonKwh(allIntervals, t, t + HORIZON_72H_SEC, HORIZON_72H_SEC)
                    if (actual72hTotal != null) {
                        val actual72hDaily = actual72hTotal / 3.0
                        rates.forEach { (modelId, predDaily) ->
                            errors72h[modelId]?.add(predDaily to actual72hDaily)
                        }
                    }
                }

                checkpointRecords +=
                    ForecastCheckpointRecord(
                        epoch = t,
                        balanceKwh = checkpoint.surplusCharge?.let(::round3),
                        actualNext24hKwh = round3(actual24h),
                        currentCalendar14dKwh = round3(rates[MODEL_CALENDAR_14D] ?: 0.0),
                        timeWeighted14dKwh = round3(rates[MODEL_TIME_WEIGHTED_14D] ?: 0.0),
                        ewmaHalfLife3d5Kwh = round3(rates[MODEL_EWMA_3D5] ?: 0.0),
                        diurnal7dKwh = round3(rates[MODEL_DIURNAL_7D] ?: 0.0),
                    )
            }
        }

        val labels =
            mapOf(
                MODEL_CALENDAR_14D to "旧版基线：14日简单日均",
                MODEL_TIME_WEIGHTED_14D to "候选模型A：14日有效时长加权",
                MODEL_EWMA_3D5 to "当前模型：指数衰减加权 (半衰期3.5天)",
                MODEL_DIURNAL_7D to "候选模型C：7日昼夜分时功率",
            )

        val modelMetrics =
            labels.map { (modelId, label) ->
                val pairs24 = errors24h[modelId].orEmpty()
                val pairs72 = errors72h[modelId].orEmpty()
                val n24 = pairs24.size
                val mae24 =
                    if (n24 > 0) pairs24.sumOf { abs(it.first - it.second) } / n24 else 0.0
                val rmse24 =
                    if (n24 > 0) {
                        sqrt(
                            pairs24.sumOf {
                                val d = it.first - it.second
                                d * d
                            } / n24
                        )
                    } else {
                        0.0
                    }
                val bias24 =
                    if (n24 > 0) pairs24.sumOf { it.first - it.second } / n24 else 0.0
                val nonZeroActual = pairs24.filter { it.second >= 0.25 }
                val mape24 =
                    if (nonZeroActual.isNotEmpty()) {
                        round3(
                            nonZeroActual.sumOf { abs(it.first - it.second) / it.second } *
                                100.0 /
                                nonZeroActual.size
                        )
                    } else {
                        null
                    }
                val mae72 =
                    if (pairs72.isNotEmpty()) {
                        round3(pairs72.sumOf { abs(it.first - it.second) } / pairs72.size)
                    } else {
                        null
                    }
                ForecastModelMetrics(
                    modelId = modelId,
                    label = label,
                    checkpoints24h = n24,
                    mae24hKwh = round3(mae24),
                    rmse24hKwh = round3(rmse24),
                    mape24hPercent = mape24,
                    bias24hKwh = round3(bias24),
                    checkpoints72h = pairs72.size,
                    mae72hDailyKwh = mae72,
                    latestPredictedDailyKwh = round3(latestRates[modelId] ?: 0.0),
                )
            }

        val bestModel =
            modelMetrics
                .filter { it.checkpoints24h > 0 }
                .minByOrNull { it.mae24hKwh }
                ?.modelId

        return DormForecastBacktest(
            dormSlot = dormSlot,
            pollIntervalMinutes = target.pollIntervalMinutes,
            lowBalanceThresholdKwh = target.lowBalanceThreshold,
            totalReadings = ordered.size,
            validIntervals = allIntervals.size,
            spanHours = spanHours,
            recommendedModelId = bestModel,
            models = modelMetrics,
            recentCheckpoints = checkpointRecords.takeLast(40),
        )
    }

    fun buildExportArtifacts(
        targetsWithReadings: List<Pair<Target, List<Reading>>>,
        nowEpochSec: Long = System.currentTimeMillis() / 1_000L,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Map<String, ByteArray> {
        val dormBacktests = mutableListOf<DormForecastBacktest>()
        val csvBuilder = StringBuilder("dorm_slot,epoch,surplus_kwh,total_usage_kwh\n")

        targetsWithReadings.forEachIndexed { index, (target, readings) ->
            val slot = anonymizedDormSlot(index, target.key)
            val ordered = readings.sortedWith(compareBy<Reading>({ it.epoch }, { it.id }))
            dormBacktests += evaluateDorm(slot, target, ordered, zoneId)
            for (reading in ordered.takeLast(5_000)) {
                val surplus =
                    reading.surplusCharge?.let { String.format(Locale.US, "%.3f", it) }.orEmpty()
                val total =
                    reading.totalUsage?.let { String.format(Locale.US, "%.3f", it) }.orEmpty()
                csvBuilder
                    .append(slot)
                    .append(',')
                    .append(reading.epoch)
                    .append(',')
                    .append(surplus)
                    .append(',')
                    .append(total)
                    .append('\n')
            }
        }

        val report =
            ForecastEvaluationReport(
                generatedAtEpoch = nowEpochSec,
                dormCount = dormBacktests.size,
                dorms = dormBacktests,
            )
        val jsonBytes =
            exportJson
                .encodeToString(ForecastEvaluationReport.serializer(), report)
                .toByteArray(Charsets.UTF_8)
        val csvBytes = csvBuilder.toString().toByteArray(Charsets.UTF_8)
        return mapOf(
            "forecast_evaluation.json" to jsonBytes,
            "readings_dataset.csv" to csvBytes,
        )
    }

    private fun computeRatesAt(
        calendar14dMean: Double,
        intervals: List<UsageInterval>,
        anchorEpoch: Long,
        zoneId: ZoneId,
    ): Map<String, Double> {
        val cutoff14d = anchorEpoch - 14L * 86_400L
        val cutoff7d = anchorEpoch - 7L * 86_400L
        var consumed14d = 0.0
        var elapsed14d = 0L

        var ewmaWeightedConsumed = 0.0
        var ewmaWeightedSeconds = 0.0
        val decayLambda = kotlin.math.ln(2.0) / EWMA_HALF_LIFE_SEC

        var dayConsumed7d = 0.0
        var dayElapsed7d = 0L
        var nightConsumed7d = 0.0
        var nightElapsed7d = 0L

        for (interval in intervals) {
            if (interval.endEpoch <= cutoff14d) continue
            val duration = interval.endEpoch - interval.startEpoch
            if (duration <= 0L) continue
            consumed14d += interval.consumptionKwh
            elapsed14d += duration

            val mid = interval.startEpoch + duration / 2L
            val ageSec = max(0L, anchorEpoch - mid).toDouble()
            val weight = exp(-decayLambda * ageSec)
            ewmaWeightedConsumed += interval.consumptionKwh * weight
            ewmaWeightedSeconds += duration.toDouble() * weight

            if (interval.endEpoch > cutoff7d) {
                val hour = Instant.ofEpochSecond(mid).atZone(zoneId).hour
                if (hour in 6..21) {
                    dayConsumed7d += interval.consumptionKwh
                    dayElapsed7d += duration
                } else {
                    nightConsumed7d += interval.consumptionKwh
                    nightElapsed7d += duration
                }
            }
        }

        val timeWeighted14d =
            if (elapsed14d > 0L) consumed14d * 86_400.0 / elapsed14d else calendar14dMean
        val ewmaDaily =
            if (ewmaWeightedSeconds > 0.0) {
                ewmaWeightedConsumed * 86_400.0 / ewmaWeightedSeconds
            } else {
                timeWeighted14d
            }
        val diurnalDaily =
            if (dayElapsed7d >= 3_600L && nightElapsed7d >= 1_800L) {
                val dayKw = dayConsumed7d * 3_600.0 / dayElapsed7d
                val nightKw = nightConsumed7d * 3_600.0 / nightElapsed7d
                dayKw * 16.0 + nightKw * 8.0
            } else {
                ewmaDaily
            }

        return mapOf(
            MODEL_CALENDAR_14D to calendar14dMean,
            MODEL_TIME_WEIGHTED_14D to timeWeighted14d,
            MODEL_EWMA_3D5 to ewmaDaily,
            MODEL_DIURNAL_7D to diurnalDaily,
        )
    }

    /**
     * Integrates true consumption across [windowStart, windowEnd], prorating boundary intervals and
     * returning null if less than [MIN_COVERAGE_RATIO] of the horizon is covered by valid readings.
     */
    private fun observedHorizonKwh(
        intervals: List<UsageInterval>,
        windowStart: Long,
        windowEnd: Long,
        horizonSeconds: Long,
    ): Double? {
        var coveredSeconds = 0L
        var consumedKwh = 0.0
        for (interval in intervals) {
            if (interval.endEpoch <= windowStart) continue
            if (interval.startEpoch >= windowEnd) break
            val overlapStart = max(windowStart, interval.startEpoch)
            val overlapEnd = min(windowEnd, interval.endEpoch)
            val overlap = overlapEnd - overlapStart
            val span = interval.endEpoch - interval.startEpoch
            if (overlap > 0L && span > 0L) {
                coveredSeconds += overlap
                consumedKwh += interval.consumptionKwh * (overlap.toDouble() / span.toDouble())
            }
        }
        if (coveredSeconds < (horizonSeconds * MIN_COVERAGE_RATIO).toLong()) return null
        return consumedKwh * (horizonSeconds.toDouble() / coveredSeconds.toDouble())
    }

    private fun legacyCalendar14dMean(
        intervals: List<UsageInterval>,
        zoneId: ZoneId,
    ): Double {
        val byDay = HashMap<java.time.LocalDate, Double>()
        for (interval in intervals) {
            val elapsed = interval.endEpoch - interval.startEpoch
            if (elapsed > UsageAnalytics.MAX_POWER_INTERVAL_SECONDS) continue
            val day = Instant.ofEpochSecond(interval.endEpoch).atZone(zoneId).toLocalDate()
            byDay[day] = (byDay[day] ?: 0.0) + interval.consumptionKwh
        }
        if (byDay.isEmpty()) return 0.0
        val recent = byDay.toSortedMap().entries.toList().takeLast(14)
        return recent.sumOf { it.value } / recent.size
    }

    private fun round3(value: Double): Double =
        if (!value.isFinite()) 0.0 else kotlin.math.round(value * 1_000.0) / 1_000.0
}
