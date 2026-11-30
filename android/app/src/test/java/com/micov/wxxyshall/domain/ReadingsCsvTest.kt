package com.micov.wxxyshall.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingsCsvTest {
    @Test
    fun exportsHeadersAndEscapesShowValues() {
        val csv = buildReadingsCsv(
            listOf(
                Reading(
                    surplusCharge = 12.34,
                    show = mapOf(
                        "电表总用电量" to "100.5",
                        "备注" to "A,B",
                    ),
                    raw = emptyMap(),
                    epoch = 1_700_000_000,
                ),
            ),
        )

        val lines = csv.trim().lines()
        assertEquals(
            setOf("时间", "剩余电量", "电表总用电量", "备注"),
            lines.first().split(",").toSet(),
        )
        assertTrue(lines[1].contains("12.34"))
        assertTrue(lines[1].contains("\"A,B\""))
    }

    @Test
    fun escapesQuotesAndLineBreaks() {
        assertEquals("\"a\"\"b\"", csvEscape("a\"b"))
        assertEquals("\"a\nb\"", csvEscape("a\nb"))
        assertEquals("plain", csvEscape("plain"))
    }
}
