package com.micov.wxxyshall.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.micov.wxxyshall.WxxyshallApp
import com.micov.wxxyshall.collector.hasChangesToPublish

class CollectionWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result =
        com.micov.wxxyshall.diagnostics.Diagnostics.trace("collection.worker") {
            com.micov.wxxyshall.diagnostics.Diagnostics.event(
                "collection.started",
                mapOf(
                    "attempt" to runAttemptCount,
                    "force" to inputData.getBoolean(KEY_FORCE, false),
                ),
            )
            val app = applicationContext as WxxyshallApp
            val result =
                if (runAttemptCount == 0 && inputData.getBoolean(KEY_FORCE, false)) {
                    app.container.collector.collectAll()
                } else {
                    app.container.collector.collectDue()
                }
            if (result.hasChangesToPublish()) {
                app.container.collectionStatus.record(result)
                com.micov.wxxyshall.widget.DormWidgetUpdater.refreshAllFromLocal(applicationContext)
            }
            // Do not cancel periodic work here: a concurrent login may have scheduled new work.
            // With no session the collector performs no school requests; explicit logout cancels
            // it.
            com.micov.wxxyshall.diagnostics.Diagnostics.event(
                "collection.finished",
                mapOf(
                    "success" to result.success,
                    "failed" to result.failed,
                    "busy" to result.busy,
                    "auth_expired" to result.authExpired,
                    "attempt" to runAttemptCount,
                ),
            )
            when {
                result.busy -> Result.retry()
                result.authExpired -> Result.success()
                result.failed > 0 && runAttemptCount < 3 -> Result.retry()
                result.failed > 0 -> Result.failure()
                else -> Result.success()
            }
        }

    companion object {
        const val KEY_FORCE = "force"
    }
}
