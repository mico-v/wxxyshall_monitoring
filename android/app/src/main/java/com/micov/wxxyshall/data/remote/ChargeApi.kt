package com.micov.wxxyshall.data.remote

import com.micov.wxxyshall.domain.*
import kotlinx.serialization.json.JsonObject

/** Financial operations share this seam with deterministic, credential-free regression tests. */
interface ChargeApi {
    suspend fun queryRoomSnapshot(
        campus: String,
        building: String,
        room: String,
        feeItemId: Int = DEFAULT_FEE_ITEM_ID,
    ): RoomSnapshot

    suspend fun listOrders(status: Int): List<RechargeOrder>

    suspend fun getOrder(orderId: String): Pair<RechargeOrder, List<PaymentMethod>>

    suspend fun createOrder(feeItemId: Int, amount: Double, roomRawMap: String): String

    suspend fun getPasswordMap(orderId: String, method: PaymentMethod): PasswordMap

    suspend fun submitPassword(
        orderId: String,
        method: PaymentMethod,
        passwordIndexes: String,
        uuid: String,
    ): JsonObject

    suspend fun cancelOrder(orderId: String)
}
