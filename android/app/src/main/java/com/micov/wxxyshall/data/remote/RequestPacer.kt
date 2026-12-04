package com.micov.wxxyshall.data.remote

import kotlin.math.max
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class RequestPacer(
    perMinute: Int = 30,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    private val mutex = Mutex()
    @Volatile private var intervalMillis: Long = intervalFor(perMinute)
    private var lastRequestAt: Long? = null

    fun setRate(perMinute: Int) {
        intervalMillis = intervalFor(perMinute)
    }

    suspend fun await() {
        mutex.withLock {
            val now = clock()
            val waitFor = lastRequestAt?.let { max(0, intervalMillis - (now - it)) } ?: 0L
            if (waitFor > 0) sleep(waitFor)
            lastRequestAt = clock()
        }
    }

    companion object {
        fun intervalFor(perMinute: Int): Long {
            val normalized = perMinute.coerceIn(1, 600)
            return (60_000L + normalized - 1) / normalized
        }
    }
}
