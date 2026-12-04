package com.micov.wxxyshall.collector

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CollectionStatus(
    val finishedAt: Long = 0,
    val success: Int = 0,
    val failed: Int = 0,
    val error: String = "",
)

class CollectionStatusStore(context: Context) {
    private val prefs = context.getSharedPreferences("collection-status", Context.MODE_PRIVATE)
    private val _status =
        MutableStateFlow(
            CollectionStatus(
                prefs.getLong("at", 0),
                prefs.getInt("success", 0),
                prefs.getInt("failed", 0),
                prefs.getString("error", "").orEmpty(),
            )
        )
    val status = _status.asStateFlow()

    fun record(result: CollectionResult) {
        val next =
            CollectionStatus(
                System.currentTimeMillis(),
                result.success,
                result.failed,
                result.errors.joinToString("；").take(1000),
            )
        prefs
            .edit()
            .putLong("at", next.finishedAt)
            .putInt("success", next.success)
            .putInt("failed", next.failed)
            .putString("error", next.error)
            .apply()
        _status.value = next
    }
}
