package com.micov.wxxyshall.diagnostics

import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class DiagnosticPrivacyTest {
    @Test
    fun credentialsBodiesAndIdentifiersAreRejected() {
        val fields =
            diagnosticFields(
                mapOf(
                    "account" to "secret-account",
                    "password" to "secret-password",
                    "token" to "secret-token",
                    "body" to "secret-body",
                    "order_id" to "secret-order",
                    "room" to "secret-room",
                    "status" to 200,
                )
            )
        assertEquals(setOf("status"), fields.keys)
        assertFalse(fields.toString().contains("secret"))
    }

    @Test
    fun pathsDropQueriesAndRejectUnknownDynamicSegments() {
        assertEquals(
            "/charge/pay/getpayinfo",
            safeDiagnosticPath("/charge/pay/getpayinfo?orderid=secret#token"),
        )
        assertEquals(
            "/berserker-app/ykt/tsm/queryCard",
            safeDiagnosticPath("/berserker-app/ykt/tsm/queryCard?synAccessSource=h5"),
        )
        assertEquals(
            "/berserker-search/search/personal/turnover",
            safeDiagnosticPath("/berserker-search/search/personal/turnover?info=secret&account=1234"),
        )
        assertEquals("other", safeDiagnosticPath("/berserker-app/ykt/tsm/idtypeQueryCard"))
        assertEquals("other", safeDiagnosticPath("/orders/secret-id"))
        assertEquals("other", safeDiagnosticPath("https://school.example/secret"))
        val fields = diagnosticFields(mapOf("screen" to "room/secret-id?token=secret"))
        assertEquals("room", fields["screen"]!!.jsonPrimitive.content)
    }

    @Test
    fun exceptionMessagesAndCauseMessagesAreNeverIncluded() {
        val error =
            IllegalStateException("secret-token", IllegalArgumentException("secret-account"))
        val fields = diagnosticFields(diagnosticErrorFields(error)).toString()
        assertFalse(fields.contains("secret"))
        assertTrue(fields.contains("IllegalStateException"))
        assertTrue(fields.contains("IllegalArgumentException"))
    }

    @Test
    fun rawMessagesCannotBeSmuggledIntoStackFields() {
        assertFalse(diagnosticFields(mapOf("stack" to "secret-token=123")).containsKey("stack"))
    }

    @Test
    fun objectsAndNonFiniteMetricsAreRejected() {
        val fields =
            diagnosticFields(
                mapOf("cpu_percent" to Double.NaN, "bytes" to Any(), "duration_ms" to 1.5)
            )
        assertEquals(setOf("duration_ms"), fields.keys)
    }
}
