package com.micov.wxxyshall.diagnostics

import android.os.Build
import android.os.Handler
import android.view.FrameMetrics
import android.view.Window

/** Approximate frame health, not a substitute for a release Macrobenchmark or Perfetto trace. */
internal class FrameMonitor(private val window: Window, handler: Handler) {
    private val lock = Any()
    private val histogram = LongArray(10)
    private val boundsMs = longArrayOf(8, 16, 24, 32, 48, 64, 128, 256, 700, Long.MAX_VALUE)
    private var count = 0L
    private var overBudget = 0L
    private var frozen = 0L
    private var totalNanos = 0L
    private var maxNanos = 0L
    private var callbacksDropped = 0L
    private val budgetNanos =
        (1_000_000_000.0 / (window.decorView.display?.refreshRate ?: 60f).coerceAtLeast(30f))
            .toLong()
    private val listener =
        Window.OnFrameMetricsAvailableListener { _, metrics, dropped ->
            val total = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
            if (total >= 0)
                synchronized(lock) {
                    val deadline =
                        if (Build.VERSION.SDK_INT >= 31)
                            metrics.getMetric(FrameMetrics.DEADLINE).takeIf { it > 0 }
                        else null
                    count++
                    totalNanos += total
                    maxNanos = maxOf(maxNanos, total)
                    if (total > (deadline ?: budgetNanos)) overBudget++
                    if (total > 700_000_000) frozen++
                    callbacksDropped += dropped
                    val ms = total / 1_000_000.0
                    histogram[boundsMs.indexOfFirst { ms <= it }]++
                }
        }

    init {
        window.addOnFrameMetricsAvailableListener(listener, handler)
    }

    fun snapshot(): Map<String, Any?> =
        synchronized(lock) { buildSnapshotLocked() }

    fun snapshotAndReset(): Map<String, Any?> =
        synchronized(lock) {
            val snap = buildSnapshotLocked()
            count = 0L
            overBudget = 0L
            frozen = 0L
            totalNanos = 0L
            maxNanos = 0L
            callbacksDropped = 0L
            histogram.fill(0L)
            snap
        }

    private fun buildSnapshotLocked(): Map<String, Any?> {
        var accumulated = 0L
        val p95Index =
            histogram.indices.firstOrNull {
                accumulated += histogram[it]
                accumulated >= kotlin.math.ceil(count * 0.95).toLong().coerceAtLeast(1)
            }
        return mapOf(
            "frames" to count,
            "over_budget_frames" to overBudget,
            "frozen_frames" to frozen,
            "max_frame_ms" to maxNanos / 1_000_000.0,
            "mean_frame_ms" to if (count == 0L) 0.0 else totalNanos / count / 1_000_000.0,
            "p95_frame_ms_upper_bound" to
                p95Index?.let { boundsMs[it].takeUnless { n -> n == Long.MAX_VALUE } },
            "frame_callbacks_dropped" to callbacksDropped,
            "frame_budget_ms" to budgetNanos / 1_000_000.0,
        )
    }

    fun close() {
        window.removeOnFrameMetricsAvailableListener(listener)
    }
}
