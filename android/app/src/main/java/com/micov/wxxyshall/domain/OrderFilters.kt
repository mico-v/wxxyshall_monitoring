package com.micov.wxxyshall.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class OrderRoomOption(
    val key: String,
    val label: String,
)

private val ORDER_DATE_TIME_FORMATTERS = listOf(
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
    DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss"),
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
    DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm"),
    DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"),
)

private val ORDER_DATE_FORMATTERS = listOf(
    DateTimeFormatter.ISO_LOCAL_DATE,
    DateTimeFormatter.ofPattern("yyyy/MM/dd"),
)

fun orderRoomOption(order: RechargeOrder): OrderRoomOption? {
    val room = order.room ?: return null
    if (room.room.isBlank()) return null
    return OrderRoomOption(
        key = listOf(room.campus, room.building, room.room).joinToString("|"),
        label = listOf(room.campus, room.building, room.room)
            .filter(String::isNotBlank)
            .joinToString(" "),
    )
}

fun orderRoomOptions(orders: List<RechargeOrder>): List<OrderRoomOption> =
    orders.mapNotNull(::orderRoomOption)
        .distinctBy(OrderRoomOption::key)
        .sortedBy(OrderRoomOption::label)

fun RechargeOrder.effectiveOrderEpochMillis(zoneId: ZoneId = ZoneId.systemDefault()): Long? =
    parseOrderDateMillis(successDate, zoneId)
        ?: parseOrderDateMillis(commitDate, zoneId)

fun filterOrders(
    orders: List<RechargeOrder>,
    roomKey: String?,
    days: Int,
    nowMillis: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): List<RechargeOrder> {
    val cutoff = if (days > 0) nowMillis - days * 86_400_000L else null
    return orders.asSequence()
        .filter { roomKey == null || orderRoomOption(it)?.key == roomKey }
        .map { order -> order to order.effectiveOrderEpochMillis(zoneId) }
        .filter { (_, epochMillis) ->
            cutoff == null || (epochMillis != null && epochMillis >= cutoff)
        }
        .sortedWith(
            compareByDescending<Pair<RechargeOrder, Long?>> { it.second ?: Long.MIN_VALUE }
                .thenByDescending { it.first.commitDate },
        )
        .map { it.first }
        .toList()
}

fun parseOrderDateMillis(value: String, zoneId: ZoneId = ZoneId.systemDefault()): Long? {
    val normalized = value.trim()
    if (normalized.isBlank()) return null
    normalized.toLongOrNull()?.let { numeric ->
        return if (numeric < 10_000_000_000L) numeric * 1_000L else numeric
    }
    runCatching { Instant.parse(normalized) }
        .getOrNull()
        ?.let { return it.toEpochMilli() }
    ORDER_DATE_TIME_FORMATTERS.forEach { formatter ->
        runCatching { LocalDateTime.parse(normalized, formatter) }
            .getOrNull()
            ?.let { return it.atZone(zoneId).toInstant().toEpochMilli() }
    }
    ORDER_DATE_FORMATTERS.forEach { formatter ->
        runCatching { LocalDate.parse(normalized, formatter) }
            .getOrNull()
            ?.let { return it.atStartOfDay(zoneId).toInstant().toEpochMilli() }
    }
    return null
}
