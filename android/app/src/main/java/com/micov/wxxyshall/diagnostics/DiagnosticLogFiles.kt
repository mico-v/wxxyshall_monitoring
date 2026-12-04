package com.micov.wxxyshall.diagnostics

import java.io.File

/** Single-writer ring, each record and the total retained history are strictly bounded. */
internal class DiagnosticLogFiles(
    private val directory: File,
    private val maxFileBytes: Long = 1024 * 1024,
    private val fileCount: Int = 4,
) {
    init {
        require(maxFileBytes > 0 && fileCount > 0)
    }

    fun append(json: String) {
        val bytes = (json + "\n").toByteArray(Charsets.UTF_8)
        require(bytes.size <= maxFileBytes) { "Diagnostic record exceeds limit" }
        check(directory.isDirectory || directory.mkdirs())
        val active = File(directory, "events-0.jsonl")
        if (active.length() + bytes.size > maxFileBytes) {
            val oldest = File(directory, "events-${fileCount - 1}.jsonl")
            check(!oldest.exists() || oldest.delete())
            for (index in fileCount - 2 downTo 0) {
                val old = File(directory, "events-$index.jsonl")
                check(!old.exists() || old.renameTo(File(directory, "events-${index + 1}.jsonl")))
            }
        }
        java.io.FileOutputStream(active, true).use { it.write(bytes) }
    }
}
