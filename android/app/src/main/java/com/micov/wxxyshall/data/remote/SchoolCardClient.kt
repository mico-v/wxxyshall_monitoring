package com.micov.wxxyshall.data.remote

import com.micov.wxxyshall.domain.CampusCardAccount
import com.micov.wxxyshall.domain.CampusCardItem
import com.micov.wxxyshall.domain.CampusCardMonthlySummary
import com.micov.wxxyshall.domain.CampusCardOverview
import com.micov.wxxyshall.domain.CampusCardTransaction
import com.micov.wxxyshall.domain.CampusCardTransactionPage
import com.micov.wxxyshall.domain.CardBalanceFormula
import com.micov.wxxyshall.domain.DEFAULT_BASE_URL
import com.micov.wxxyshall.domain.DailySpendingPoint
import com.micov.wxxyshall.domain.SchoolErrorKind
import com.micov.wxxyshall.domain.SchoolException
import com.micov.wxxyshall.domain.SpendingCategory
import com.micov.wxxyshall.domain.TransactionDirection
import com.micov.wxxyshall.domain.TransactionQueryFilter
import com.micov.wxxyshall.domain.computeCardBalance
import com.micov.wxxyshall.domain.dayBounds
import com.micov.wxxyshall.domain.debtFromDebit
import com.micov.wxxyshall.domain.maskCardAccount
import com.micov.wxxyshall.domain.monthBounds
import com.micov.wxxyshall.domain.monthKey
import com.micov.wxxyshall.domain.transactionTypeLabel
import com.micov.wxxyshall.domain.visibleDaily
import java.io.IOException
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToLong
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

private const val MAX_CARD_RESPONSE_BYTES = 8 * 1024 * 1024
private const val CARD_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 13; Pixel 5) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
private val CARD_AUTH_CODES = setOf(401, 403, 1001)
private val CARD_RETRY_HTTP = setOf(408, 429, 500, 502, 503, 504)

internal const val CARD_PATH_QUERY = "/berserker-app/ykt/tsm/queryCard"
internal const val CARD_PATH_COUNT = "/berserker-search/statistics/turnover/count"
internal const val CARD_PATH_DAILY = "/berserker-search/statistics/turnover/sum/user"
internal const val CARD_PATH_CATEGORIES = "/berserker-search/statistics/turnover"
internal const val CARD_PATH_TRANSACTIONS = "/berserker-search/search/personal/turnover"

/**
 * Read-only client for the campus card platform API (`synjones-auth` bearer token).
 *
 * Only balance, monthly statistics and the transaction list are exposed. Recharge, payment,
 * lost/freeze, password, card binding and identity lookups are intentionally not implemented.
 * Requests run serially through the shared [RequestPacer].
 */
