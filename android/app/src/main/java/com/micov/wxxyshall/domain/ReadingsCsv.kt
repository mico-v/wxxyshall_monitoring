package com.micov.wxxyshall.domain

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val exportFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

fun buildReadingsCsv(readings: List<Reading>): String {
    val showKeys = readings.flatMap { it.show.keys }.distinct().sorted()
    val headers = listOf("时间", "剩余电量", "电表总用电量") + showKeys
    return buildString {
        appendLine(headers.joinToString(",") { csvEscape(it) })
        readings.forEach { reading ->
            val row = buildList {
                add(formatExportTime(reading.epoch))
                add(reading.surplusCharge?.let { String.format(Locale.US, "%.2f", it) }.orEmpty())
                add(reading.totalUsage?.let { String.format(Locale.US, "%.2f", it) }.orEmpty())
                showKeys.forEach { add(reading.show[it].orEmpty()) }
            }
            appendLine(row.joinToString(",") { csvEscape(it) })
        }
    }
}

fun csvEscape(value: String): String {
    if (value.none { it == ',' || it == '"' || it == '\n' || it == '\r' }) return value
    return "\"${value.replace("\"", "\"\"")}\""
}

private fun formatExportTime(epochSeconds: Long): String =
    Instant.ofEpochSecond(epochSeconds)
        .atZone(ZoneId.systemDefault())
        .format(exportFormatter)
