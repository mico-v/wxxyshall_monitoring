package com.micov.wxxyshall.data.remote

import com.micov.wxxyshall.domain.SchoolErrorKind
import com.micov.wxxyshall.domain.SchoolException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class HttpSupportTest {
    @Test
    fun localReadDeadlineIsAnAvailabilityError() = runTest {
        val error =
            runCatching { withNetworkDeadline(timeoutMillis = 1) { delay(100) } }.exceptionOrNull()
        assertEquals(SchoolErrorKind.UNAVAILABLE, (error as SchoolException).kind)
    }

    @Test
    fun localFinancialDeadlineRetainsUncertainty() = runTest {
        val error =
            runCatching { withNetworkDeadline(true, timeoutMillis = 1) { delay(100) } }
                .exceptionOrNull()
        assertEquals(SchoolErrorKind.PAYMENT_UNKNOWN, (error as SchoolException).kind)
    }

    @Test
    fun parentCancellationIsNotConvertedIntoAnOrdinaryError() = runTest {
        val entered = CompletableDeferred<Unit>()
        val job = launch {
            withNetworkDeadline {
                entered.complete(Unit)
                awaitCancellation()
            }
        }
        entered.await()
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
    }
}
