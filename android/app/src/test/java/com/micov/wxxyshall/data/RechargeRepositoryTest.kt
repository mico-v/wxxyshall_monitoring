package com.micov.wxxyshall.data

import com.micov.wxxyshall.data.local.PendingPaymentDao
import com.micov.wxxyshall.data.local.PendingPaymentEntity
import com.micov.wxxyshall.data.remote.ChargeApi
import com.micov.wxxyshall.domain.*
import com.micov.wxxyshall.domain.Target
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.*
import org.junit.Test

class RechargeRepositoryTest {
    private class MemoryDao : PendingPaymentDao {
        val rows = MutableStateFlow<Map<String, PendingPaymentEntity>>(emptyMap())

        override suspend fun upsert(payment: PendingPaymentEntity) {
            rows.value = rows.value + (payment.orderId to payment)
        }

        override suspend fun get(orderId: String) = rows.value[orderId]

        override fun observeForAccount(account: String) =
            rows.map { it.values.filter { p -> p.ownerAccount == account } }

        override suspend fun forAccount(account: String) =
            rows.value.values.filter { it.ownerAccount == account }

        override suspend fun recoverInterrupted(account: String) {
            rows.value =
                rows.value.mapValues { (_, p) ->
                    if (p.ownerAccount == account && p.stage == "SUBMITTING")
                        p.copy(stage = "UNKNOWN")
                    else p
                }
        }

        override suspend fun delete(orderId: String) {
            rows.value = rows.value - orderId
        }

        override suspend fun deleteExpired(now: Long) {
            rows.value =
                rows.value.filterValues {
                    !(it.expiresAt < now && it.stage in listOf("CREATED", "PREPARED"))
                }
        }
    }

    private class FakeCharge : ChargeApi {
        val method = PaymentMethod(1, "卡", "CARDTSM", 0, false)
        var order =
            RechargeOrder(
                "order",
                10.0,
                null,
                0,
                "",
                "",
                "",
                1,
                "",
                409,
                OrderRoom("校区", "楼栋", "501", "c", "b", "r"),
            )
        var creates = 0
        var submits = 0
        var loseCreationResponse = false
        var submitGate: CompletableDeferred<Unit>? = null
        val entered = CompletableDeferred<Unit>()

        override suspend fun queryRoomSnapshot(
            campus: String,
            building: String,
            room: String,
            feeItemId: Int,
        ) = RoomSnapshot(Reading(10.0, emptyMap(), emptyMap()), "{}", "校区", "楼栋", "501")

        override suspend fun listOrders(status: Int) = listOf(order).filter { it.status == status }

        override suspend fun getOrder(orderId: String) = order to listOf(method)

        override suspend fun createOrder(
            feeItemId: Int,
            amount: Double,
            roomRawMap: String,
        ): String {
            creates++
            if (loseCreationResponse)
                throw SchoolException(SchoolErrorKind.PAYMENT_UNKNOWN, "synthetic response lost")
            return "order"
        }

        override suspend fun getPasswordMap(orderId: String, method: PaymentMethod) =
            PasswordMap("test-map", (0..9).toList())

        override suspend fun submitPassword(
            orderId: String,
            method: PaymentMethod,
            passwordIndexes: String,
            uuid: String,
        ): JsonObject {
            submits++
            entered.complete(Unit)
            submitGate?.await()
            return JsonObject(emptyMap())
        }

        override suspend fun cancelOrder(orderId: String) {
            order = order.copy(status = 2)
        }
    }

    private val dao = MemoryDao()
    private val pending = PendingPaymentRepository(dao)
    private val charge = FakeCharge()
    private var account = "test-account"
    private val repo =
        RechargeRepository(
            loadSession = {
                SchoolSession(
                    "test-token",
                    expiresIn = 3600,
                    loginTime = System.currentTimeMillis() / 1000,
                    sno = account,
                )
            },
            pendingRepository = pending,
            chargeClientFactory = { charge },
        )
    private val target = Target("c|b|r", campus = "c", building = "b", room = "r", label = "示例宿舍")

    @Test
    fun refusesOrdersFromAnotherAccount() = runTest {
        val payment = repo.createOrder(target, 10.0)
        account = "another-account"
        assertTrue(runCatching { repo.prepare(payment.orderId) }.isFailure)
        assertTrue(runCatching { repo.cancel(payment.orderId) }.isFailure)
    }

