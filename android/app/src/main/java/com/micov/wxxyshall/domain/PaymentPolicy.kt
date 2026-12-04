package com.micov.wxxyshall.domain

import kotlin.math.abs

/** Missing identifiers may only fall back to the exact names from the freshly queried room. */
fun matchesPaymentOrder(order: RechargeOrder, payment: PendingPayment): Boolean {
    val room = order.room ?: return false
    fun matches(
        actualId: String,
        actualName: String,
        expectedId: String,
        expectedName: String,
    ): Boolean =
        if (actualId.isNotBlank()) expectedId.isNotBlank() && actualId == expectedId
        else expectedName.isNotBlank() && actualName == expectedName
    return order.orderId == payment.orderId &&
        order.tranAmount.isFinite() &&
        abs(order.tranAmount - payment.amount) < 0.005 &&
        order.feeItemId == payment.feeItemId &&
        matches(room.campusId, room.campus, payment.campus, payment.campusName) &&
        matches(room.buildingId, room.building, payment.building, payment.buildingName) &&
        matches(room.roomId, room.room, payment.room, payment.roomName)
}

fun PaymentStage.needsReconciliation(): Boolean =
    this == PaymentStage.SUBMITTING ||
        this == PaymentStage.SUBMITTED ||
        this == PaymentStage.UNKNOWN
