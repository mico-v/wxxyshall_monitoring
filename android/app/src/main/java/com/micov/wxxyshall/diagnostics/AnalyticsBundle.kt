package com.micov.wxxyshall.diagnostics

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal object AnalyticsBundle {
    const val FORMAT = "wxxyshall-anonymous-analytics-v1"
    const val MAX_UPLOAD_BYTES = 16 * 1024 * 1024
    const val PRIVACY_STATEMENT =
        "Only anonymized dorm-slot reading series and forecast backtests are included. " +
            "No credentials, account/room/order identifiers, HTTP bodies, URL queries, logs, " +
            "device model, manufacturer, or device identifiers are included."

    private val requiredArtifacts =
        listOf(
            "forecast_evaluation.json",
            "readings_dataset.csv",
        )

    fun build(
        artifacts: Map<String, ByteArray>,
        appVersion: String,
        packageName: String,
        exportedAtMs: Long = System.currentTimeMillis(),
    ): ByteArray {
        require(packageName.isNotBlank()) { "Package name is required" }
        require(appVersion.isNotBlank()) { "App version is required" }
        val missing = requiredArtifacts.filter { artifacts[it]?.isNotEmpty() != true }
        require(missing.isEmpty()) { "Missing analytics artifacts: ${missing.joinToString()}" }

        val summary =
            buildJsonObject {
                put("format_version", 1)
                put("exported_at_ms", exportedAtMs)
                put("app_version", appVersion.take(64))
                put("package", packageName.take(128))
                put("data_recording_enabled", true)
                put("privacy", PRIVACY_STATEMENT)
            }
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            writeEntry(zip, "summary.json", summary.toString().toByteArray(Charsets.UTF_8))
            for (name in requiredArtifacts) {
                writeEntry(zip, name, artifacts.getValue(name))
            }
        }
        val bytes = output.toByteArray()
        require(bytes.size <= MAX_UPLOAD_BYTES) { "Analytics bundle exceeds upload limit" }
        return bytes
    }

    private fun writeEntry(zip: ZipOutputStream, name: String, bytes: ByteArray) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(bytes)
        zip.closeEntry()
    }
}