    @Test
    fun onePreparedCredentialCannotBeSubmittedTwice() = runTest {
        val payment = repo.createOrder(target, 10.0)
        val prepared = repo.prepare(payment.orderId)
        val first = async { runCatching { repo.submit(prepared, "012345") } }
        val second = async { runCatching { repo.submit(prepared, "012345") } }
        assertEquals(1, listOf(first.await(), second.await()).count { it.isSuccess })
        assertEquals(1, charge.submits)
    }

    @Test
    fun cancellationAfterSendingRetainsUnknownAndBlocksResubmission() = runTest {
        val payment = repo.createOrder(target, 10.0)
        val prepared = repo.prepare(payment.orderId)
        charge.submitGate = CompletableDeferred()
        val job = launch { repo.submit(prepared, "012345") }
        charge.entered.await()
        job.cancelAndJoin()
        assertEquals(PaymentStage.UNKNOWN, pending.get(payment.orderId)!!.stage)
        assertTrue(runCatching { repo.prepare(payment.orderId) }.isFailure)
        assertTrue(runCatching { repo.submit(prepared, "012345") }.isFailure)
    }

    @Test
    fun reconcileDoesNotTreatPendingAsProofOfNonPayment() = runTest {
        val payment = repo.createOrder(target, 10.0)
        pending.save(payment.copy(stage = PaymentStage.UNKNOWN, expiresAt = 0))
        repo.reconcile(payment.orderId)
        assertEquals(PaymentStage.UNKNOWN, pending.get(payment.orderId)!!.stage)
        charge.order = charge.order.copy(status = 1)
        repo.reconcile(payment.orderId)
        assertNull(pending.get(payment.orderId))
    }

    @Test
    fun lostCreationResponseBlocksDuplicateOrderCreation() = runTest {
        charge.loseCreationResponse = true
        assertTrue(runCatching { repo.createOrder(target, 10.0) }.isFailure)
        assertEquals(PaymentStage.UNKNOWN, pending.all(account).single().stage)
        assertTrue(runCatching { repo.createOrder(target, 10.0) }.isFailure)
        assertEquals(1, charge.creates)
    }

    @Test
    fun validatesOrderAgainBeforeFinalSubmission() = runTest {
        val prepared = repo.prepare(repo.createOrder(target, 10.0).orderId)
        charge.order = charge.order.copy(room = charge.order.room!!.copy(buildingId = "other"))
        assertTrue(runCatching { repo.submit(prepared, "012345") }.isFailure)
        assertEquals(0, charge.submits)
    }

    @Test
    fun expiredCleanupNeverDeletesUnresolvedPayments() = runTest {
        val payment = repo.createOrder(target, 10.0)
        pending.save(payment.copy(stage = PaymentStage.UNKNOWN, expiresAt = 0))
        dao.deleteExpired(System.currentTimeMillis())
        assertNotNull(pending.get(payment.orderId))
    }

    @Test
    fun interruptedPaymentsAreRecoveredWithoutSubmitting() = runTest {
        val payment = repo.createOrder(target, 10.0)
        pending.save(payment.copy(stage = PaymentStage.SUBMITTING))
        pending.recoverInterrupted(account)
        assertEquals(PaymentStage.UNKNOWN, pending.get(payment.orderId)!!.stage)
        assertEquals(0, charge.submits)
    }

    @Test
    fun unrecognizedRemoteStatusDoesNotEraseUncertainty() = runTest {
        val payment = repo.createOrder(target, 10.0)
        pending.save(payment.copy(stage = PaymentStage.UNKNOWN))
        charge.order = charge.order.copy(status = 999)
        assertTrue(runCatching { repo.reconcile(payment.orderId) }.isFailure)
        assertEquals(PaymentStage.UNKNOWN, pending.get(payment.orderId)!!.stage)
    }

    @Test
    fun lostCreationResponseCanBeRecoveredByVerifiedServerOrder() = runTest {
        charge.loseCreationResponse = true
        runCatching { repo.createOrder(target, 10.0) }
        val placeholder = pending.all(account).single()
        charge.order = charge.order.copy(commitDate = System.currentTimeMillis().toString())
        repo.reconcile(placeholder.orderId)
        assertNull(pending.get(placeholder.orderId))
        assertEquals(PaymentStage.CREATED, pending.get("order")!!.stage)
        assertEquals(1, charge.creates)
        assertEquals(0, charge.submits)
    }
}
