package com.micov.wxxyshall.diagnostics

import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalyticsBundleTest {
    @Test
    fun bundleContainsOnlyAllowlistedAnonymousAnalysisArtifacts() {
        val bytes =
            AnalyticsBundle.build(
                artifacts =
                    mapOf(
                        "forecast_evaluation.json" to "{\"dormCount\":1}".encodeToByteArray(),
                        "readings_dataset.csv" to
                            "dorm_slot,epoch,surplus_kwh,total_usage_kwh\nslot_ab12,1,2.0,3.0\n"
                                .encodeToByteArray(),
                        "events-0.jsonl" to
                            "{\"fields\":{\"model\":\"secret-device\"}}\n".encodeToByteArray(),
                        "device.json" to "{\"token\":\"secret-token\"}".encodeToByteArray(),
                    ),
                appVersion = "0.7.0",
                packageName = "com.micov.wxxyshall",
                exportedAtMs = 1_790_000_000_000L,
            )

        val entries = unzip(bytes)
        assertEquals(
            setOf("summary.json", "forecast_evaluation.json", "readings_dataset.csv"),
            entries.keys,
        )
        assertFalse(entries.values.joinToString().contains("secret"))
        val summary = entries.getValue("summary.json").decodeToString()
        assertTrue(summary.contains("\"app_version\":\"0.7.0\""))
        assertTrue(summary.contains("\"data_recording_enabled\":true"))
        assertTrue(summary.contains("No credentials"))
    }

    @Test
    fun bundleRejectsMissingOrEmptyAnalysisArtifacts() {
        val error =
            runCatching {
                    AnalyticsBundle.build(
                        artifacts = mapOf("forecast_evaluation.json" to ByteArray(0)),
                        appVersion = "0.7.0",
                        packageName = "com.micov.wxxyshall",
                        exportedAtMs = 1L,
                    )
                }
                .exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    private fun unzip(bytes: ByteArray): Map<String, ByteArray> {
        val result = linkedMapOf<String, ByteArray>()
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                result[entry.name] = zip.readBytes()
                zip.closeEntry()
            }
        }
        return result
    }
}
