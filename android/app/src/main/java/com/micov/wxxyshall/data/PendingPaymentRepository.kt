package com.micov.wxxyshall.data

import com.micov.wxxyshall.data.local.PendingPaymentDao
import com.micov.wxxyshall.data.local.toDomain
import com.micov.wxxyshall.data.local.toEntity
import com.micov.wxxyshall.domain.PendingPayment
import kotlinx.coroutines.flow.map

class PendingPaymentRepository(private val dao: PendingPaymentDao) {
    fun observe(account: String) =
        dao.observeForAccount(account).map { rows -> rows.map { it.toDomain() } }

    suspend fun all(account: String) = dao.forAccount(account).map { it.toDomain() }

    suspend fun recoverInterrupted(account: String) = dao.recoverInterrupted(account)

    suspend fun save(payment: PendingPayment) {
        // Unresolved financial operations are never removed just because a keypad/session expired.
        dao.upsert(payment.toEntity())
        com.micov.wxxyshall.diagnostics.Diagnostics.event(
            "payment.stage",
            mapOf("stage" to payment.stage.name),
        )
    }

    suspend fun replace(oldOrderId: String, payment: PendingPayment) {
        dao.replace(oldOrderId, payment.toEntity())
        com.micov.wxxyshall.diagnostics.Diagnostics.event(
            "payment.stage",
            mapOf("stage" to payment.stage.name),
        )
    }

    suspend fun get(orderId: String): PendingPayment? = dao.get(orderId)?.toDomain()

    suspend fun delete(orderId: String) = dao.delete(orderId)
}
