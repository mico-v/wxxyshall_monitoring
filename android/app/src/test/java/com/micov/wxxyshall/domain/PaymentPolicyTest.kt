package com.micov.wxxyshall.domain

import org.junit.Assert.*
import org.junit.Test

class PaymentPolicyTest {
    private val payment =
        PendingPayment(
            "order",
            "c|b|r",
            "示例宿舍",
            10.0,
            PaymentMethod(1, "卡", "CARDTSM", 0, false),
            PaymentStage.CREATED,
            Long.MAX_VALUE,
            ownerAccount = "test-account",
            campus = "c",
            building = "b",
            room = "r",
            campusName = "校区",
            buildingName = "楼栋",
            roomName = "501",
        )
    private val order =
        RechargeOrder(
            "order",
            10.0,
            null,
            0,
            "",
            "",
            "",
            1,
            "501",
            409,
            OrderRoom("校区", "楼栋", "501", "c", "b", "r"),
        )

    @Test
    fun requiresCompleteRoomHierarchy() {
        assertTrue(matchesPaymentOrder(order, payment))
        assertFalse(
            matchesPaymentOrder(order.copy(room = order.room!!.copy(buildingId = "other")), payment)
        )
        assertFalse(
            matchesPaymentOrder(order.copy(room = order.room!!.copy(campusId = "other")), payment)
        )
        assertFalse(
            matchesPaymentOrder(order.copy(room = order.room!!.copy(roomId = "other")), payment)
        )
    }

    @Test
    fun onlyExactSnapshotNamesCanReplaceMissingIds() {
        assertTrue(matchesPaymentOrder(order.copy(room = OrderRoom("校区", "楼栋", "501")), payment))
        assertFalse(matchesPaymentOrder(order.copy(room = OrderRoom("别的校区", "楼栋", "501")), payment))
        assertFalse(matchesPaymentOrder(order.copy(room = OrderRoom("", "", "501")), payment))
    }

    @Test
    fun rejectsDifferentAmountOrderAndFeeItem() {
        assertFalse(matchesPaymentOrder(order.copy(tranAmount = 11.0), payment))
        assertFalse(matchesPaymentOrder(order.copy(tranAmount = Double.NaN), payment))
        assertFalse(matchesPaymentOrder(order.copy(orderId = "other"), payment))
        assertFalse(matchesPaymentOrder(order.copy(feeItemId = null), payment))
    }
}
