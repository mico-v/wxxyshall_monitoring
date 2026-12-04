package com.micov.wxxyshall.diagnostics

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.zip.ZipFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DiagnosticsTest {
    @Test
    fun optInExportRedactionDisableAndClear() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val previous = Diagnostics.enabled.value
        try {
            instrumentation.runOnMainSync { Diagnostics.setEnabled(true) }
            Diagnostics.clear()
            Diagnostics.event(
                "test.safe",
                mapOf(
                    "password" to "synthetic-secret",
                    "path" to "/charge/pay/getpayinfo?orderid=synthetic-secret",
                    "status" to 200,
                ),
            )
            val report = Diagnostics.export()
            ZipFile(report).use { zip ->
                assertNotNull(zip.getEntry("summary.json"))
                val text =
                    zip.entries().asSequence().joinToString("\n") { entry ->
                        zip.getInputStream(entry).bufferedReader().use { it.readText() }
                    }
                assertTrue(text.contains("test.safe"))
                assertFalse(text.contains("synthetic-secret"))
            }
            instrumentation.runOnMainSync { Diagnostics.setEnabled(false) }
            Diagnostics.clear()
            Diagnostics.event("test.disabled")
            val emptyReport = Diagnostics.export()
            ZipFile(emptyReport).use { zip ->
                assertFalse(zip.entries().asSequence().any { it.name.endsWith(".jsonl") })
            }
        } finally {
            Diagnostics.clear()
            instrumentation.runOnMainSync { Diagnostics.setEnabled(previous) }
        }
    }
}
