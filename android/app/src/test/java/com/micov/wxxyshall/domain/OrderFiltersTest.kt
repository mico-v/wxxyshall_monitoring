package com.micov.wxxyshall.domain

import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OrderFiltersTest {
    private val zone = ZoneId.of("Asia/Shanghai")

    @Test
    fun parsesSchoolDateTime() {
        assertEquals(
            1_764_391_800_000L,
            parseOrderDateMillis("2025-11-29 12:50:00", zone),
        )
    }

    @Test
    fun filtersByRoomAndTimeThenSortsNewestFirst() {
        val orders = listOf(
            order(
                id = "old",
                room = "501",
                date = "2025-10-01 08:00:00",
            ),
            order(
                id = "latest",
                room = "501",
                date = "2025-11-28 08:00:00",
            ),
            order(
                id = "other-room",
                room = "502",
                date = "2025-11-28 09:00:00",
            ),
        )

        val result = filterOrders(
            orders = orders,
            roomKey = "北区|1号楼|501",
            days = 7,
            nowMillis = parseOrderDateMillis("2025-11-29 12:00:00", zone)!!,
            zoneId = zone,
        )

        assertEquals(listOf("latest"), result.map(RechargeOrder::orderId))
    }

    @Test
    fun buildsRoomOptionsFromStructuredOrdersOnly() {
        val options = orderRoomOptions(
            listOf(
                order("one", "501", "2025-11-28 08:00:00"),
                order("duplicate", "501", "2025-11-27 08:00:00"),
                order("two", "502", "2025-11-28 08:00:00"),
                order("unknown", "", "2025-11-28 08:00:00").copy(room = null),
            ),
        )

        assertEquals(
            listOf("北区 1号楼 501", "北区 1号楼 502"),
            options.map(OrderRoomOption::label),
        )
    }

    @Test
    fun returnsNullForUnknownDateFormat() {
        assertNull(parseOrderDateMillis("not-a-date", zone))
    }

    private fun order(id: String, room: String, date: String): RechargeOrder =
        RechargeOrder(
            orderId = id,
            tranAmount = 10.0,
            actualAmount = 10.0,
            status = 1,
            commitDate = date,
            successDate = date,
            payExpireDate = "",
            payId = 1,
            abstracts = "宿舍购电",
            feeItemId = 409,
            room = if (room.isBlank()) {
                null
            } else {
                OrderRoom("北区", "1号楼", room)
            },
        )
}
