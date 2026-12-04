package com.micov.wxxyshall.data

import com.micov.wxxyshall.data.remote.ChargeApi
import com.micov.wxxyshall.domain.*
import com.micov.wxxyshall.domain.Target
import java.util.UUID
import kotlin.math.round
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class RechargeRepository(
    private val loadSession: suspend () -> SchoolSession?,
    private val pendingRepository: PendingPaymentRepository,
    private val chargeClientFactory: (SchoolSession) -> ChargeApi,
) {
    // Covers creation, preparation, submission and cancellation, including callers on different
    // screens.
    private val mutex = Mutex()

    suspend fun listOrders(status: Int): List<RechargeOrder> = client().second.listOrders(status)

    suspend fun getOrder(orderId: String): RechargeOrder = client().second.getOrder(orderId).first

    suspend fun createOrder(target: Target, amount: Double): PendingPayment =
        mutex.withLock {
            require(amount.isFinite() && amount in MIN_RECHARGE_AMOUNT..MAX_RECHARGE_AMOUNT) {
                "充值金额必须在 1..500 元之间"
            }
            val (session, client) = client()
            check(pendingRepository.all(session.sno).none { it.targetKey == target.key }) {
                "该宿舍仍有未处理订单，请先继续支付、取消或核对订单"
            }
            val snapshot =
                client.queryRoomSnapshot(
                    target.campus,
                    target.building,
                    target.room,
                    target.feeItemId,
                )
            val placeholder =
                PendingPayment(
                    orderId = "local-${UUID.randomUUID()}",
                    targetKey = target.key,
                    roomLabel = target.label,
                    amount = round(amount * 100) / 100,
                    method = PaymentMethod(0, "校园卡", "CARDTSM", 0, false),
                    stage = PaymentStage.UNKNOWN,
                    expiresAt = System.currentTimeMillis() + PAYMENT_TTL_MILLIS,
                    ownerAccount = session.sno,
                    campus = target.campus,
                    building = target.building,
                    room = target.room,
                    campusName = snapshot.campusName,
                    buildingName = snapshot.buildingName,
                    roomName = snapshot.roomName,
                    feeItemId = target.feeItemId,
                )
            // Persist before sending: even losing the order-id response must block accidental
            // duplicate creation.
            pendingRepository.save(placeholder)
            val orderId = client.createOrder(target.feeItemId, placeholder.amount, snapshot.rawMap)
            val known = placeholder.copy(orderId = orderId, stage = PaymentStage.CREATED)
            withContext(NonCancellable) { pendingRepository.replace(placeholder.orderId, known) }
            val (order, methods) = client.getOrder(orderId)
            checkOrder(order, known)
            check(order.status == 0) { "学校订单已不是待支付状态，请核对订单" }
            known.copy(method = cardMethod(methods), stage = PaymentStage.CREATED).also {
                pendingRepository.save(it)
            }
        }

    suspend fun prepare(orderId: String): PendingPayment =
        mutex.withLock {
            val (session, client) = client()
            val payment = ownedPayment(orderId, session)
            check(!payment.stage.needsReconciliation()) { "该订单需要先核对支付结果，不能重复提交" }
            val (order, methods) = client.getOrder(orderId)
            checkOrder(order, payment)
            check(order.status == 0) { "订单已不是待支付状态，请核对订单" }
            val method = cardMethod(methods)
            val prepared =
                payment.copy(
                    method = method,
                    stage = PaymentStage.PREPARED,
                    passwordMap = client.getPasswordMap(orderId, method),
                    expiresAt = System.currentTimeMillis() + PAYMENT_TTL_MILLIS,
                )
            pendingRepository.save(prepared.copy(passwordMap = null))
            prepared
        }

    suspend fun submit(payment: PendingPayment, passwordIndexes: String): PendingPayment =
        mutex.withLock {
            val (session, client) = client()
            val stored = ownedPayment(payment.orderId, session)
            check(
                stored.stage == PaymentStage.PREPARED &&
                    payment.stage == PaymentStage.PREPARED &&
                    payment.passwordMap != null
            ) {
                "支付凭据已使用或失效，请重新获取安全键盘"
            }
            check(
                stored.expiresAt == payment.expiresAt &&
                    payment.expiresAt > System.currentTimeMillis()
            ) {
                "支付验证已过期"
            }
            require(passwordIndexes.matches(Regex("\\d{6}"))) { "请输入六位校园卡密码" }
            val (order, methods) = client.getOrder(payment.orderId)
            checkOrder(order, stored)
            check(order.status == 0 && cardMethod(methods).payId == payment.method.payId) {
                "订单或支付方式已变化"
            }
            pendingRepository.save(stored.copy(stage = PaymentStage.SUBMITTING))
            try {
                client.submitPassword(
                    payment.orderId,
                    payment.method,
                    passwordIndexes,
                    payment.passwordMap.uuid,
                )
                payment.copy(stage = PaymentStage.SUBMITTED, passwordMap = null).also {
                    withContext(NonCancellable) { pendingRepository.save(it) }
                }
            } catch (error: Exception) {
                withContext(NonCancellable) {
                    pendingRepository.save(stored.copy(stage = PaymentStage.UNKNOWN))
                }
                if (error is CancellationException) throw error
                if (error is SchoolException && error.kind == SchoolErrorKind.AUTH) throw error
                throw SchoolException(
                    SchoolErrorKind.PAYMENT_UNKNOWN,
                    "支付结果待确认，请核对订单，不要重复提交",
                    error,
                )
            }
        }

    /**
     * Query only; a pending server result is not proof that a delayed payment cannot still settle.
     */
    suspend fun reconcile(orderId: String, schoolOrderId: String = ""): String =
        mutex.withLock {
            val (session, client) = client()
            var payment = ownedPayment(orderId, session)
            if (orderId.startsWith("local-")) {
                val candidates =
                    if (schoolOrderId.isNotBlank())
                        listOf(client.getOrder(schoolOrderId.trim()).first)
                    else client.listOrders(0) + client.listOrders(1)
                val matches =
                    candidates
                        .filter { candidate ->
                            val time =
                                parseOrderDateMillis(
                                    candidate.commitDate,
                                    java.time.ZoneId.of("Asia/Shanghai"),
                                )
                            matchesPaymentOrder(
                                candidate,
                                payment.copy(orderId = candidate.orderId),
                            ) &&
                                time != null &&
                                time in
                                    (payment.createdAt - 60_000)..(payment.createdAt + 5 * 60_000)
                        }
                        .distinctBy { it.orderId }
                check(matches.size == 1) { "未找到唯一匹配订单，请在学校订单中核实并填写订单号；不要重新充值" }
                val adopted =
                    payment.copy(orderId = matches.single().orderId, stage = PaymentStage.CREATED)
                withContext(NonCancellable) { pendingRepository.replace(orderId, adopted) }
                payment = adopted
            }
            val (order, methods) = client.getOrder(payment.orderId)
            checkOrder(order, payment)
            when (order.status) {
                1 -> {
                    pendingRepository.delete(payment.orderId)
                    "学校已确认支付成功，请稍后刷新余额"
                }
                0 -> {
                    if (!payment.stage.needsReconciliation()) {
                        pendingRepository.save(
                            payment.copy(stage = PaymentStage.CREATED, method = cardMethod(methods))
                        )
                    }
                    "学校仍显示待支付；若曾提交支付，请稍后再次核对，不要重复提交"
                }
                else -> {
                    throw SchoolException(
                        SchoolErrorKind.BAD_RESPONSE,
                        "学校返回未识别状态 ${order.status}，已保留本地记录，请通过学校核实",
                    )
                }
            }
        }

    suspend fun cancel(orderId: String) = cancelPendingOrder(orderId)

    suspend fun cancelPendingOrder(orderId: String): Unit =
        mutex.withLock {
            val (session, client) = client()
            val local = pendingRepository.get(orderId)
            if (local != null) {
                check(local.ownerAccount == session.sno) { "订单不属于当前账号" }
                check(!local.stage.needsReconciliation()) { "支付结果尚未确认，不能直接取消" }
            }
            val (order, _) = client.getOrder(orderId)
            check(order.status == 0) { "只能取消待支付订单" }
            if (local != null) checkOrder(order, local)
            client.cancelOrder(orderId)
            pendingRepository.delete(orderId)
        }

    private suspend fun ownedPayment(orderId: String, session: SchoolSession): PendingPayment {
        val payment = pendingRepository.get(orderId) ?: error("本地订单状态不存在")
        check(payment.ownerAccount.isNotBlank() && payment.ownerAccount == session.sno) {
            "订单不属于当前账号"
        }
        return payment
    }

    private suspend fun client(): Pair<SchoolSession, ChargeApi> {
        val session = loadSession() ?: throw SchoolException(SchoolErrorKind.AUTH, "请先登录学校账号")
        if (session.isExpired()) throw SchoolException(SchoolErrorKind.AUTH, "学校登录已过期，请重新登录")
        return session to chargeClientFactory(session)
    }

    private fun checkOrder(order: RechargeOrder, payment: PendingPayment) {
        check(matchesPaymentOrder(order, payment)) { "学校订单的房间、金额或收费项目不一致，已阻止支付，请核对订单" }
    }

    private fun cardMethod(methods: List<PaymentMethod>): PaymentMethod =
        methods.firstOrNull { it.code == "CARDTSM" && it.payId > 0 } ?: error("当前订单没有校园卡余额支付方式")

    private companion object {
        const val PAYMENT_TTL_MILLIS = 30 * 60 * 1000L
    }
}
