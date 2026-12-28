package com.micov.wxxyshall.collector

import androidx.room.withTransaction
import com.micov.wxxyshall.data.AuthAlertStore
import com.micov.wxxyshall.data.ReadingRepository
import com.micov.wxxyshall.data.TargetRepository
import com.micov.wxxyshall.data.local.AppDatabase
import com.micov.wxxyshall.data.local.NotificationStateDao
import com.micov.wxxyshall.data.local.NotificationStateEntity
import com.micov.wxxyshall.data.local.toDomain
import com.micov.wxxyshall.data.remote.ChargeApi
import com.micov.wxxyshall.domain.SchoolErrorKind
import com.micov.wxxyshall.domain.SchoolException
import com.micov.wxxyshall.domain.SchoolSession
import com.micov.wxxyshall.notifications.NotificationCoordinator
import com.micov.wxxyshall.notifications.NotificationEvaluator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex

data class CollectionResult(
    val success: Int,
    val failed: Int,
    val errors: List<String>,
    val authExpired: Boolean = false,
    val busy: Boolean = false,
)

internal fun CollectionResult.hasChangesToPublish(): Boolean =
    !busy && (success > 0 || failed > 0 || authExpired)

class Collector(
    private val database: AppDatabase,
    private val targetRepository: TargetRepository,
    private val readingRepository: ReadingRepository,
    private val notificationDao: NotificationStateDao,
    private val loadSession: suspend () -> SchoolSession?,
    private val invalidateSession: suspend (String) -> Unit,
    private val chargeClientFactory: (SchoolSession) -> ChargeApi,
    private val notifications: NotificationCoordinator,
    private val authAlertStore: AuthAlertStore,
    private val evaluator: NotificationEvaluator = NotificationEvaluator(),
) {
    private val mutex = Mutex()

    suspend fun collectDue(now: Long = System.currentTimeMillis()): CollectionResult {
        if (!mutex.tryLock()) {
            return CollectionResult(0, 0, listOf("已有采集任务正在运行"), busy = true)
        }
        try {
            val targets = targetRepository.due(now)
            if (targets.isEmpty()) return CollectionResult(0, 0, emptyList())
            return collect(targets, now)
        } finally {
            mutex.unlock()
        }
    }

    suspend fun collectAll(now: Long = System.currentTimeMillis()): CollectionResult {
        if (!mutex.tryLock()) {
            return CollectionResult(0, 0, listOf("已有采集任务正在运行"), busy = true)
        }
        try {
            return collect(targetRepository.all(), now)
        } finally {
            mutex.unlock()
        }
    }

    private suspend fun collect(
        targets: List<com.micov.wxxyshall.domain.Target>,
        now: Long,
    ): CollectionResult {
        if (targets.isEmpty()) return CollectionResult(0, 0, emptyList())
        val session = loadSession()
        if (session == null || session.isExpired()) {
            if (session != null) {
                invalidateSession(session.accessToken)
                notifyExpiredOnce()
            }
            return CollectionResult(
                success = 0,
                failed = targets.size,
                errors = listOf("学校登录已失效，请重新登录"),
                authExpired = true,
            )
        }
        val charge = chargeClientFactory(session)
        var success = 0
        var failed = 0
        val errors = mutableListOf<String>()
        var authExpired = false
        for (target in targets) {
            try {
                val snapshot =
                    charge.queryRoomSnapshot(
                        target.campus,
                        target.building,
                        target.room,
                        target.feeItemId,
                    )
                if (loadSession()?.accessToken != session.accessToken) {
                    return CollectionResult(
                        success,
                        failed,
                        errors + "会话已变化，本轮采集停止",
                        authExpired = true,
                    )
                }
                database.withTransaction {
                    // A target deleted while the network request ran must not be resurrected.
                    val currentTarget = database.targetDao().get(target.key)?.toDomain()
                    if (currentTarget != null) {
                        val previous = readingRepository.latest(target.key)
                        readingRepository.insert(currentTarget, snapshot.reading)
                        val state =
                            notificationDao.get(target.key) ?: NotificationStateEntity(target.key)
                        val balance = snapshot.reading.surplusCharge
                        if (
                            balance != null &&
                                balance > currentTarget.lowBalanceThreshold &&
                                state.wasLow
                        ) {
                            notificationDao.upsert(state.copy(wasLow = false))
                        }
                        evaluator.evaluate(currentTarget, snapshot.reading, previous, state)?.let {
                            decision ->
                            if (
                                notifications.notifyReading(
                                    currentTarget,
                                    snapshot.reading,
                                    decision.kind,
                                )
                            ) {
                                notificationDao.upsert(decision.nextState)
                            }
                        }
                        targetRepository.updateNextDue(
                            target.key,
                            now + currentTarget.pollIntervalMinutes * 60_000L,
                        )
                    }
                }
                if (
                    com.micov.wxxyshall.diagnostics.Diagnostics.enabled.value &&
                        com.micov.wxxyshall.diagnostics.Diagnostics.dataRecordingEnabled.value
                ) {
                    runCatching {
                        val recent =
                            database
                                .readingDao()
                                .exportRows(target.key, (now / 1_000L) - 14L * 86_400L)
                                .map { it.toDomain() }
                        val summary =
                            com.micov.wxxyshall.domain.UsageAnalytics.summarize(
                                recent,
                                snapshot.reading.surplusCharge,
                            )
                        val candidateRates =
                            com.micov.wxxyshall.domain.ForecastEvaluator.predictCandidateRates(recent)
                        val slotIndex = targets.indexOfFirst { it.key == target.key }.coerceAtLeast(0)
                        val slot =
                            com.micov.wxxyshall.domain.ForecastEvaluator.anonymizedDormSlot(
                                slotIndex,
                                target.key,
                            )
                        com.micov.wxxyshall.diagnostics.Diagnostics.dataEvent(
                            "forecast.reading_recorded",
                            mapOf(
                                "dorm_slot" to slot,
                                "surplus_kwh" to snapshot.reading.surplusCharge,
                                "total_usage_kwh" to snapshot.reading.totalUsage,
                                "pred_daily_kwh" to summary.averageDailyKwh,
                                "time_weighted_daily_kwh" to
                                    candidateRates[
                                        com.micov.wxxyshall.domain.ForecastEvaluator
                                            .MODEL_TIME_WEIGHTED_14D
                                    ],
                                "ewma_daily_kwh" to
                                    candidateRates[
                                        com.micov.wxxyshall.domain.ForecastEvaluator.MODEL_EWMA_3D5
                                    ],
                                "diurnal_daily_kwh" to
                                    candidateRates[
                                        com.micov.wxxyshall.domain.ForecastEvaluator.MODEL_DIURNAL_7D
                                    ],
                                "est_days_remaining" to summary.estimatedDaysRemaining,
                                "latest_power_kw" to summary.latestPowerKw,
                                "day_power_kw" to summary.daytimePowerKw,
                                "night_power_kw" to summary.nighttimePowerKw,
                                "threshold_kwh" to target.lowBalanceThreshold,
                                "poll_minutes" to target.pollIntervalMinutes,
                            ),
                        )
                    }
                }
                success++
            } catch (error: CancellationException) {
                throw error
            } catch (error: SchoolException) {
                com.micov.wxxyshall.diagnostics.Diagnostics.event(
                    "collection.target_failed",
                    com.micov.wxxyshall.diagnostics.diagnosticErrorFields(error) +
                        ("error_kind" to error.kind.name),
                )
                failed++
                errors += "${target.label}: ${error.message}"
                targetRepository.updateNextDue(target.key, now)
                if (error.kind == SchoolErrorKind.AUTH) {
                    invalidateSession(session.accessToken)
                    authExpired = true
                    notifyExpiredOnce()
                    break
                }
            } catch (error: Exception) {
                com.micov.wxxyshall.diagnostics.Diagnostics.event(
                    "collection.target_failed",
                    com.micov.wxxyshall.diagnostics.diagnosticErrorFields(error),
                )
                failed++
                errors += "${target.label}: ${error.message.orEmpty()}"
                targetRepository.updateNextDue(target.key, now)
            }
        }
        if (!authExpired) authAlertStore.reset()
        return CollectionResult(success, failed, errors, authExpired)
    }

    private fun notifyExpiredOnce() {
        if (authAlertStore.shouldNotifyExpired()) {
            if (notifications.notifyAuthExpired()) authAlertStore.markExpiredNotified()
        }
    }
}
