package com.micov.wxxyshall

import android.app.Application
import com.micov.wxxyshall.data.local.toDomain
import com.micov.wxxyshall.notifications.NotificationCoordinator

class WxxyshallApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        com.micov.wxxyshall.diagnostics.Diagnostics.initialize(this)
        com.micov.wxxyshall.diagnostics.Diagnostics.registerDataExporter {
            val targets = container.targetRepository.all()
            val cutoffEpoch = (System.currentTimeMillis() / 1_000L) - 90L * 86_400L
            val pairs =
                targets.map { target ->
                    val rows =
                        container.database
                            .readingDao()
                            .exportRows(target.key, cutoffEpoch)
                            .map { it.toDomain() }
                    target to rows
                }
            com.micov.wxxyshall.domain.ForecastEvaluator.buildExportArtifacts(pairs)
        }
        NotificationCoordinator(this).createChannels()
        // Periodic work is registered after login and persisted by WorkManager across restarts.
    }
}
