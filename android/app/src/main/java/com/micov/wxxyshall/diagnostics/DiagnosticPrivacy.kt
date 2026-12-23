package com.micov.wxxyshall.diagnostics

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Deliberate allowlist: never accept free-form request/response/error messages into reports.
private val allowedFields =
    setOf(
        "screen",
        "operation",
        "method",
        "path",
        "status",
        "duration_ms",
        "outcome",
        "error_type",
        "error_kind",
        "stack",
        "attempt",
        "force",
        "success",
        "failed",
        "busy",
        "auth_expired",
        "stage",
        "rows",
        "bytes",
        "heap_used_bytes",
        "heap_max_bytes",
        "native_heap_bytes",
        "pss_kb",
        "cpu_percent",
        "battery_percent",
        "charging",
        "frames",
        "over_budget_frames",
        "frozen_frames",
        "max_frame_ms",
        "mean_frame_ms",
        "p95_frame_ms_upper_bound",
        "frame_callbacks_dropped",
        "frame_budget_ms",
        "queue_dropped",
        "since_app_init_ms",
        "since_activity_create_ms",
        "sample_interval_seconds",
        "enabled",
        "data_recording",
        "read_only",
        "has_session",
        "dorm_slot",
        "surplus_kwh",
        "total_usage_kwh",
        "pred_daily_kwh",
        "time_weighted_daily_kwh",
        "ewma_daily_kwh",
        "diurnal_daily_kwh",
        "est_days_remaining",
        "latest_power_kw",
        "day_power_kw",
        "night_power_kw",
        "threshold_kwh",
        "poll_minutes",
    )

internal fun diagnosticFields(fields: Map<String, Any?>): JsonObject =
    JsonObject(
        fields
            .filterKeys { it in allowedFields }
            .mapNotNull { (key, value) ->
                val encoded =
                    when (value) {
                        null -> return@mapNotNull null
                        is DiagnosticStack ->
                            if (key == "stack") JsonPrimitive(value.symbols)
                            else return@mapNotNull null
                        is Boolean -> JsonPrimitive(value)
                        is Number ->
                            if (value.toDouble().isFinite()) JsonPrimitive(value)
                            else return@mapNotNull null
                        is String -> {
                            val safe =
                                when (key) {
                                    "path" -> safeDiagnosticPath(value)
                                    "screen" ->
                                        value
                                            .substringBefore('?')
                                            .substringBefore('/')
                                            .take(40)
                                            .replace(Regex("[^a-zA-Z_-]"), "_")
                                    "stack" -> return@mapNotNull null
                                    // All other textual values are identifiers/enum names, never
                                    // arbitrary text.
                                    else -> value.take(100).replace(Regex("[^a-zA-Z0-9_.-]"), "_")
                                }
                            JsonPrimitive(safe)
                        }
                        else -> return@mapNotNull null
                    }
                key to encoded
            }
            .toMap()
    )

/** Only this type may populate stack fields; accidental raw exception messages are rejected. */
internal class DiagnosticStack private constructor(val symbols: String) {
    companion object {
        fun from(error: Throwable): DiagnosticStack =
            DiagnosticStack(
                buildString {
                        var cause: Throwable? = error
                        repeat(4) {
                            val current = cause ?: return@repeat
                            appendLine(current.javaClass.name)
                            current.stackTrace.take(16).forEach { frame ->
                                appendLine(
                                    "${frame.className}.${frame.methodName}(${frame.fileName}:${frame.lineNumber})"
                                )
                            }
                            cause = current.cause?.takeUnless { it === current }
                        }
                    }
                    .take(3000)
            )
    }
}

/** Exception messages can contain credentials or server payloads. Export symbols only. */
internal fun diagnosticErrorFields(error: Throwable): Map<String, Any?> =
    mapOf("error_type" to error.javaClass.simpleName, "stack" to DiagnosticStack.from(error))

private val diagnosticPaths =
    setOf(
        "/berserker-app/frontInfo",
        "/berserker-secure/keyboard",
        "/berserker-auth/oauth/token",
        "/charge/order/personal_data",
        "/charge/pay/getpayinfo",
        "/blade-pay/pay",
        "/charge/order/deleteOrder",
        "/charge/feeitem/getThirdData",
        "/charge/feeitem/toAppitem",
        "/charge/user/caslogin_userxx",
        "/berserker-app/ykt/tsm/queryCard",
        "/berserker-search/statistics/turnover/count",
        "/berserker-search/statistics/turnover/sum/user",
        "/berserker-search/statistics/turnover",
        "/berserker-search/search/personal/turnover",
    )

internal fun safeDiagnosticPath(path: String): String =
    path.substringBefore('?').substringBefore('#').takeIf { it in diagnosticPaths } ?: "other"
