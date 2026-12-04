package com.micov.wxxyshall.diagnostics

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DiagnosticLogFilesTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun rotationKeepsBoundedWholeUtf8Records() {
        val directory = temporary.newFolder()
        val logs = DiagnosticLogFiles(directory, maxFileBytes = 80, fileCount = 4)
        repeat(100) { logs.append("{\"event\":\"测试-$it\"}") }
        val files = directory.listFiles()!!.toList()
        assertEquals(4, files.size)
        assertTrue(files.all { it.length() <= 80 })
        assertTrue(files.sumOf { it.length() } <= 320)
        assertTrue(java.io.File(directory, "events-0.jsonl").readText().endsWith("测试-99\"}\n"))
        assertTrue(files.flatMap { it.readLines() }.all { it.startsWith("{") && it.endsWith("}") })
    }

    @Test
    fun oversizedRecordDoesNotDestroyPreviousLogs() {
        val directory = temporary.newFolder()
        val logs = DiagnosticLogFiles(directory, maxFileBytes = 16)
        logs.append("short")
        assertTrue(runCatching { logs.append("x".repeat(20)) }.isFailure)
        assertEquals("short\n", java.io.File(directory, "events-0.jsonl").readText())
    }

    @Test
    fun oneFileRingAlsoRotatesWithoutGrowing() {
        val directory = temporary.newFolder()
        val logs = DiagnosticLogFiles(directory, maxFileBytes = 8, fileCount = 1)
        repeat(10) { logs.append("12345") }
        assertEquals(1, directory.listFiles()!!.size)
        assertEquals(6, directory.listFiles()!!.single().length())
    }

    @Test
    fun disabledDiagnosticsNeverNeedsAnAndroidRuntime() = runTest {
        assertFalse(Diagnostics.enabled.value)
        Diagnostics.event("ignored", mapOf("password" to "never-stored"))
        assertEquals(42, Diagnostics.trace("test") { 42 })
        val error = IllegalStateException("synthetic")
        assertSame(
            error,
            runCatching { Diagnostics.trace("test") { throw error } }.exceptionOrNull(),
        )
    }
}
