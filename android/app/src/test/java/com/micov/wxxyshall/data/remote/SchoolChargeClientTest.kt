package com.micov.wxxyshall.data.remote

import com.micov.wxxyshall.domain.PaymentMethod
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class SchoolChargeClientTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun establishesCookieSessionThroughSameOriginRedirect() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(302).addHeader("Location", server.url("/charge-app/"))
        )
        server.enqueue(MockResponse().setBody("ok"))
        server.enqueue(MockResponse().setBody("ok"))
        server.enqueue(
            MockResponse()
                .setBody(
                    """
                {"code":200,"map":{
                  "surplusCharge":"23.45",
                  "showData":{"电表总用电量":"88.8"},
                  "data":{"campus":"东校区","building":"1号楼","room":"502"}
                }}
                """
                        .trimIndent()
                )
        )
        val pacer = RequestPacer(perMinute = 600, clock = { 1L }, sleep = {})
        val client =
            SchoolChargeClient(
                baseUrl = server.url("/").toString().trimEnd('/'),
                token = "school-token",
                pacer = pacer,
                client = SchoolChargeClient.defaultClient(),
            )

        val snapshot = client.queryRoomSnapshot("campus", "building", "room")

        assertEquals(23.45, snapshot.reading.surplusCharge!!, 0.001)
        assertEquals("88.8", snapshot.reading.show["电表总用电量"])
        assertEquals("502", snapshot.roomName)
        val first = server.takeRequest()
        val second = server.takeRequest()
        val third = server.takeRequest()
        val fourth = server.takeRequest()
        assertEquals("/charge/feeitem/toAppitem", first.path.orEmpty().substringBefore('?'))
        assertEquals("/charge-app/", second.path)
        assertEquals("/charge/user/caslogin_userxx", third.path)
        assertEquals("/charge/feeitem/getThirdData", fourth.path)
    }

    @Test
    fun parsesTenDigitPasswordMapString() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(302).addHeader("Location", server.url("/charge-app/"))
        )
        server.enqueue(MockResponse().setBody("ok"))
        server.enqueue(MockResponse().setBody("ok"))
        server.enqueue(
            MockResponse()
                .setBody("""{"code":200,"data":{"passwordMap":{"uuid-4":"1459782630"}}}""")
        )
        val client =
            SchoolChargeClient(
                baseUrl = server.url("/").toString().trimEnd('/'),
                token = "school-token",
                pacer = RequestPacer(perMinute = 600, clock = { 1L }, sleep = {}),
                client = SchoolChargeClient.defaultClient(),
            )

        val passwordMap =
            client.getPasswordMap(
                orderId = "order-id",
                method = PaymentMethod(1, "卡账户", "CARDTSM", 0, false),
            )

        assertEquals("uuid-4", passwordMap.uuid)
        assertEquals(listOf(1, 4, 5, 9, 7, 8, 2, 6, 3, 0), passwordMap.keys)
    }

    @Test
    fun cancelsOrderWithJsonBody() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(302).addHeader("Location", server.url("/charge-app/"))
        )
        server.enqueue(MockResponse().setBody("ok"))
        server.enqueue(MockResponse().setBody("ok"))
        server.enqueue(MockResponse().setBody("""{"code":200,"msg":"success"}"""))
        val client =
            SchoolChargeClient(
                baseUrl = server.url("/").toString().trimEnd('/'),
                token = "school-token",
                pacer = RequestPacer(perMinute = 600, clock = { 1L }, sleep = {}),
                client = SchoolChargeClient.defaultClient(),
            )

        client.cancelOrder("order-id")

        server.takeRequest()
        server.takeRequest()
        server.takeRequest()
        val cancel = server.takeRequest()
        assertEquals("application/json", cancel.getHeader("Content-Type")?.substringBefore(';'))
        assertEquals("""{"orderid":"order-id"}""", cancel.body.readUtf8())
    }

    private fun localClient(): SchoolChargeClient =
        SchoolChargeClient(
            baseUrl = server.url("/").toString().trimEnd('/'),
            token = "synthetic-token",
            pacer = RequestPacer(perMinute = 600, clock = { 1L }, sleep = {}),
        )

    private fun establish() {
        server.enqueue(MockResponse().setBody("ok"))
        server.enqueue(MockResponse().setBody("ok"))
    }

    @Test
    fun financialPostIsNotReplayedOn503RetryAfterZero() = runTest {
        establish()
        server.enqueue(MockResponse().setResponseCode(503).addHeader("Retry-After", "0"))
        server.enqueue(
            MockResponse().setBody("""{"code":200,"data":{"orderid":"unexpected-replay"}}""")
        )
        val failure =
            runCatching {
                    localClient()
                        .createOrder(
                            409,
                            10.0,
                            """{"data":{"campus":"c","building":"b","room":"r"}}""",
                        )
                }
                .exceptionOrNull()
        org.junit.Assert.assertTrue(failure is com.micov.wxxyshall.domain.SchoolException)
        assertEquals(
            com.micov.wxxyshall.domain.SchoolErrorKind.PAYMENT_UNKNOWN,
            (failure as com.micov.wxxyshall.domain.SchoolException).kind,
        )
        assertEquals(3, server.requestCount)
    }

    @Test
    fun financialPostNeverFollows307() = runTest {
        establish()
        server.enqueue(MockResponse().setResponseCode(307).addHeader("Location", "/different-pay"))
        org.junit.Assert.assertTrue(
            runCatching { localClient().cancelOrder("synthetic-order") }.isFailure
        )
        assertEquals(3, server.requestCount)
    }

    @Test
    fun htmlMaintenancePageDoesNotInvalidateAuthentication() = runTest {
        establish()
        server.enqueue(MockResponse().setBody("<html>maintenance</html>"))
        establish()
        server.enqueue(MockResponse().setBody("<html>maintenance</html>"))
        val error = runCatching { localClient().listOrders(0) }.exceptionOrNull()
        assertEquals(
            com.micov.wxxyshall.domain.SchoolErrorKind.BAD_RESPONSE,
            (error as com.micov.wxxyshall.domain.SchoolException).kind,
        )
        assertEquals(6, server.requestCount)
    }

    @Test
    fun oversizedBodyIsRejectedWithoutRetry() = runTest {
        establish()
        server.enqueue(MockResponse().setBody("x".repeat(8 * 1024 * 1024 + 1)))
        val error = runCatching { localClient().listOrders(0) }.exceptionOrNull()
        assertEquals(
            com.micov.wxxyshall.domain.SchoolErrorKind.BAD_RESPONSE,
            (error as com.micov.wxxyshall.domain.SchoolException).kind,
        )
        assertEquals(3, server.requestCount)
    }

    @Test
    fun cancellationClosesAnInFlightResponseBody() = runTest {
        establish()
        server.enqueue(
            MockResponse()
                .setBody("x".repeat(1000))
                .throttleBody(1, 5, java.util.concurrent.TimeUnit.SECONDS)
        )
        val http = SchoolChargeClient.defaultClient()
        val client =
            SchoolChargeClient(
                server.url("/").toString().trimEnd('/'),
                "synthetic-token",
                RequestPacer(perMinute = 600, clock = { 1L }, sleep = {}),
                http,
            )
        val job = launch { client.listOrders(0) }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            repeat(3) {
                org.junit.Assert.assertNotNull(
                    server.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS)
                )
            }
        }
        job.cancel()
        job.join()
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            kotlinx.coroutines.withTimeout(5000) {
                while (http.dispatcher.runningCallsCount() != 0) kotlinx.coroutines.delay(10)
            }
        }
    }

    @Test
    fun expiredChargeCookieIsRenewedOnceWithoutReplacingOAuthToken() = runTest {
        establish()
        server.enqueue(MockResponse().setBody("<html>charge session expired</html>"))
        establish()
        server.enqueue(MockResponse().setBody("""{"code":200,"orderList":[]}"""))
        assertEquals(
            emptyList<com.micov.wxxyshall.domain.RechargeOrder>(),
            localClient().listOrders(0),
        )
        assertEquals(6, server.requestCount)
        repeat(6) {
            assertEquals("bearer synthetic-token", server.takeRequest().getHeader("synjones-auth"))
        }
    }

    @Test
    fun establishFailureTriggersShortCooldownThenRecovers() = runTest {
        server.enqueue(MockResponse().setResponseCode(504).addHeader("Retry-After", "0"))
        server.enqueue(MockResponse().setResponseCode(504).addHeader("Retry-After", "0"))
        establish()
        server.enqueue(MockResponse().setBody("""{"code":200,"orderList":[]}"""))
        var nowNanos = 1_000_000_000L
        val client =
            SchoolChargeClient(
                baseUrl = server.url("/").toString().trimEnd('/'),
                token = "synthetic-token",
                pacer = RequestPacer(perMinute = 600, clock = { 1L }, sleep = {}),
                clockNanos = { nowNanos },
                establishCooldownNanos = 15_000_000_000L,
            )

        val firstError = runCatching { client.listOrders(0) }.exceptionOrNull()
        assertEquals(
            com.micov.wxxyshall.domain.SchoolErrorKind.UNAVAILABLE,
            (firstError as com.micov.wxxyshall.domain.SchoolException).kind,
        )
        assertEquals(2, server.requestCount)

        // Within cooldown window: fails fast without hitting upstream again.
        nowNanos += 5_000_000_000L
        val secondError = runCatching { client.listOrders(0) }.exceptionOrNull()
        assertEquals(
            com.micov.wxxyshall.domain.SchoolErrorKind.UNAVAILABLE,
            (secondError as com.micov.wxxyshall.domain.SchoolException).kind,
        )
        assertEquals(2, server.requestCount)

        // After cooldown expires: establishes session and succeeds.
        nowNanos += 15_000_000_000L
        assertEquals(emptyList<com.micov.wxxyshall.domain.RechargeOrder>(), client.listOrders(0))
        assertEquals(5, server.requestCount)
    }
}
