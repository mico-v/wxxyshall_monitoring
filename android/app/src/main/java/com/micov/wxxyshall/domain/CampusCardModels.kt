package com.micov.wxxyshall.domain

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlinx.serialization.Serializable

/**
 * Campus card data is read-only. Amounts are kept in cents to avoid floating point drift; only
 * masked card numbers are ever stored. Never add `remark`, `orderId`, `sno` or the full account.
 */
@Serializable data class CampusCardAccount(val name: String, val balanceCents: Long)

@Serializable
data class CampusCardItem(
    val name: String,
    val maskedAccount: String,
    val balanceCents: Long,
    val cardBalanceCents: Long,
    val pendingCents: Long,
    val debtCents: Long,
    val lost: Boolean,
    val frozen: Boolean,
    val accounts: List<CampusCardAccount> = emptyList(),
) {
    val abnormal: Boolean
        get() = lost || frozen

    val electronicCents: Long
        get() = accounts.sumOf { it.balanceCents }
}

@Serializable
data class CampusCardOverview(
    val cards: List<CampusCardItem>,
    val totalBalanceCents: Long,
    val totalDebtCents: Long,
    val fetchedAtMillis: Long = 0,
) {
    val primary: CampusCardItem?
        get() = cards.firstOrNull()

    val abnormal: Boolean
        get() = cards.any { it.abnormal }
}

@Serializable data class DailySpendingPoint(val date: String, val amountCents: Long)

@Serializable data class SpendingCategory(val typeId: String, val name: String, val amountCents: Long)

@Serializable
data class CampusCardMonthlySummary(
    val month: String,
    val incomeCents: Long,
    val expensesCents: Long,
    val daily: List<DailySpendingPoint>,
    val categories: List<SpendingCategory>,
    val fetchedAtMillis: Long = 0,
) {
    val netCents: Long
        get() = expensesCents - incomeCents

    val spendingDays: List<DailySpendingPoint>
        get() = daily.filter { it.amountCents > 0 }

    /** Average over days that already elapsed in the month, matching the school's bill page. */
    val dailyAverageCents: Long
        get() = if (daily.isEmpty()) 0 else daily.sumOf { it.amountCents } / daily.size

    val peakDay: DailySpendingPoint?
        get() = daily.filter { it.amountCents > 0 }.maxByOrNull { it.amountCents }
}

@Serializable
enum class TransactionDirection {
    INCOME,
    EXPENSE,
}

@Serializable
data class CampusCardTransaction(
    val time: String,
    val amountCents: Long,
    val direction: TransactionDirection,
    val typeId: String,
    val typeLabel: String,
    val merchant: String,
) {
    val signedCents: Long
        get() = if (direction == TransactionDirection.INCOME) amountCents else -amountCents

    val date: String
        get() = time.take(10)

    val clock: String
        get() = time.drop(11).take(5)
}

@Serializable
data class CampusCardTransactionPage(
    val current: Int,
    val size: Int,
    val pages: Int,
    val total: Int,
    val records: List<CampusCardTransaction>,
) {
    val hasPrevious: Boolean
        get() = current > 1

    val hasNext: Boolean
        get() = current < pages
}

/** Server-side filters for the transaction list. All fields are optional. */
@Serializable
data class TransactionQueryFilter(
    val typeId: String? = null,
    val day: String? = null,
    val keyword: String = "",
    val sortByAmountDesc: Boolean = false,
) {
    val isDefault: Boolean
        get() = typeId == null && day == null && keyword.isBlank() && !sortByAmountDesc
}

/** The school configures one of three ecard balance formulas; it currently uses type 0. */
enum class CardBalanceFormula {
    TYPE_0,
    TYPE_1,
    TYPE_2,
}

private val DAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)
private val MONTH_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM", Locale.US)

fun YearMonth.monthKey(): String = format(MONTH_FORMAT)

fun parseMonthKey(value: String): YearMonth? =
    runCatching { YearMonth.parse(value, MONTH_FORMAT) }.getOrNull()

/** Returns `timeFrom` / `timeTo` for a whole month, e.g. `2024-02-01 00:00:00`..`2024-02-29 23:59:59`. */
fun monthBounds(month: YearMonth): Pair<String, String> =
    "${month.atDay(1).format(DAY_FORMAT)} 00:00:00" to
        "${month.atEndOfMonth().format(DAY_FORMAT)} 23:59:59"

fun dayBounds(day: String): Pair<String, String>? {
    val date = runCatching { LocalDate.parse(day, DAY_FORMAT) }.getOrNull() ?: return null
    val text = date.format(DAY_FORMAT)
    return "$text 00:00:00" to "$text 23:59:59"
}

/**
 * The school pre-fills the current month with zero days in the future; drop them so averages and
 * the chart only cover elapsed days. Past months stay complete.
 */
fun visibleDaily(points: List<DailySpendingPoint>, today: LocalDate): List<DailySpendingPoint> {
    val todayText = today.format(DAY_FORMAT)
    return points
        .filter { it.date.length == 10 && it.date <= todayText }
        .sortedBy { it.date }
}

/** Keeps only the last four characters, so even an unmasked account is never shown or cached. */
fun maskCardAccount(account: String): String {
    val visible = account.trim().filter { it != '*' }.takeLast(4)
    return if (visible.isEmpty()) "" else "**** $visible"
}

fun computeCardBalance(
    formula: CardBalanceFormula,
    dbBalanceCents: Long,
    unsettleCents: Long,
    accountsCents: Long,
): Long =
    when (formula) {
        CardBalanceFormula.TYPE_0 -> dbBalanceCents + unsettleCents + accountsCents
        CardBalanceFormula.TYPE_1 -> accountsCents
        CardBalanceFormula.TYPE_2 -> dbBalanceCents + unsettleCents
    }

/** A negative `debitamt` is not a debt; only positive values are shown as amount owed. */
fun debtFromDebit(debitCents: Long): Long = debitCents.coerceAtLeast(0)

fun transactionTypeLabel(consumeTypeName: String?, typeId: String, direction: TransactionDirection): String {
    consumeTypeName?.trim()?.takeIf { it.isNotEmpty() && it != "null" }?.let { return it }
    return when (typeId.trim()) {
        "1" -> "消费"
        "2" -> "充值"
        "3" -> "退款"
        "4" -> "二维码支付"
        "5" -> "补助"
        else -> if (direction == TransactionDirection.INCOME) "收入" else "支出"
    }
}

/** Meal period from `yyyy-MM-dd HH:mm:ss`, used only for expenses. */
fun mealLabel(time: String): String? {
    val hour = time.drop(11).take(2).toIntOrNull() ?: return null
    return when (hour) {
        in 0..9 -> "早餐"
        in 10..15 -> "午餐"
        in 16..20 -> "晚餐"
        in 21..23 -> "夜宵"
        else -> null
    }
}

/** `18` -> `¥0.18`, `-1200` -> `-¥12.00`; `signed` adds `+` for positive values. */
fun formatYuanFromCents(cents: Long, signed: Boolean = false): String {
    val sign =
        when {
            cents < 0 -> "-"
            signed && cents > 0 -> "+"
            else -> ""
        }
    val absolute = abs(cents)
    return String.format(Locale.US, "%s¥%d.%02d", sign, absolute / 100, absolute % 100)
}

/** Plain number without currency sign, e.g. `34.46`. */
fun formatCentsPlain(cents: Long): String {
    val absolute = abs(cents)
    val sign = if (cents < 0) "-" else ""
    return String.format(Locale.US, "%s%d.%02d", sign, absolute / 100, absolute % 100)
}
