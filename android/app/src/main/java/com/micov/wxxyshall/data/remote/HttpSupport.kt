package com.micov.wxxyshall.data.remote

import com.micov.wxxyshall.domain.SchoolErrorKind
import com.micov.wxxyshall.domain.SchoolException
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Headers
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink

internal data class HttpResult(val code: Int, val headers: Headers, val body: String) {
    val isSuccessful: Boolean
        get() = code in 200..299

    val isRedirect: Boolean
        get() = code in setOf(300, 301, 302, 303, 307, 308)

    fun header(name: String): String? = headers[name]
}

/**
 * Keep the continuation suspended until the bounded body is read, so cancellation closes the
 * socket.
 */
private suspend fun Call.awaitLimitedRaw(maxBytes: Int): HttpResult =
    suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val result =
                            response.use {
                                val body = it.body
                                if (body != null && body.source().request(maxBytes.toLong() + 1)) {
                                    throw SchoolException(
                                        SchoolErrorKind.BAD_RESPONSE,
                                        "学校响应超过大小限制",
                                    )
                                }
                                HttpResult(it.code, it.headers, body?.string().orEmpty())
                            }
                        if (cont.isActive) cont.resume(result)
                    } catch (error: Exception) {
                        if (cont.isActive) cont.resumeWithException(error)
                    }
                }
            }
        )
    }

/** A financial operation must never be replayed by OkHttp's internal follow-up interceptor. */
internal fun RequestBody.oneShot(): RequestBody =
    object : RequestBody() {
        override fun contentType() = this@oneShot.contentType()

        override fun contentLength() = this@oneShot.contentLength()

        override fun isOneShot() = true

        override fun writeTo(sink: BufferedSink) = this@oneShot.writeTo(sink)
    }

/** Local deadline expiry is an error; parent cancellation must still propagate unchanged. */
internal suspend fun <T> withNetworkDeadline(
    paymentUnknownOnTimeout: Boolean = false,
    timeoutMillis: Long = 90_000,
    block: suspend () -> T,
): T =
    try {
        kotlinx.coroutines.withTimeout(timeoutMillis) { block() }
    } catch (error: kotlinx.coroutines.TimeoutCancellationException) {
        kotlin.coroutines.coroutineContext.ensureActive()
        throw SchoolException(
            if (paymentUnknownOnTimeout) SchoolErrorKind.PAYMENT_UNKNOWN
            else SchoolErrorKind.UNAVAILABLE,
            if (paymentUnknownOnTimeout) "支付结果未知，请核对订单，不要重复提交" else "学校请求超时，请稍后重试",
            error,
        )
    }

/** One record per actual request; only allowlisted endpoint paths, never URL queries or bodies. */
internal suspend fun Call.awaitLimited(maxBytes: Int): HttpResult {
    val diagnostics = com.micov.wxxyshall.diagnostics.Diagnostics
    if (!diagnostics.enabled.value) return awaitLimitedRaw(maxBytes)
    val start = System.nanoTime()
    var status: Int? = null
    var bytes: Int? = null
    var outcome = "success"
    var failure: Throwable? = null
    try {
        return awaitLimitedRaw(maxBytes).also {
            status = it.code
            bytes = utf8ByteLength(it.body)
            if (!it.isSuccessful && !it.isRedirect) outcome = "http_error"
        }
    } catch (error: kotlinx.coroutines.CancellationException) {
        outcome = "cancelled"
        throw error
    } catch (error: Exception) {
        outcome = "failed"
        failure = error
        throw error
    } finally {
        diagnostics.event(
            "network.finished",
            mapOf(
                "method" to request().method,
                "path" to request().url.encodedPath,
                "status" to status,
                "bytes" to bytes,
                "outcome" to outcome,
                "duration_ms" to (System.nanoTime() - start) / 1_000_000.0,
                "error_type" to failure?.javaClass?.simpleName,
                "error_kind" to (failure as? SchoolException)?.kind?.name,
            ),
        )
    }
}

/** Computes exact UTF-8 byte length without allocating a second copy of large JSON bodies. */
internal fun utf8ByteLength(text: String): Int {
    var count = 0
    var i = 0
    val len = text.length
    while (i < len) {
        val c = text[i].code
        when {
            c <= 0x7F -> count += 1
            c <= 0x7FF -> count += 2
            Character.isHighSurrogate(text[i]) && i + 1 < len && Character.isLowSurrogate(text[i + 1]) -> {
                count += 4
                i++
            }
            else -> count += 3
        }
        i++
    }
    return count
}
