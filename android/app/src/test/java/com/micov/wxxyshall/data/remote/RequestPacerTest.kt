package com.micov.wxxyshall.data.remote

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class RequestPacerTest {
    @Test
    fun rateIsConvertedToStrictInterval() {
        assertEquals(60_000L, RequestPacer.intervalFor(1))
        assertEquals(2_000L, RequestPacer.intervalFor(30))
        assertEquals(8_572L, RequestPacer.intervalFor(7))
    }

    @Test
    fun waitsForRemainingInterval() = runTest {
        var now = 1_000L
        val sleeps = mutableListOf<Long>()
        val pacer =
            RequestPacer(
                perMinute = 30,
                clock = { now },
                sleep = { millis ->
                    sleeps += millis
                    now += millis
                },
            )

        pacer.await()
        now += 500
        pacer.await()

        assertEquals(listOf(1_500L), sleeps)
    }

    @Test
    fun zeroClockOriginStillEnforcesSpacing() = runTest {
        var now = 0L
        val waits = mutableListOf<Long>()
        val pacer =
            RequestPacer(
                clock = { now },
                sleep = {
                    waits += it
                    now += it
                },
            )
        pacer.await()
        pacer.await()
        assertEquals(listOf(2000L), waits)
    }

    @Test
    fun burstAllowsImmediateInteractiveBatchWhileCappingSustainedRate() = runTest {
        var now = 10_000L
        val waits = mutableListOf<Long>()
        val pacer =
            RequestPacer(
                perMinute = 30,
                burst = 4,
                clock = { now },
                sleep = {
                    waits += it
                    now += it
                },
            )

        // Initial 4-request interactive batch fires with zero artificial delay
        repeat(4) { pacer.await() }
        assertEquals(emptyList<Long>(), waits)

        // 5th back-to-back request is paced at the 2,000 ms sustained interval
        pacer.await()
        assertEquals(listOf(2_000L), waits)
    }
}
