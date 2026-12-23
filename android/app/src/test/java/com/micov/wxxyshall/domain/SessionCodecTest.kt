package com.micov.wxxyshall.domain

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionCodecTest {
    @Test
    fun parsesGoServerTokenJsonAndRoundTripsExport() {
        val raw =
            """
            {
              "access_token": "server-access-token-123456",
              "refresh_token": "server-refresh-token-789",
              "expires_in": 6047999,
              "login_time": 1766000000,
              "sno": "20260001",
              "source": "network"
            }
            """.trimIndent()
        val session = SessionCodec.parse(raw, nowSeconds = 1_766_100_000L)
        assertEquals("server-access-token-123456", session.accessToken)
        assertEquals("server-refresh-token-789", session.refreshToken)
        assertEquals(6_047_999, session.expiresIn)
        assertEquals(1_766_000_000L, session.loginTime)
        assertEquals("20260001", session.sno)

        val exportedJson = SessionCodec.exportTokenJson(session)
        assertTrue(exportedJson.contains("\"source\": \"android\""))
        val reimported = SessionCodec.parse(exportedJson, nowSeconds = 1_766_100_000L)
        assertEquals(session, reimported)

        val exportedCookie = SessionCodec.exportCookieString(session)
        assertEquals("synjones-auth=bearer server-access-token-123456", exportedCookie)
        val fromCookie =
            SessionCodec.parse(exportedCookie, fallbackSno = "20260001", nowSeconds = 1_766_100_000L)
        assertEquals(session.accessToken, fromCookie.accessToken)
        assertEquals("20260001", fromCookie.sno)
    }

    @Test
    fun extractsJwtClaimsFromBrowserCookieAndHeaders() {
        val header = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"alg":"HS256"}""".toByteArray())
        val payload =
            Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(
                    """{"user_name":"20268899","iat":1766000000,"exp":1772000000}""".toByteArray()
                )
        val jwt = "$header.$payload.signaturePart12345"

        val browserCookie = "Cookie: JSESSIONID=abc123; synjones-auth=bearer%20$jwt; Path=/"
        val parsed = SessionCodec.parse(browserCookie, nowSeconds = 1_766_100_000L)
        assertEquals(jwt, parsed.accessToken)
        assertEquals("20268899", parsed.sno)
        assertEquals(1_766_000_000L, parsed.loginTime)
        assertEquals(6_000_000, parsed.expiresIn)
        assertFalse(parsed.isExpired(nowSeconds = 1_766_100_000L))
    }

    @Test
    fun rejectsExpiredJwtAndMalformedInput() {
        val header = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"alg":"HS256"}""".toByteArray())
        val expiredPayload =
            Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString("""{"sno":"20260001","iat":1700000000,"exp":1700003600}""".toByteArray())
        val expiredJwt = "$header.$expiredPayload.signaturePart12345"

        val expiredError =
            runCatching { SessionCodec.parse(expiredJwt, nowSeconds = 1_766_000_000L) }
                .exceptionOrNull()
        assertTrue(expiredError is IllegalArgumentException)
        assertTrue(expiredError!!.message.orEmpty().contains("过期"))

        val invalidError =
            runCatching { SessionCodec.parse("not a valid token") }.exceptionOrNull()
        assertTrue(invalidError is IllegalArgumentException)
    }
}
