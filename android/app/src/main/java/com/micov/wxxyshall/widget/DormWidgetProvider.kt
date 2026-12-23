package com.micov.wxxyshall.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import com.micov.wxxyshall.MainActivity
import com.micov.wxxyshall.R
import com.micov.wxxyshall.WxxyshallApp
import com.micov.wxxyshall.domain.Reading
import com.micov.wxxyshall.domain.Target
import com.micov.wxxyshall.domain.UsageAnalytics
import com.micov.wxxyshall.ui.components.formatBalance
import com.micov.wxxyshall.ui.components.formatDateTime
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Pure-local home screen AppWidget backed by Room readings and WorkManager collection.
 *
 * Never schedules exact wakeup alarms or makes ad-hoc school requests on its own: passive updates
 * render directly from the local SQLite database, and tapping `↻` delegates to
 * `CollectionScheduler.collectNow()`, which respects the shared [com.micov.wxxyshall.data.remote.RequestPacer].
 */
class DormWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val pending = goAsync()
        val appContext = context.applicationContext
        widgetScope.launch {
            try {
                DormWidgetUpdater.refreshFromLocal(appContext, appWidgetIds)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val appContext = context.applicationContext
        for (id in appWidgetIds) {
            DormWidgetAppearance.forgetWidget(appContext, id)
        }
        super.onDeleted(context, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_REFRESH) {
            super.onReceive(context, intent)
            return
        }
        val appContext = context.applicationContext
        val ids = DormWidgetUpdater.activeWidgetIds(appContext)
        if (ids.isEmpty()) return

        DormWidgetUpdater.markSyncing(appContext, ids)
        val app = appContext as? WxxyshallApp ?: return
        app.container.scheduler.collectNow(force = true)

        val pending = goAsync()
        widgetScope.launch {
            try {
                DormWidgetUpdater.refreshFromLocal(appContext, ids)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_REFRESH = "com.micov.wxxyshall.widget.ACTION_REFRESH"
        const val PREFS_NAME = "dorm_widget_prefs"
        const val PREF_TARGET_KEY_PREFIX = "target_key_"
        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

object DormWidgetUpdater {
    fun activeWidgetIds(context: Context): IntArray {
        val appContext = context.applicationContext
        return AppWidgetManager.getInstance(appContext)
            .getAppWidgetIds(ComponentName(appContext, DormWidgetProvider::class.java))
    }

    fun boundTargetKey(context: Context, widgetId: Int): String =
        context
            .getSharedPreferences(DormWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(DormWidgetProvider.PREF_TARGET_KEY_PREFIX + widgetId, "")
            .orEmpty()
            .trim()

    fun bindTargetKey(context: Context, widgetId: Int, targetKey: String) {
        context
            .getSharedPreferences(DormWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(DormWidgetProvider.PREF_TARGET_KEY_PREFIX + widgetId, targetKey)
            .apply()
    }

    fun markSyncing(context: Context, widgetIds: IntArray = activeWidgetIds(context)) {
        val manager = AppWidgetManager.getInstance(context)
        for (id in widgetIds) {
            val patch = RemoteViews(context.packageName, R.layout.widget_dorm_balance)
            patch.setTextViewText(R.id.widget_status, "同步中")
            DormWidgetAppearance.setStatus(
                context,
                patch,
                id,
                DormWidgetAppearance.LOADING,
                updateValueColor = false,
            )
            manager.partiallyUpdateAppWidget(id, patch)
        }
    }

    fun enqueueLocalRefresh(context: Context) {
        val appContext = context.applicationContext
        if (activeWidgetIds(appContext).isEmpty()) return
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            refreshAllFromLocal(appContext)
        }
    }

    suspend fun refreshAllFromLocal(context: Context) {
        val ids = activeWidgetIds(context)
        if (ids.isEmpty()) return
        refreshFromLocal(context.applicationContext, ids)
    }

    suspend fun refreshFromLocal(context: Context, widgetIds: IntArray) {
        if (widgetIds.isEmpty()) return
        val app = context.applicationContext as? WxxyshallApp ?: return
        val container = app.container
        val manager = AppWidgetManager.getInstance(app)
        val targets = container.targetRepository.all()
        val targetsByKey = targets.associateBy { it.key }
        val readingsCache = mutableMapOf<String, Pair<Reading?, Double?>>()

        val globalAppearance = com.micov.wxxyshall.data.AppSettingsStore.readAppearance(app)
        for (widgetId in widgetIds) {
            val preferredKey = boundTargetKey(app, widgetId)
            val target = targetsByKey[preferredKey] ?: targets.firstOrNull()
            if (target == null) {
                DormWidgetAppearance.setDormColorOverride(app, widgetId, null)
                val views = buildEmptyViews(app, widgetId, globalAppearance)
                manager.updateAppWidget(widgetId, views)
                continue
            }
            DormWidgetAppearance.setDormColorOverride(app, widgetId, target.colorHex)
            val (latest, daysLeft) =
                readingsCache.getOrPut(target.key) {
                    val latestReading = container.readingRepository.latest(target.key)
                    val recent =
                        runCatching { container.readingRepository.chart(target.key, 7).first() }
                            .getOrDefault(emptyList())
                    val summary = UsageAnalytics.summarize(recent, latestReading?.surplusCharge)
                    latestReading to summary.estimatedDaysRemaining
                }
            val effectiveAppearance =
                DormWidgetAppearance.resolveWidgetAppearance(
                    app,
                    widgetId,
                    globalAppearance,
                    target.colorHex,
                )
            val views =
                buildRoomViews(
                    context = app,
                    widgetId = widgetId,
                    target = target,
                    latest = latest,
                    estimatedDaysLeft = daysLeft,
                    appearance = effectiveAppearance,
                )
            manager.updateAppWidget(widgetId, views)
        }
    }

    internal fun buildEmptyViews(
        context: Context,
        widgetId: Int,
        appearance: com.micov.wxxyshall.domain.ThemeAppearance =
            com.micov.wxxyshall.data.AppSettingsStore.readAppearance(context),
    ): RemoteViews {
        val views = baseViews(context, appearance)
        views.setTextViewText(R.id.widget_title, context.getString(R.string.app_name))
        views.setTextViewText(R.id.widget_location, "点击添加监控宿舍")
        views.setTextViewText(R.id.widget_remaining, "—")
        views.setViewVisibility(R.id.widget_unit, View.GONE)
        views.setTextViewText(R.id.widget_status, "未配置")
        views.setTextViewText(R.id.widget_updated, "在应用内添加宿舍后自动同步")
        DormWidgetAppearance.setStatus(
            context,
            views,
            widgetId,
            DormWidgetAppearance.WARNING,
            appearance = appearance,
        )
        views.setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent(context, widgetId, null))
        return views
    }

    internal fun buildRoomViews(
        context: Context,
        widgetId: Int,
        target: Target,
        latest: Reading?,
        estimatedDaysLeft: Double?,
        nowEpochSec: Long = System.currentTimeMillis() / 1_000L,
        appearance: com.micov.wxxyshall.domain.ThemeAppearance =
            com.micov.wxxyshall.data.AppSettingsStore.readAppearance(context),
    ): RemoteViews {
        val views = baseViews(context, appearance)
        val balance = latest?.surplusCharge
        val staleThresholdSec = maxOf(target.pollIntervalMinutes * 60L * 3L, 3_600L)
        val isStale = latest != null && (nowEpochSec - latest.epoch) > staleThresholdSec

        val (statusLabel, role) =
            when {
                latest == null || balance == null -> "待采集" to DormWidgetAppearance.LOADING
                balance <= target.lowBalanceThreshold -> "余额偏低" to DormWidgetAppearance.ERROR
                isStale -> "待更新" to DormWidgetAppearance.WARNING
                else -> "正常" to DormWidgetAppearance.NORMAL
            }

        val footerText =
            when {
                latest == null -> "点击右侧刷新立即采集"
                estimatedDaysLeft != null && estimatedDaysLeft.isFinite() && estimatedDaysLeft >= 0.5 ->
                    String.format(
                        Locale.US,
                        "约剩 %d 天 · %s",
                        estimatedDaysLeft.roundToInt(),
                        formatDateTime(latest.epoch),
                    )
                else -> "更新于 ${formatDateTime(latest.epoch)}"
            }

        views.setTextViewText(R.id.widget_title, target.label.ifBlank { target.room })
        views.setTextViewText(
            R.id.widget_location,
            "${target.campus} · ${target.building} ${target.room}",
        )
        views.setTextViewText(R.id.widget_remaining, formatBalance(balance))
        views.setViewVisibility(R.id.widget_unit, View.VISIBLE)
        views.setTextViewText(R.id.widget_status, statusLabel)
        views.setTextViewText(R.id.widget_updated, footerText)
        DormWidgetAppearance.setStatus(context, views, widgetId, role, appearance = appearance)
        views.setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent(context, widgetId, target))
        return views
    }

    private fun baseViews(
        context: Context,
        appearance: com.micov.wxxyshall.domain.ThemeAppearance =
            com.micov.wxxyshall.data.AppSettingsStore.readAppearance(context),
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_dorm_balance)
        DormWidgetAppearance.applyBase(context, views, appearance = appearance)
        val refreshIntent =
            Intent(context, DormWidgetProvider::class.java).setAction(DormWidgetProvider.ACTION_REFRESH)
        val refreshPending =
            PendingIntent.getBroadcast(
                context,
                41_000,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        views.setOnClickPendingIntent(R.id.widget_refresh, refreshPending)
        return views
    }

    private fun openAppPendingIntent(
        context: Context,
        widgetId: Int,
        target: Target?,
    ): PendingIntent {
        val intent =
            if (target != null) {
                val deepLink =
                    Uri.Builder()
                        .scheme("wxxyshall")
                        .authority("room")
                        .appendQueryParameter("campus", target.campus)
                        .appendQueryParameter("building", target.building)
                        .appendQueryParameter("room", target.room)
                        .build()
                Intent(Intent.ACTION_VIEW, deepLink, context, MainActivity::class.java)
            } else {
                Intent(context, MainActivity::class.java)
            }
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(
            context,
            30_000 + widgetId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
