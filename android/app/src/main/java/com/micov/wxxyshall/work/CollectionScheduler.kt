package com.micov.wxxyshall.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.micov.wxxyshall.domain.DEFAULT_POLL_INTERVAL_MINUTES
import com.micov.wxxyshall.domain.MIN_POLL_INTERVAL_MINUTES
import com.micov.wxxyshall.domain.Target
import java.util.concurrent.TimeUnit

internal fun hasDueTargets(targets: List<Target>, now: Long): Boolean =
    targets.any { it.nextDueAt <= now }

class CollectionScheduler(private val context: Context) {
    private val workManager = WorkManager.getInstance(context)
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val constraints =
        Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun schedule(intervalMinutes: Int = DEFAULT_POLL_INTERVAL_MINUTES) {
        val coerced = intervalMinutes.coerceIn(MIN_POLL_INTERVAL_MINUTES, MAX_POLL_INTERVAL_MINUTES)
        val previous = prefs.getInt(KEY_INTERVAL_MINUTES, -1)
        val policy =
            if (previous == coerced) ExistingPeriodicWorkPolicy.KEEP
            else ExistingPeriodicWorkPolicy.UPDATE
        val request =
            PeriodicWorkRequestBuilder<CollectionWorker>(coerced.toLong(), TimeUnit.MINUTES)
                .setConstraints(constraints)
                .addTag(TAG_PERIODIC)
                .build()
        workManager.enqueueUniquePeriodicWork(PERIODIC_NAME, policy, request)
        if (previous != coerced) {
            prefs.edit().putInt(KEY_INTERVAL_MINUTES, coerced).apply()
        }
    }

    val manualWork = workManager.getWorkInfosForUniqueWorkFlow(MANUAL_NAME)

    fun cancelPeriodic() {
        prefs.edit().remove(KEY_INTERVAL_MINUTES).apply()
        workManager.cancelUniqueWork(PERIODIC_NAME)
    }

    fun cancelAll() {
        cancelPeriodic()
        cancelManual()
    }

    fun cancelManual() = workManager.cancelUniqueWork(MANUAL_NAME)

    fun collectNow(force: Boolean = true) {
        val request =
            OneTimeWorkRequestBuilder<CollectionWorker>()
                .setConstraints(constraints)
                .setInputData(workDataOf(CollectionWorker.KEY_FORCE to force))
                .addTag(TAG_MANUAL)
                .build()
        workManager.enqueueUniqueWork(MANUAL_NAME, ExistingWorkPolicy.KEEP, request)
    }

    private companion object {
        const val PREFS_NAME = "collection-scheduler"
        const val KEY_INTERVAL_MINUTES = "interval_minutes"
        const val MAX_POLL_INTERVAL_MINUTES = 10_080
        const val PERIODIC_NAME = "wxxyshall-periodic-collection"
        const val MANUAL_NAME = "wxxyshall-manual-collection"
        const val TAG_PERIODIC = "periodic-collection"
        const val TAG_MANUAL = "manual-collection"
    }
}