class SchoolCardClient(
    baseUrl: String = DEFAULT_BASE_URL,
    private val token: String,
    private val pacer: RequestPacer,
    private val client: OkHttpClient = defaultClient(),
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val formula: CardBalanceFormula = CardBalanceFormula.TYPE_0,
    private val today: () -> LocalDate = { LocalDate.now() },
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
    private val retryDelay: suspend (Long) -> Unit = { delay(it) },
) {
    private val baseUrl = baseUrl.trimEnd('/').toHttpUrl()

    suspend fun queryCard(): CampusCardOverview {
        val data = getData(CARD_PATH_QUERY, emptyMap()) as? JsonObject
        if (data == null) return CampusCardOverview(emptyList(), 0, 0, nowMillis())
        val retcode = data.string("retcode")
        if (retcode.isNotEmpty() && retcode != "0") {
            throw SchoolException(
                SchoolErrorKind.UNAVAILABLE,
                data.string("errmsg").ifBlank { "校园卡查询失败（retcode=$retcode）" },
            )
        }
        val cards =
            data.array("card").mapNotNull { element ->
                val raw = element as? JsonObject ?: return@mapNotNull null
                val accounts =
                    raw.array("accinfo").mapNotNull { item ->
                        val account = item as? JsonObject ?: return@mapNotNull null
                        CampusCardAccount(
                            name = account.string("name").ifBlank { "电子账户" },
                            balanceCents = account.cents("balance"),
                        )
                    }
                val cardBalance = raw.cents("db_balance")
                val pending = raw.cents("unsettle_amount")
                CampusCardItem(
                    name = raw.string("cardname").ifBlank { "校园卡" },
                    maskedAccount = maskCardAccount(raw.string("account")),
                    balanceCents =
                        computeCardBalance(
                            formula,
                            cardBalance,
                            pending,
                            accounts.sumOf { it.balanceCents },
                        ),
                    cardBalanceCents = cardBalance,
                    pendingCents = pending,
                    debtCents = debtFromDebit(raw.cents("debitamt")),
                    lost = raw.int("lostflag") == 1,
                    frozen = raw.int("freezeflag") == 1,
                    accounts = accounts,
                )
            }
        return CampusCardOverview(
            cards = cards,
            totalBalanceCents = cards.sumOf { it.balanceCents },
            totalDebtCents = cards.sumOf { it.debtCents },
            fetchedAtMillis = nowMillis(),
        )
    }

    /** Three serial requests: totals, daily spending and categories for [month]. */
    suspend fun querySummary(month: YearMonth): CampusCardMonthlySummary {
        val (from, to) = monthBounds(month)
        val range = mapOf("timeFrom" to from, "timeTo" to to)
        val totals = getData(CARD_PATH_COUNT, range) as? JsonObject
        val dailyRaw =
            getData(
                CARD_PATH_DAILY,
                mapOf(
                    "dateStr" to month.monthKey(),
                    "dateType" to "month",
                    "statisticsDateStr" to "day",
                    "type" to "2",
                ),
            ) as? JsonObject
        val categoriesRaw = getData(CARD_PATH_CATEGORIES, range + ("type" to "2"))
        val daily =
            visibleDaily(
                dailyRaw.orEmpty().map { (date, value) ->
                    DailySpendingPoint(date.trim(), value.centsOrZero())
                },
                today(),
            )
        val categories =
            (categoriesRaw as? JsonArray)
                .orEmpty()
                .mapNotNull { element ->
                    val raw = element as? JsonObject ?: return@mapNotNull null
                    SpendingCategory(
                        typeId = raw.string("typeId"),
                        name = raw.string("turnoverType").ifBlank { "其他" },
                        amountCents = raw.cents("amount"),
                    )
                }
                .filter { it.amountCents > 0 }
                .sortedByDescending { it.amountCents }
        return CampusCardMonthlySummary(
            month = month.monthKey(),
            incomeCents = totals?.cents("income") ?: 0,
            expensesCents = totals?.cents("expenses") ?: 0,
            daily = daily,
            categories = categories,
            fetchedAtMillis = nowMillis(),
        )
    }

    suspend fun listTransactions(
        month: YearMonth,
        page: Int = 1,
        size: Int = DEFAULT_PAGE_SIZE,
        filter: TransactionQueryFilter = TransactionQueryFilter(),
    ): CampusCardTransactionPage {
        val safePage = page.coerceAtLeast(1)
        val safeSize = size.coerceIn(1, 50)
        val (from, to) = filter.day?.let(::dayBounds) ?: monthBounds(month)
        val query =
            buildMap {
                put("size", safeSize.toString())
                put("current", safePage.toString())
                put("timeFrom", from)
                put("timeTo", to)
                filter.typeId?.takeIf { it.isNotBlank() }?.let { put("typeId", it) }
                filter.keyword.trim().takeIf { it.isNotEmpty() }?.let { put("info", it.take(40)) }
                if (filter.sortByAmountDesc) {
                    put("sortFields", "tranamt")
                    put("sortType", "desc")
                }
            }
        val data = getData(CARD_PATH_TRANSACTIONS, query) as? JsonObject
        val records =
            data?.array("records").orEmpty().mapNotNull { element ->
                val raw = element as? JsonObject ?: return@mapNotNull null
                val direction =
                    if (raw.int("typeFrom") == 1) TransactionDirection.INCOME
                    else TransactionDirection.EXPENSE
                val typeId = raw.string("typeId")
                CampusCardTransaction(
                    time = raw.string("effectdateStr").ifBlank { raw.string("jndatetimeStr") },
                    amountCents = kotlin.math.abs(raw.cents("tranamt")),
                    direction = direction,
                    typeId = typeId,
                    typeLabel = transactionTypeLabel(raw.string("consumeTypeName"), typeId, direction),
                    merchant = raw.string("resume").ifBlank { "未知商户" },
                )
            }
        return CampusCardTransactionPage(
            current = data?.int("current") ?: safePage,
            size = data?.int("size") ?: safeSize,
            pages = data?.int("pages") ?: if (records.isEmpty()) 0 else 1,
            total = data?.int("total") ?: records.size,
            records = records,
        )
    }

    /** Returns the `data` member of a successful `{code: 200}` envelope. */
    private suspend fun getData(path: String, query: Map<String, String>): JsonElement? {
        val body = execute(path, query)
        val root =
            runCatching { json.parseToJsonElement(body) as JsonObject }
                .getOrElse { throw SchoolException(SchoolErrorKind.BAD_RESPONSE, "校园卡接口返回了无法解析的数据") }
        val code = root.int("code")
        if (code != null && code in CARD_AUTH_CODES) {
            throw SchoolException(SchoolErrorKind.AUTH, "学校登录已失效，请重新登录")
        }
        if (code != 200) {
            throw SchoolException(
                SchoolErrorKind.UNAVAILABLE,
                root.string("msg").ifBlank { root.string("message") }.ifBlank { "校园卡接口返回 code=$code" },
            )
        }
        return root["data"]?.takeUnless { it is JsonNull }
    }

    private suspend fun execute(path: String, query: Map<String, String>): String =
        withContext(Dispatchers.IO) {
            withNetworkDeadline {
                var lastError: SchoolException? = null
                repeat(MAX_ATTEMPTS) { attempt ->
                    coroutineContext.ensureActive()
                    var retryAfterMillis: Long? = null
                    try {
                        pacer.await()
                        val response =
                            client.newCall(request(path, query)).awaitLimited(MAX_CARD_RESPONSE_BYTES)
                        when {
                            response.code == 401 || response.code == 403 ->
                                throw SchoolException(SchoolErrorKind.AUTH, "学校登录已失效，请重新登录")
                            response.code in CARD_RETRY_HTTP -> {
                                lastError =
                                    SchoolException(
                                        SchoolErrorKind.UNAVAILABLE,
                                        "校园卡接口暂时不可用（HTTP ${response.code}）",
                                    )
                                retryAfterMillis = retryAfterDelay(response.header("Retry-After"))
                            }
                            !response.isSuccessful ->
                                throw SchoolException(
                                    SchoolErrorKind.UNAVAILABLE,
                                    "校园卡接口 HTTP ${response.code}",
                                )
                            else -> return@withNetworkDeadline response.body
                        }
                    } catch (error: IOException) {
                        lastError =
                            SchoolException(
                                SchoolErrorKind.UNAVAILABLE,
                                "网络错误: ${error.message.orEmpty()}",
                                error,
                            )
                    }
                    if (attempt < MAX_ATTEMPTS - 1) {
                        retryDelay(retryAfterMillis ?: (1_500L * (1L shl attempt) + Random.nextLong(250)))
                    }
                }
                throw lastError ?: SchoolException(SchoolErrorKind.UNAVAILABLE, "校园卡请求失败")
            }
        }

    private fun request(path: String, query: Map<String, String>): Request {
        val url: HttpUrl =
            baseUrl
                .newBuilder()
                .encodedPath(path)
                .apply {
                    query.forEach { (key, value) -> addQueryParameter(key, value) }
                    addQueryParameter("synAccessSource", "h5")
                }
                .build()
        return Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json, text/plain, */*")
            .header("User-Agent", CARD_USER_AGENT)
            .header("synjones-auth", "bearer $token")
            .header("synAccessSource", "h5")
            .build()
    }

    private fun retryAfterDelay(header: String?): Long? {
        if (header == null) return null
        val seconds =
            header.trim().toLongOrNull()
                ?: runCatching {
                        (java.time.ZonedDateTime.parse(
                                header,
                                java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME,
                            )
                            .toInstant()
                            .toEpochMilli() - System.currentTimeMillis()) / 1000
                    }
                    .getOrNull()
                ?: return null
        return seconds.coerceIn(0, 90) * 1000
    }

    private fun JsonObject.string(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeUnless { it == "null" }.orEmpty()

    private fun JsonObject.int(key: String): Int? {
        val primitive = this[key] as? JsonPrimitive ?: return null
        return primitive.intOrNull ?: primitive.contentOrNull?.trim()?.toDoubleOrNull()?.toInt()
    }

    private fun JsonObject.array(key: String): List<JsonElement> = (this[key] as? JsonArray).orEmpty()

    private fun JsonObject.cents(key: String): Long = this[key]?.centsOrZero() ?: 0

    private fun JsonElement.centsOrZero(): Long {
        val primitive = this as? JsonPrimitive ?: return 0
        return primitive.doubleOrNull?.roundToLong()
            ?: primitive.contentOrNull?.trim()?.toDoubleOrNull()?.roundToLong()
            ?: 0
    }

    companion object {
        const val DEFAULT_PAGE_SIZE = 20
        private const val MAX_ATTEMPTS = 3

        fun defaultClient(): OkHttpClient =
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .callTimeout(35, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .followRedirects(false)
                .followSslRedirects(false)
                .build()
    }
}
