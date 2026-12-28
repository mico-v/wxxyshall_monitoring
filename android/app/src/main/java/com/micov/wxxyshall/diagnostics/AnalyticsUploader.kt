package com.micov.wxxyshall.diagnostics

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

internal const val OFFICIAL_ANALYTICS_UPLOAD_URL =
    "https://wxxyshall.mioc.cc/v1/analytics/forecast"
private const val OFFICIAL_ANALYTICS_HOST = "wxxyshall.mioc.cc"
private const val OFFICIAL_ANALYTICS_PATH = "/v1/analytics/forecast"
private const val MAX_RESPONSE_BYTES = 64 * 1024L
private val APP_VERSION_PATTERN = Regex("^[0-9A-Za-z][0-9A-Za-z._+-]{0,63}$")

internal fun isAllowedAnalyticsUploadUrl(
    value: String,
    allowLoopbackForTests: Boolean = false,
): Boolean {
    val url = value.toHttpUrlOrNull() ?: return false
    if (
        allowLoopbackForTests &&
            (url.host == "127.0.0.1" || url.host == "localhost")
    ) {
        return url.encodedPath == OFFICIAL_ANALYTICS_PATH
    }
    return url.isHttps &&
        url.host == OFFICIAL_ANALYTICS_HOST &&
        url.port == HttpUrl.defaultPort("https") &&
        url.encodedPath == OFFICIAL_ANALYTICS_PATH &&
        url.query == null &&
        url.fragment == null &&
        url.username.isEmpty() &&
        url.password.isEmpty()
}

/**
 * Explicitly uploads an anonymized forecast analysis ZIP to the official endpoint. The request
 * never follows redirects and stores no identifier beyond the app/package headers.
 */
class AnalyticsUploader(
    private val endpoint: String = OFFICIAL_ANALYTICS_UPLOAD_URL,
    private val allowLoopbackForTests: Boolean = false,
    private val client: OkHttpClient = defaultClient(),
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    suspend fun upload(
        bundle: ByteArray,
        appVersion: String,
        packageName: String,
    ): String =
        withContext(Dispatchers.IO) {
            if (!isAllowedAnalyticsUploadUrl(endpoint, allowLoopbackForTests)) {
                throw IOException("分析数据上传地址不受信任")
            }
            if (bundle.isEmpty() || bundle.size > AnalyticsBundle.MAX_UPLOAD_BYTES) {
                throw IOException("匿名分析包为空或超过上传大小限制")
            }
            if (!APP_VERSION_PATTERN.matches(appVersion)) {
                throw IOException("应用版本号无效")
            }
            val start = System.nanoTime()
            var status: Int? = null
            var outcome = "success"
            try {
                val request =
                    Request.Builder()
                        .url(endpoint)
                        .post(bundle.toRequestBody("application/zip".toMediaType()))
                        .header("Accept", "application/json")
                        .header("User-Agent", "WxxyshallAndroid/$appVersion")
                        .header("X-Wxxyshall-Format", AnalyticsBundle.FORMAT)
                        .header("X-Wxxyshall-Package", packageName)
                        .header("X-Wxxyshall-App-Version", appVersion)
                        .build()
                client.newCall(request).execute().use { response ->
                    status = response.code
                    if (response.code != 200 && response.code != 201) {
                        outcome = "http_error"
                        throw IOException("分析数据上传失败（HTTP ${response.code}）")
                    }
                    val body = readBoundedBody(response)
                    val root =
                        runCatching { json.parseToJsonElement(body) as JsonObject }
                            .getOrElse { throw IOException("上传服务响应格式无效") }
                    val ok = (root["ok"] as? JsonPrimitive)?.booleanOrNull == true
                    val requestId =
                        (root["requestId"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                    if (!ok || requestId.isEmpty()) {
                        throw IOException("上传服务未返回确认编号")
                    }
                    return@withContext requestId
                }
            } catch (error: Exception) {
                if (outcome == "success") outcome = "failed"
                throw error
            } finally {
                Diagnostics.event(
                    "analytics.upload",
                    buildMap {
                        put("bytes", bundle.size)
                        put("status", status)
                        put("outcome", outcome)
                        put("duration_ms", (System.nanoTime() - start) / 1_000_000.0)
                    },
                )
            }
        }

    private fun readBoundedBody(response: Response): String {
        val source = response.body?.source() ?: throw IOException("上传服务返回空响应")
        if (source.request(MAX_RESPONSE_BYTES + 1)) {
            throw IOException("上传服务响应超出大小限制")
        }
        return response.body?.string().orEmpty()
    }

    companion object {
        fun defaultClient(): OkHttpClient =
            OkHttpClient.Builder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .callTimeout(45, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .followRedirects(false)
                .followSslRedirects(false)
                .build()
    }
}
