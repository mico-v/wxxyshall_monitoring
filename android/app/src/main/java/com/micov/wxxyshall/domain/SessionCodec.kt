package com.micov.wxxyshall.domain

import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Parses and exports school authentication credentials across Go web server `token.json`, browser
 * `Cookie` / `synjones-auth` headers, and raw OAuth / JWT bearer strings so sessions can be shared
 * between Web/Server and Android without invalidating the single active school device token.
 */
object SessionCodec {
    private val lenientJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }
    private val prettyJson = Json { prettyPrint = true }
    private val TOKEN_CHARS_REGEX = Regex("^[A-Za-z0-9._~+/=-]{12,4096}$")
    private val JWT_FINDER_REGEX =
        Regex("eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}")

    fun parse(
        rawInput: String,
        fallbackSno: String = "",
        nowSeconds: Long = System.currentTimeMillis() / 1_000L,
    ): SchoolSession {
        val trimmed = rawInput.trim()
        require(trimmed.isNotEmpty()) { "请粘贴 Web 服务端 token.json、Cookie 或 synjones-auth 凭证" }

        var accessToken = ""
        var refreshToken = ""
        var expiresIn: Int? = null
        var loginTime: Long? = null
        var sno = fallbackSno.trim()

        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            val root =
                runCatching { lenientJson.parseToJsonElement(trimmed) as? JsonObject }.getOrNull()
                    ?: throw IllegalArgumentException("JSON 凭证格式无效，请检查括号与引号是否完整")
            val payload =
                if (
                    root.firstString("access_token", "accessToken", "synjones-auth", "token").isBlank() &&
                        root["data"] is JsonObject
                ) {
                    root["data"] as JsonObject
                } else {
                    root
                }
            accessToken =
                cleanBearerToken(
                    payload.firstString("access_token", "accessToken", "synjones-auth", "token")
                )
            refreshToken =
                cleanBearerToken(payload.firstString("refresh_token", "refreshToken"))
            expiresIn =
                payload.firstLong("expires_in", "expiresIn")?.let { raw ->
                    require(raw >= 0L) { "凭证有效期不能为负数" }
                    raw.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                }
            loginTime = normalizeEpochSeconds(payload.firstLong("login_time", "loginTime"))
            val jsonSno = payload.firstString("sno", "username", "user_name", "account")
            if (jsonSno.isNotBlank()) sno = jsonSno
        } else {
            accessToken = extractFromHeadersOrCookies(trimmed)
        }

        require(accessToken.isNotBlank() && TOKEN_CHARS_REGEX.matches(accessToken)) {
            "未识别到有效的登录 Cookie 或 access_token，请粘贴 token.json、synjones-auth Cookie 或 Bearer Token"
        }

        // Enrich missing sno / loginTime / expiresIn from JWT payload claims when available.
        decodeJwtPayload(accessToken)?.let { claims ->
            if (sno.isBlank()) {
                sno =
                    claims
                        .firstString("sno", "user_name", "username", "account", "sub")
                        .takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
                        .orEmpty()
            }
            val iat = normalizeEpochSeconds(claims.firstLong("iat", "login_time"))
            val exp = normalizeEpochSeconds(claims.firstLong("exp"))
            if (loginTime == null && iat != null && iat > 0L) {
                loginTime = iat
            }
            if (expiresIn == null && exp != null && exp > 0L) {
                val anchor = loginTime ?: iat ?: nowSeconds
                if (exp <= nowSeconds) {
                    throw IllegalArgumentException("该 Cookie / 登录凭证已过期，请重新登录获取")
                }
                loginTime = anchor
                expiresIn = (exp - anchor).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
            }
        }

        val resolvedLoginTime = loginTime?.takeIf { it > 0L } ?: nowSeconds
        val resolvedExpiresIn = expiresIn ?: 0
        val resolvedSno = sno.ifBlank { "imported-${shortTokenDigest(accessToken)}" }

        val session =
            SchoolSession(
                accessToken = accessToken,
                refreshToken = refreshToken,
                expiresIn = resolvedExpiresIn,
                loginTime = resolvedLoginTime,
                sno = resolvedSno,
            )
        if (resolvedExpiresIn > 0 && session.isExpired(bufferSeconds = 0L, nowSeconds = nowSeconds)) {
            throw IllegalArgumentException("该 Cookie / 登录凭证已过期，请重新获取")
        }
        return session
    }

    /** Formats [session] identically to Go server `data/token.json` and `login.py`. */
    fun exportTokenJson(session: SchoolSession): String {
        val obj = buildJsonObject {
            put("access_token", session.accessToken)
            if (session.refreshToken.isNotBlank()) {
                put("refresh_token", session.refreshToken)
            }
            put("expires_in", session.expiresIn)
            put("login_time", session.loginTime)
            put("sno", session.sno)
            put("source", "android")
        }
        return prettyJson.encodeToString(JsonObject.serializer(), obj)
    }

    /** Formats [session] as a `synjones-auth` Cookie pair for browser/Web debugging or import. */
    fun exportCookieString(session: SchoolSession): String =
        "synjones-auth=bearer ${session.accessToken}"

    private fun extractFromHeadersOrCookies(text: String): String {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        for (line in lines) {
            val lower = line.lowercase()
            when {
                lower.startsWith("synjones-auth:") || lower.startsWith("authorization:") -> {
                    val candidate = cleanBearerToken(line.substringAfter(':'))
                    if (TOKEN_CHARS_REGEX.matches(candidate)) return candidate
                }
                lower.startsWith("cookie:") || line.contains("synjones-auth=") || line.contains("access_token=") -> {
                    val cookiePart =
                        if (lower.startsWith("cookie:")) line.substringAfter(':') else line
                    for (pair in cookiePart.split(';')) {
                        val eq = pair.indexOf('=')
                        if (eq <= 0) continue
                        val name = pair.substring(0, eq).trim().lowercase()
                        val rawVal = pair.substring(eq + 1).trim()
                        if (
                            name == "synjones-auth" ||
                                name == "access_token" ||
                                name == "accesstoken" ||
                                name == "token"
                        ) {
                            val candidate = cleanBearerToken(rawVal)
                            if (TOKEN_CHARS_REGEX.matches(candidate)) return candidate
                        }
                    }
                }
            }
        }
        JWT_FINDER_REGEX.find(text)?.value?.let { return it }
        if (lines.size == 1) {
            return cleanBearerToken(lines.first())
        }
        return ""
    }

    private fun cleanBearerToken(raw: String): String {
        var cleaned = raw.trim().trim('"', '\'')
        if (cleaned.contains('%')) {
            runCatching { URLDecoder.decode(cleaned, Charsets.UTF_8.name()) }
                .onSuccess { cleaned = it.trim().trim('"', '\'') }
        }
        if (cleaned.startsWith("bearer ", ignoreCase = true)) {
            cleaned = cleaned.substring(7).trim()
        } else if (cleaned.startsWith("bearer+", ignoreCase = true)) {
            cleaned = cleaned.substring(7).trim()
        }
        return cleaned.trim().trim('"', '\'')
    }

    private fun decodeJwtPayload(token: String): JsonObject? {
        val parts = token.split('.')
        if (parts.size != 3) return null
        return runCatching {
                val payloadSegment = parts[1]
                val padded =
                    when (payloadSegment.length % 4) {
                        2 -> "$payloadSegment=="
                        3 -> "$payloadSegment="
                        else -> payloadSegment
                    }
                val decoded = Base64.getUrlDecoder().decode(padded).toString(Charsets.UTF_8)
                lenientJson.parseToJsonElement(decoded) as? JsonObject
            }
            .getOrNull()
    }

    private fun normalizeEpochSeconds(raw: Long?): Long? {
        val value = raw ?: return null
        if (value <= 0L) return null
        return if (value > 10_000_000_000L) value / 1_000L else value
    }

    private fun shortTokenDigest(token: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(token.toByteArray(Charsets.UTF_8))
            .take(4)
            .joinToString("") { "%02x".format(it) }

    private fun JsonObject.firstString(vararg keys: String): String {
        for (key in keys) {
            val value =
                (this[key] as? JsonPrimitive)
                    ?.contentOrNull
                    ?.trim()
                    ?.takeUnless { it.equals("null", ignoreCase = true) }
            if (!value.isNullOrEmpty()) return value
        }
        return ""
    }

    private fun JsonObject.firstLong(vararg keys: String): Long? {
        for (key in keys) {
            val prim = this[key] as? JsonPrimitive ?: continue
            val parsed = prim.longOrNull ?: prim.contentOrNull?.trim()?.toLongOrNull()
            if (parsed != null) return parsed
        }
        return null
    }
}
