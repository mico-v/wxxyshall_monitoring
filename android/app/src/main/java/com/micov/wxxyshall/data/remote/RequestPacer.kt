package com.micov.wxxyshall.data.remote

import kotlin.math.max
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class RequestPacer(
    perMinute: Int = 30,
    burst: Int = 1,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    private val mutex = Mutex()
    @Volatile private var intervalMillis: Long = intervalFor(perMinute)
    private val maxBurst: Int = burst.coerceIn(1, 16)
    // Earliest timestamp at which the next request token is available without bursting.
    private var nextFreeTicketAt: Long? = null

    fun setRate(perMinute: Int) {
        intervalMillis = intervalFor(perMinute)
    }

    suspend fun await() {
        mutex.withLock {
            val interval = intervalMillis
            val burstWindow = (maxBurst - 1).toLong() * interval
            val now = clock()
            val floor = now - burstWindow
            val scheduled = nextFreeTicketAt?.let { max(it, floor) } ?: floor
            val waitFor = max(0L, scheduled - now)
            if (waitFor > 0L) sleep(waitFor)
            val afterSleep = clock()
            val base = nextFreeTicketAt?.let { max(it, afterSleep - burstWindow) } ?: (afterSleep - burstWindow)
            nextFreeTicketAt = base + interval
        }
    }

    companion object {
        fun intervalFor(perMinute: Int): Long {
            val normalized = perMinute.coerceIn(1, 600)
            return (60_000L + normalized - 1) / normalized
        }
    }
}
