package com.micov.wxxyshall.data.remote

import com.micov.wxxyshall.domain.CardBalanceFormula
import com.micov.wxxyshall.domain.SchoolErrorKind
import com.micov.wxxyshall.domain.SchoolException
import com.micov.wxxyshall.domain.TransactionDirection
import com.micov.wxxyshall.domain.TransactionQueryFilter
import com.micov.wxxyshall.domain.computeCardBalance
import com.micov.wxxyshall.domain.formatYuanFromCents
import com.micov.wxxyshall.domain.maskCardAccount
import com.micov.wxxyshall.domain.mealLabel
import com.micov.wxxyshall.domain.monthBounds
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class SchoolCardClientTest {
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

    private fun newClient(
        formula: CardBalanceFormula = CardBalanceFormula.TYPE_0,
        today: LocalDate = LocalDate.of(2026, 12, 13),
        delays: MutableList<Long> = mutableListOf(),
    ): SchoolCardClient =
        SchoolCardClient(
            baseUrl = server.url("/").toString().trimEnd('/'),
            token = "test-bearer-token",
            pacer = RequestPacer(perMinute = 600, clock = { 1L }, sleep = {}),
            client = SchoolCardClient.defaultClient(),
            formula = formula,
            today = { today },
            nowMillis = { 1_700_000_000_000L },
            retryDelay = { delays += it },
        )

    @Test
    fun queryCardParsesSanitizedFixtureAndUsesPlatformBearerHeader() = runTest {
        server.enqueue(MockResponse().setBody(QUERY_CARD_FIXTURE))
        val overview = newClient().queryCard()

        assertEquals(1, overview.cards.size)
        assertEquals(3446L, overview.totalBalanceCents)
        assertEquals("¥34.46", formatYuanFromCents(overview.totalBalanceCents))
        assertEquals(0L, overview.totalDebtCents)

        val card = overview.primary!!
        assertEquals("校园卡", card.name)
        assertEquals("**** 1234", card.maskedAccount)
        assertEquals(6916L, card.cardBalanceCents)
        assertEquals(-3970L, card.pendingCents)
        assertEquals(500L, card.electronicCents)
        assertFalse(card.abnormal)

        val recorded = server.takeRequest()
        assertEquals("/berserker-app/ykt/tsm/queryCard", recorded.requestUrl!!.encodedPath)
        assertEquals("h5", recorded.requestUrl!!.queryParameter("synAccessSource"))
        assertEquals("bearer test-bearer-token", recorded.getHeader("synjones-auth"))
        assertEquals("h5", recorded.getHeader("synAccessSource"))
        assertNull(recorded.getHeader("Authorization"))

        val serialized = Json.encodeToString(overview)
        assertFalse(serialized.contains("sno"))
        assertFalse(serialized.contains("202699881234"))
    }

    @Test
    fun balanceFormulasDebtAndAbnormalFlagsFollowSchoolContract() = runTest {
        assertEquals(3446L, computeCardBalance(CardBalanceFormula.TYPE_0, 6916, -3970, 500))
        assertEquals(500L, computeCardBalance(CardBalanceFormula.TYPE_1, 6916, -3970, 500))
        assertEquals(2946L, computeCardBalance(CardBalanceFormula.TYPE_2, 6916, -3970, 500))

        server.enqueue(
            MockResponse()
                .setBody(
                    """
                    {
                      "code": 200,
                      "data": {
                        "retcode": "0",
                        "card": [{
                          "cardname": "校园卡",
                          "account": "202699885678",
                          "db_balance": 1000,
                          "unsettle_amount": -200,
                          "debitamt": 350,
                          "lostflag": 1,
                          "freezeflag": 0,
                          "accinfo": [{"name": "电子账户", "balance": 400}]
                        }]
                      }
                    }
                    """
                        .trimIndent()
                )
        )
        val type2Overview = newClient(formula = CardBalanceFormula.TYPE_2).queryCard()
        val card = type2Overview.primary!!
        assertEquals("**** 5678", card.maskedAccount)
        assertEquals(800L, card.balanceCents)
        assertEquals(350L, card.debtCents)
        assertTrue(card.lost)
        assertFalse(card.frozen)
        assertTrue(card.abnormal)
    }

    @Test
    fun queryCardRetcodeFailureAndEmptyCardsAreHandledCleanly() = runTest {
        server.enqueue(
            MockResponse()
                .setBody("""{"code":200,"data":{"retcode":"99","errmsg":"卡库维护中"}}""")
        )
        val client = newClient()
        try {
            client.queryCard()
            fail("Expected SchoolException")
        } catch (error: SchoolException) {
            assertEquals(SchoolErrorKind.UNAVAILABLE, error.kind)
            assertEquals("卡库维护中", error.message)
        }

        server.enqueue(MockResponse().setBody("""{"code":200,"data":{"retcode":"0","card":[]}}"""))
        val empty = client.queryCard()
        assertTrue(empty.cards.isEmpty())
        assertEquals(0L, empty.totalBalanceCents)
    }

    @Test
    fun querySummaryRunsSeriallyTruncatesFutureDaysAndSortsCategories() = runTest {
        server.enqueue(MockResponse().setBody(TURNOVER_COUNT_FIXTURE))
        server.enqueue(MockResponse().setBody(TURNOVER_DAILY_FIXTURE))
        server.enqueue(MockResponse().setBody(TURNOVER_CATEGORIES_FIXTURE))

        val summary = newClient(today = LocalDate.of(2026, 12, 13)).querySummary(YearMonth.of(2026, 12))

        assertEquals("2026-12", summary.month)
        assertEquals(100L, summary.incomeCents)
        assertEquals(22715L, summary.expensesCents)
        assertEquals(22615L, summary.netCents)
        assertEquals(13, summary.daily.size)
        assertEquals("2026-12-01", summary.daily.first().date)
        assertEquals("2026-12-13", summary.daily.last().date)
        assertEquals(3650L, summary.peakDay?.amountCents)
        assertEquals(2, summary.categories.size)
        assertEquals("4", summary.categories[0].typeId)
        assertEquals(20200L, summary.categories[0].amountCents)
        assertEquals("1", summary.categories[1].typeId)
        assertEquals(2515L, summary.categories[1].amountCents)

        val req1 = server.takeRequest()
        val req2 = server.takeRequest()
        val req3 = server.takeRequest()
        assertEquals("/berserker-search/statistics/turnover/count", req1.requestUrl!!.encodedPath)
        assertEquals("2026-12-01 00:00:00", req1.requestUrl!!.queryParameter("timeFrom"))
        assertEquals("2026-12-31 23:59:59", req1.requestUrl!!.queryParameter("timeTo"))
        assertEquals("/berserker-search/statistics/turnover/sum/user", req2.requestUrl!!.encodedPath)
        assertEquals("2026-12", req2.requestUrl!!.queryParameter("dateStr"))
        assertEquals("2", req2.requestUrl!!.queryParameter("type"))
        assertEquals("/berserker-search/statistics/turnover", req3.requestUrl!!.encodedPath)
        assertEquals("2", req3.requestUrl!!.queryParameter("type"))
    }

    @Test
    fun listTransactionsParsesAmountsLabelsFiltersAndDropsRemark() = runTest {
        server.enqueue(MockResponse().setBody(TURNOVER_LIST_FIXTURE))
        val filter =
            TransactionQueryFilter(
                typeId = "1",
                day = "2026-12-12",
                keyword = "开水房",
                sortByAmountDesc = true,
            )
        val page =
            newClient().listTransactions(
                month = YearMonth.of(2026, 12),
                page = 1,
                size = 20,
                filter = filter,
            )

        assertEquals(1, page.current)
        assertEquals(3, page.pages)
        assertEquals(49, page.total)
        assertEquals(3, page.records.size)

        val first = page.records[0]
        assertEquals("2026-12-13 18:12:05", first.time)
        assertEquals(1200L, first.amountCents)
        assertEquals("-¥12.00", formatYuanFromCents(first.signedCents, signed = true))
        assertEquals(TransactionDirection.EXPENSE, first.direction)
        assertEquals("二维码支付", first.typeLabel)
        assertEquals("晚餐", mealLabel(first.time))

        val second = page.records[1]
        assertEquals(18L, second.amountCents)
        assertEquals("-¥0.18", formatYuanFromCents(second.signedCents, signed = true))
        assertEquals("消费", second.typeLabel)
        assertEquals("夜宵", mealLabel(second.time))

        val third = page.records[2]
        assertEquals(TransactionDirection.INCOME, third.direction)
        assertEquals("+¥1.00", formatYuanFromCents(third.signedCents, signed = true))
        assertEquals("误餐补助", third.typeLabel)

        val serialized = Json.encodeToString(page)
        assertFalse(serialized.contains("must-not-expose"))
        assertFalse(serialized.contains("remark"))
        assertFalse(serialized.contains("orderId"))

        val recorded = server.takeRequest()
        val url = recorded.requestUrl!!
        assertEquals("/berserker-search/search/personal/turnover", url.encodedPath)
        assertEquals("2026-12-12 00:00:00", url.queryParameter("timeFrom"))
        assertEquals("2026-12-12 23:59:59", url.queryParameter("timeTo"))
        assertEquals("1", url.queryParameter("typeId"))
        assertEquals("开水房", url.queryParameter("info"))
        assertEquals("tranamt", url.queryParameter("sortFields"))
        assertEquals("desc", url.queryParameter("sortType"))
    }

    @Test
    fun authCodesThrowAuthWithoutRetryWhileGatewayTimeoutRetriesAsUnavailable() = runTest {
        val delays = mutableListOf<Long>()
        val client = newClient(delays = delays)

        server.enqueue(MockResponse().setResponseCode(401))
        try {
            client.queryCard()
            fail("Expected AUTH on 401")
        } catch (error: SchoolException) {
            assertEquals(SchoolErrorKind.AUTH, error.kind)
        }
        assertTrue(delays.isEmpty())

        server.enqueue(MockResponse().setBody("""{"code":1001,"msg":"token expired"}"""))
        try {
            client.queryCard()
            fail("Expected AUTH on body code 1001")
        } catch (error: SchoolException) {
            assertEquals(SchoolErrorKind.AUTH, error.kind)
        }
        assertTrue(delays.isEmpty())

        // Transient 504s retry up to 3 attempts and never report AUTH.
        server.enqueue(MockResponse().setResponseCode(504))
        server.enqueue(MockResponse().setResponseCode(504))
        server.enqueue(MockResponse().setResponseCode(504))
        try {
            client.queryCard()
            fail("Expected UNAVAILABLE on triple 504")
        } catch (error: SchoolException) {
            assertEquals(SchoolErrorKind.UNAVAILABLE, error.kind)
        }
        assertEquals(2, delays.size)

        // Recovery on 2nd attempt succeeds.
        delays.clear()
        server.enqueue(MockResponse().setResponseCode(502).addHeader("Retry-After", "2"))
        server.enqueue(MockResponse().setBody(QUERY_CARD_FIXTURE))
        val recovered = client.queryCard()
        assertEquals(3446L, recovered.totalBalanceCents)
        assertEquals(listOf(2_000L), delays)
    }

    @Test
    fun pureDomainHelpersCoverMonthBoundsMaskingAndMealPeriods() {
        assertEquals(
            "2026-01-01 00:00:00" to "2026-01-31 23:59:59",
            monthBounds(YearMonth.of(2026, 1)),
        )
        assertEquals(
            "2024-02-01 00:00:00" to "2024-02-29 23:59:59",
            monthBounds(YearMonth.of(2024, 2)),
        )
        assertEquals(
            "2026-02-01 00:00:00" to "2026-02-28 23:59:59",
            monthBounds(YearMonth.of(2026, 2)),
        )
        assertEquals(
            "2026-12-01 00:00:00" to "2026-12-31 23:59:59",
            monthBounds(YearMonth.of(2026, 12)),
        )

        assertEquals("**** 1234", maskCardAccount("******1234"))
        assertEquals("**** 7890", maskCardAccount("202612347890"))
        assertEquals("", maskCardAccount("******"))

        assertEquals("早餐", mealLabel("2026-12-13 07:30:00"))
        assertEquals("午餐", mealLabel("2026-12-13 12:05:00"))
        assertEquals("晚餐", mealLabel("2026-12-13 18:12:05"))
        assertEquals("夜宵", mealLabel("2026-12-13 22:26:34"))

        assertEquals("¥0.18", formatYuanFromCents(18))
        assertEquals("-¥0.18", formatYuanFromCents(-18))
        assertEquals("+¥1.00", formatYuanFromCents(100, signed = true))
    }

    companion object {
        private val QUERY_CARD_FIXTURE =
            """
            {
              "code": 200,
              "msg": "操作成功",
              "data": {
                "retcode": "0",
                "card": [
                  {
                    "cardname": "校园卡",
                    "account": "202699881234",
                    "sno": "secret-sno-123",
                    "db_balance": 6916,
                    "unsettle_amount": -3970,
                    "debitamt": -5,
                    "lostflag": 0,
                    "freezeflag": 0,
                    "accinfo": [
                      {
                        "name": "电子账户",
                        "type": "9",
                        "balance": 500
                      }
                    ]
                  }
                ]
              }
            }
            """
                .trimIndent()

        private val TURNOVER_COUNT_FIXTURE =
            """
            {
              "code": 200,
              "success": true,
              "data": {
                "income": 100,
                "expenses": 22715
              },
              "msg": "操作成功"
            }
            """
                .trimIndent()

        private val TURNOVER_DAILY_FIXTURE =
            """
            {
              "code": 200,
              "success": true,
              "data": {
                "2026-12-13": 3650,
                "2026-12-01": 1909,
                "2026-12-02": 2630,
                "2026-12-03": 2360,
                "2026-12-04": 1470,
                "2026-12-05": 800,
                "2026-12-06": 2579,
                "2026-12-07": 200,
                "2026-12-08": 1698,
                "2026-12-09": 850,
                "2026-12-10": 3116,
                "2026-12-11": 1000,
                "2026-12-12": 2362,
                "2026-12-14": 0,
                "2026-12-15": 0,
                "2026-12-31": 0
              },
              "msg": "操作成功"
            }
            """
                .trimIndent()

        private val TURNOVER_CATEGORIES_FIXTURE =
            """
            {
              "code": 200,
              "success": true,
              "data": [
                {
                  "turnoverType": "消费",
                  "amount": 2515,
                  "typeId": "1",
                  "icon": "consume",
                  "nameEn": null
                },
                {
                  "turnoverType": "二维码支付",
                  "amount": 20200,
                  "typeId": "4",
                  "icon": "qrCode-payment",
                  "nameEn": null
                }
              ],
              "msg": "操作成功"
            }
            """
                .trimIndent()

        private val TURNOVER_LIST_FIXTURE =
            """
            {
              "code": 200,
              "success": true,
              "data": {
                "current": 1,
                "size": 20,
                "pages": 3,
                "total": 49,
                "records": [
                  {
                    "orderId": "secret-order-1",
                    "jndatetimeStr": "2026-12-13 18:12:03",
                    "effectdateStr": "2026-12-13 18:12:05",
                    "tranamt": 1200,
                    "feeAmt": 0,
                    "typeId": "4",
                    "typeFrom": "2",
                    "resume": "示例食堂-支付宝缴费",
                    "remark": "must-not-expose-1",
                    "consumeTypeName": null
                  },
                  {
                    "orderId": "secret-order-2",
                    "jndatetimeStr": "2026-12-12 22:26:34",
                    "effectdateStr": "",
                    "tranamt": 18,
                    "feeAmt": 0,
                    "typeId": "1",
                    "typeFrom": "2",
                    "resume": "示例开水房-代扣代缴",
                    "remark": "must-not-expose-2",
                    "consumeTypeName": null
                  },
                  {
                    "orderId": "secret-order-3",
                    "jndatetimeStr": "2026-12-01 08:00:00",
                    "effectdateStr": "2026-12-01 08:00:01",
                    "tranamt": 100,
                    "feeAmt": 0,
                    "typeId": "2",
                    "typeFrom": "1",
                    "resume": "示例充值",
                    "remark": "must-not-expose-3",
                    "consumeTypeName": "误餐补助"
                  }
                ]
              },
              "msg": "操作成功"
            }
            """
                .trimIndent()
    }
}
