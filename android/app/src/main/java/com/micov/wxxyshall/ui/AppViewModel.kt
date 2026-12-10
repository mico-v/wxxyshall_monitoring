package com.micov.wxxyshall.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.micov.wxxyshall.WxxyshallApp
import com.micov.wxxyshall.data.cache.CachedOptions
import com.micov.wxxyshall.data.cache.SchoolDisplaySnapshot
import com.micov.wxxyshall.data.cache.SchoolOptionKeys
import com.micov.wxxyshall.data.cache.mergeSchoolOrders
import com.micov.wxxyshall.domain.Option
import com.micov.wxxyshall.domain.PendingPayment
import com.micov.wxxyshall.domain.Reading
import com.micov.wxxyshall.domain.ReadingSort
import com.micov.wxxyshall.domain.ReadingTableSummary
import com.micov.wxxyshall.domain.RechargeOrder
import com.micov.wxxyshall.domain.SchoolException
import com.micov.wxxyshall.domain.SchoolSession
import com.micov.wxxyshall.domain.Target
import com.micov.wxxyshall.domain.TargetDraft
import com.micov.wxxyshall.domain.ThemeMode
import com.micov.wxxyshall.domain.UsageAnalytics
import com.micov.wxxyshall.domain.UsageSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class OrdersUiState(
    val status: Int = 1,
    val orders: List<RechargeOrder> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val loadedAt: Long? = null,
)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as WxxyshallApp).container

    private val _session = MutableStateFlow<SchoolSession?>(null)
    val session: StateFlow<SchoolSession?> = _session.asStateFlow()
    private var explicitLogout = false
    private val _loginRequired = MutableStateFlow(true)
    val loginRequired = _loginRequired.asStateFlow()
    val collectionStatus = container.collectionStatus.status
    val collectionWork =
        container.scheduler.manualWork.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            emptyList(),
        )
    private val _sessionReady = MutableStateFlow(false)
    val sessionReady: StateFlow<Boolean> = _sessionReady.asStateFlow()
    private val _loginBusy = MutableStateFlow(false)
    val loginBusy: StateFlow<Boolean> = _loginBusy.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()
    private val _preparedPayment = MutableStateFlow<PendingPayment?>(null)
    val preparedPayment: StateFlow<PendingPayment?> = _preparedPayment.asStateFlow()
    val notificationPromptShown = container.appSettings.notificationPromptShown

    fun markNotificationPromptShown() = container.appSettings.markNotificationPromptShown()

    val biometricPaymentsEnabled = container.appSettings.biometricPaymentsEnabled
    val themeMode = container.appSettings.themeMode
    val recentReadingLimit = container.appSettings.recentReadingLimit
    private val _ordersUiState = MutableStateFlow(OrdersUiState())
    val ordersUiState: StateFlow<OrdersUiState> = _ordersUiState.asStateFlow()
    private val _cachedOrders = MutableStateFlow<Map<String, RechargeOrder>>(emptyMap())
    val cachedOrders: StateFlow<Map<String, RechargeOrder>> = _cachedOrders.asStateFlow()
    private val orderCache = mutableMapOf<Int, List<RechargeOrder>>()
    private val orderLoadedAt = mutableMapOf<Int, Long>()
    private var ordersJob: Job? = null
    private val validatedOrderStatuses = mutableSetOf<Int>()
    private val _optionSnapshots = MutableStateFlow<Map<String, CachedOptions>>(emptyMap())
    val optionSnapshots = _optionSnapshots.asStateFlow()
    private val optionLocks = mutableMapOf<String, Mutex>()
    private val recentFlows = mutableMapOf<String, StateFlow<List<Reading>>>()
    private val chartFlows = mutableMapOf<Pair<String, Int>, StateFlow<List<Reading>>>()
    private val usageSummaryFlows = mutableMapOf<Pair<String, Int>, StateFlow<UsageSummary>>()
    private val summaryFlows = mutableMapOf<Pair<String, Int>, StateFlow<ReadingTableSummary>>()

    val targets: StateFlow<List<Target>> =
        container.targetRepository.targets.stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            emptyList(),
        )
    val latestReadings: StateFlow<Map<String, Reading>> =
        container.readingRepository
            .observeLatest()
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    val pendingPayments: StateFlow<List<PendingPayment>> =
        session
            .flatMapLatest { current ->
                if (current == null) flowOf(emptyList())
                else container.pendingPaymentRepository.observe(current.sno)
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        viewModelScope.launch {
            container.sessionStore.sessions.collect { next ->
                val previous = _session.value
                if (next?.accessToken != previous?.accessToken) {
                    _preparedPayment.value = null
                    clearOrdersCache()
                    _optionSnapshots.value = emptyMap()
                    if (next != null && next.sno.isNotBlank()) {
                        val saved =
                            withContext(Dispatchers.IO) {
                                container.schoolDisplayCache.read(next.sno)
                            }
                        restoreDisplayCache(saved)
                    }
                    if (previous != null && next == null && !explicitLogout) {
                        _loginRequired.value = false
                        _message.value = "登录已失效，仍可离线查看历史，请到设置重新登录"
                    }
                }
                _session.value = next
                _sessionReady.value = true
                if (next != null && next.accessToken != previous?.accessToken) {
                    container.pendingPaymentRepository.recoverInterrupted(next.sno)
                    container.resetAuthAlert()
                    container.scheduler.schedule()
                    container.scheduler.collectNow(force = false)
                    // Read-only reconciliation; never replays a payment during recovery.
                    viewModelScope.launch {
                        container.pendingPaymentRepository
                            .all(next.sno)
                            .filter {
                                it.stage == com.micov.wxxyshall.domain.PaymentStage.UNKNOWN ||
                                    it.stage == com.micov.wxxyshall.domain.PaymentStage.SUBMITTED
                            }
                            .forEach { payment ->
                                schoolCall {
                                    container.rechargeRepository.reconcile(payment.orderId)
                                }
                            }
                    }
                }
            }
        }
    }

    fun continueOffline() {
        _loginRequired.value = false
    }

    fun requestLogin() {
        _loginRequired.value = true
    }

    fun login(username: String, password: String) {
        if (_loginBusy.value) return
        val trimmedUsername = username.trim()
        viewModelScope.launch {
            _loginBusy.value = true
            _message.value = null
            try {
                val next =
                    withContext(Dispatchers.IO) {
                        com.micov.wxxyshall.diagnostics.Diagnostics.trace("session.login") {
                            container.loginClient.login(trimmedUsername, password)
                        }
                    }
                explicitLogout = false
                container.clearChargeSessions()
                container.sessionStore.save(next)
            } catch (error: CancellationException) {
                throw error
            } catch (error: SchoolException) {
                _message.value = error.message
            } catch (error: Exception) {
                _message.value = error.message ?: "登录失败"
            } finally {
                _loginBusy.value = false
            }
        }
    }

    fun logout() {
        com.micov.wxxyshall.diagnostics.Diagnostics.event("session.logout")
        viewModelScope.launch {
            explicitLogout = true
            val account = _session.value?.sno
            clearOrdersCache()
            _optionSnapshots.value = emptyMap()
            _session.value = null
            container.scheduler.cancelAll()
            container.logoutAndClear()
            var cacheClearFailed = false
            if (!account.isNullOrBlank()) {
                try {
                    container.schoolDisplayCache.clear(account)
                } catch (_: java.io.IOException) {
                    cacheClearFailed = true
                }
            }
            _loginRequired.value = true
            _preparedPayment.value = null
            _session.value = null
            _message.value = if (cacheClearFailed) "登录已退出，订单缓存清理失败，可清除应用数据移除" else null
            clearOrdersCache()
        }
    }

    fun collectNow() {
        container.scheduler.collectNow()
        _message.value = "采集请求已入队，网络可用后执行"
    }

    fun clearMessage() {
        _message.value = null
    }

    fun readings(targetKey: String): StateFlow<List<Reading>> =
        recentFlows.getOrPut(targetKey) {
            container.readingRepository
                .observeLite(targetKey)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(30_000), emptyList())
        }

    fun pagedReadings(targetKey: String, days: Int, sort: ReadingSort): Flow<PagingData<Reading>> =
        container.readingRepository.paged(targetKey, days, sort).cachedIn(viewModelScope)

    fun readingSummary(targetKey: String, days: Int): StateFlow<ReadingTableSummary> =
        summaryFlows.getOrPut(targetKey to days) {
            container.readingRepository
                .summary(targetKey, days)
                .stateIn(
                    viewModelScope,
                    SharingStarted.WhileSubscribed(30_000),
                    ReadingTableSummary(0, null, null, null, null),
                )
        }

    fun chartReadings(targetKey: String, days: Int): StateFlow<List<Reading>> =
        chartFlows.getOrPut(targetKey to days) {
            container.readingRepository
                .chart(targetKey, days)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(30_000), emptyList())
        }

    fun usageSummary(targetKey: String, days: Int): StateFlow<UsageSummary> =
        usageSummaryFlows.getOrPut(targetKey to days) {
            combine(chartReadings(targetKey, days), latestReadings) { readings, latestMap ->
                    UsageAnalytics.summarize(readings, latestMap[targetKey]?.surplusCharge)
                }
                .flowOn(Dispatchers.Default)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(30_000), UsageSummary())
        }

    suspend fun loadLatestReadingDetail(targetKey: String): Reading? =
        withContext(Dispatchers.IO) { container.readingRepository.latest(targetKey) }

    suspend fun exportReadingsCsv(targetKey: String, days: Int): java.io.File =
        withContext(Dispatchers.IO) {
            val dir =
                java.io.File(getApplication<Application>().cacheDir, "exports").apply { mkdirs() }
            dir.listFiles()
                ?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000L }
                ?.forEach { it.delete() }
            val file = java.io.File.createTempFile("readings-", ".csv", dir)
            container.readingRepository.exportCsv(targetKey, days, file)
            file
        }

    suspend fun loadCampuses(force: Boolean = false): Result<List<Option>> =
        loadOptions(SchoolOptionKeys.CAMPUSES, force) {
            container.chargeClient(requireSession()).let { client ->
                if (force) client.clearOptionCache()
                client.listCampuses()
            }
        }

    suspend fun loadBuildings(campus: String, force: Boolean = false): Result<List<Option>> =
        loadOptions(SchoolOptionKeys.buildings(campus), force) {
            container.chargeClient(requireSession()).let { client ->
                if (force) client.clearOptionCache()
                client.listBuildings(campus)
            }
        }

    suspend fun loadRooms(
        campus: String,
        building: String,
        force: Boolean = false,
    ): Result<List<Option>> =
        loadOptions(SchoolOptionKeys.rooms(campus, building), force) {
            container.chargeClient(requireSession()).let { client ->
                if (force) client.clearOptionCache()
                client.listRooms(campus, building)
            }
        }

    private suspend fun loadOptions(
        key: String,
        force: Boolean,
        fetch: suspend () -> List<Option>,
    ): Result<List<Option>> {
        val lock = optionLocks.getOrPut(key) { Mutex() }
        return lock.withLock {
            val session =
                _session.value ?: return@withLock Result.failure(IllegalStateException("请先登录学校账号"))
            val cached = _optionSnapshots.value[key]
            if (
                !force &&
                    cached != null &&
                    cached.options.isNotEmpty() &&
                    System.currentTimeMillis() - cached.updatedAt in 0..86_400_000L
            ) {
                return@withLock Result.success(cached.options)
            }
            schoolCall("options.load", fetch).onSuccess { options ->
                if (_session.value?.accessToken == session.accessToken) {
                    _optionSnapshots.update {
                        it + (key to CachedOptions(options, System.currentTimeMillis()))
                    }
                    container.schoolDisplayCache.options(
                        session.sno,
                        key,
                        options,
                        System.currentTimeMillis(),
                    ) {
                        _session.value?.accessToken == session.accessToken
                    }
                }
            }
        }
    }

    private fun restoreDisplayCache(snapshot: SchoolDisplaySnapshot) {
        _optionSnapshots.value = snapshot.options
        snapshot.orders.forEach { (status, bucket) ->
            orderCache[status] = bucket.orders
            orderLoadedAt[status] = bucket.updatedAt
        }
        _cachedOrders.value = orderCache.values.flatten().associateBy { it.orderId }
        val status = _ordersUiState.value.status
        _ordersUiState.value =
            OrdersUiState(status, orderCache[status].orEmpty(), loadedAt = orderLoadedAt[status])
    }

    suspend fun saveTarget(existing: Target?, draft: TargetDraft): Result<Target> = runCatching {
        validateDraft(draft)
        val saved = container.targetRepository.add(draft)
        if (existing != null && existing.key != saved.key) {
            container.targetRepository.delete(existing.key)
        }
        container.scheduler.collectNow(force = false)
        saved
    }

    suspend fun deleteTarget(target: Target): Result<Unit> = runCatching {
        container.targetRepository.delete(target.key)
    }

    fun ensureOrdersLoaded() {
        val status = _ordersUiState.value.status
        if (cacheFresh(status) || ordersJob?.isActive == true) return
        loadOrders(status)
    }

    fun selectOrderStatus(status: Int) {
        if (status != 0 && status != 1) return
        ordersJob?.cancel()
        val cached = orderCache[status]
        _ordersUiState.value =
            OrdersUiState(
                status = status,
                orders = cached.orEmpty(),
                loading = cached == null,
                loadedAt = orderLoadedAt[status],
            )
        if (!cacheFresh(status)) loadOrders(status)
    }

    private fun cacheFresh(status: Int): Boolean =
        status in validatedOrderStatuses &&
            orderCache.containsKey(status) &&
            System.currentTimeMillis() - (orderLoadedAt[status] ?: 0) in 0..60_000L

    fun refreshOrders() {
        loadOrders(_ordersUiState.value.status, force = true)
    }

    private fun loadOrders(status: Int, force: Boolean = false) {
        val session = _session.value
        if (session == null) {
            _ordersUiState.update { it.copy(loading = false, error = "请先登录学校账号后刷新订单") }
            return
        }
        val cached = orderCache[status]
        if (!force && cacheFresh(status)) return
        ordersJob?.cancel()
        _ordersUiState.update {
            if (it.status == status) {
                it.copy(orders = cached ?: it.orders, loading = true, error = null)
            } else {
                OrdersUiState(status = status, orders = cached.orEmpty(), loading = true)
            }
        }
        ordersJob =
            viewModelScope.launch {
                schoolCall("orders.list") { container.rechargeRepository.listOrders(status) }
                    .onSuccess { orders ->
                        val loadedAt = System.currentTimeMillis()
                        if (_session.value?.accessToken != session.accessToken) return@onSuccess
                        val previousOrders =
                            orderCache.mapValues { (key, value) ->
                                com.micov.wxxyshall.data.cache.CachedOrderList(
                                    value,
                                    orderLoadedAt[key] ?: 0,
                                )
                            }
                        val merged =
                            withContext(Dispatchers.Default) {
                                mergeSchoolOrders(previousOrders, status, orders, loadedAt)
                            }
                        if (_session.value?.accessToken != session.accessToken) return@onSuccess
                        merged.forEach { (key, value) ->
                            orderCache[key] = value.orders
                            orderLoadedAt[key] = value.updatedAt
                        }
                        validatedOrderStatuses.add(status)
                        _cachedOrders.value =
                            orderCache.values.flatten().associateBy(RechargeOrder::orderId)
                        if (_ordersUiState.value.status == status) {
                            _ordersUiState.value =
                                OrdersUiState(
                                    status = status,
                                    orders = orderCache[status].orEmpty(),
                                    loadedAt = loadedAt,
                                )
                        }
                        container.schoolDisplayCache.orders(
                            session.sno,
                            status,
                            orderCache[status].orEmpty(),
                            loadedAt,
                        ) {
                            _session.value?.accessToken == session.accessToken
                        }
                    }
                    .onFailure { error ->
                        if (_session.value?.accessToken != session.accessToken) return@onFailure
                        if (_ordersUiState.value.status == status) {
                            _ordersUiState.update {
                                it.copy(
                                    orders = cached ?: it.orders,
                                    loading = false,
                                    error = error.message ?: "订单查询失败",
                                )
                            }
                        }
                    }
            }
    }

    private fun invalidateOrders() {
        validatedOrderStatuses.clear()
        // Financial mutations invalidate freshness, not the visible read cache.
        // Financial validation still always uses fresh server data in RechargeRepository.
    }

    suspend fun getOrder(orderId: String): Result<RechargeOrder> =
        schoolCall("orders.detail") { container.rechargeRepository.getOrder(orderId) }
            .onSuccess { order -> _cachedOrders.update { it + (order.orderId to order) } }

    suspend fun createRecharge(target: Target, amount: Double): Result<PendingPayment> =
        schoolCall("payment.create") { container.rechargeRepository.createOrder(target, amount) }
            .also { invalidateOrders() }

    suspend fun preparePayment(orderId: String, targetKey: String): Result<PendingPayment> =
        schoolCall("payment.prepare") {
                container.rechargeRepository.prepare(orderId).also {
                    check(it.targetKey == targetKey) { "订单不属于当前宿舍" }
                }
            }
            .onSuccess { _preparedPayment.value = it }

    suspend fun submitPayment(indexes: String, targetKey: String): Result<PendingPayment> {
        val payment =
            _preparedPayment.value ?: return Result.failure(IllegalStateException("请先获取支付安全键盘"))
        if (payment.targetKey != targetKey || payment.ownerAccount != _session.value?.sno) {
            clearPreparedPayment()
            return Result.failure(IllegalStateException("订单不属于当前账号或宿舍"))
        }
        return try {
            schoolCall("payment.submit") { container.rechargeRepository.submit(payment, indexes) }
        } finally {
            clearPreparedPayment()
            invalidateOrders()
        }
    }

    suspend fun reconcilePayment(orderId: String, schoolOrderId: String = ""): Result<String> =
        schoolCall("payment.reconcile") {
                container.rechargeRepository.reconcile(orderId, schoolOrderId)
            }
            .also {
                clearPreparedPayment()
                invalidateOrders()
            }

    suspend fun cancelPayment(orderId: String): Result<Unit> = cancelPendingOrder(orderId)

    suspend fun cancelPendingOrder(orderId: String): Result<Unit> =
        schoolCall("payment.cancel") { container.rechargeRepository.cancelPendingOrder(orderId) }
            .also {
                clearPreparedPayment()
                invalidateOrders()
            }

    fun clearPreparedPayment() {
        _preparedPayment.value = null
    }

    fun setBiometricPaymentsEnabled(enabled: Boolean) {
        container.appSettings.setBiometricPaymentsEnabled(enabled)
    }

    fun setThemeMode(mode: ThemeMode) {
        container.appSettings.setThemeMode(mode)
    }

    fun setRecentReadingLimit(limit: Int) {
        container.appSettings.setRecentReadingLimit(limit)
    }

    private fun requireSession(): SchoolSession {
        val current = _session.value
        if (current == null || current.isExpired())
            throw SchoolException(com.micov.wxxyshall.domain.SchoolErrorKind.AUTH, "请先登录学校账号")
        return current
    }

    private suspend fun <T> schoolCall(
        operation: String = "school.operation",
        block: suspend () -> T,
    ): Result<T> =
        withContext(Dispatchers.IO) {
            val token = container.sessionStore.load()?.accessToken
            try {
                val result =
                    com.micov.wxxyshall.diagnostics.Diagnostics.trace(operation) { block() }
                if (container.sessionStore.load()?.accessToken != token) {
                    throw SchoolException(
                        com.micov.wxxyshall.domain.SchoolErrorKind.AUTH,
                        "会话已变化，请重试",
                    )
                }
                Result.success(result)
            } catch (error: SchoolException) {
                if (error.kind == com.micov.wxxyshall.domain.SchoolErrorKind.AUTH) {
                    if (token != null) container.sessionStore.invalidate(token)
                }
                Result.failure(error)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Result.failure(error)
            }
        }

    private fun validateDraft(draft: TargetDraft) {
        require(
            draft.campus.isNotBlank() && draft.building.isNotBlank() && draft.room.isNotBlank()
        ) {
            "请选择校区、楼栋和房间"
        }
        require(draft.pollIntervalMinutes >= 15 && draft.pollIntervalMinutes <= 10_080) {
            "采集周期必须在 15..10080 分钟之间"
        }
        require(draft.lowBalanceThreshold.isFinite() && draft.lowBalanceThreshold >= 0) {
            "低余额阈值必须是非负数"
        }
        require(Regex("^([01]\\d|2[0-3]):[0-5]\\d$").matches(draft.notifyTime)) {
            "每日通知时间必须是有效的 24 小时制时间（HH:MM）"
        }
    }

    private fun clearOrdersCache(resetSelection: Boolean = true) {
        val selectedStatus = if (resetSelection) 1 else _ordersUiState.value.status
        ordersJob?.cancel()
        orderCache.clear()
        orderLoadedAt.clear()
        validatedOrderStatuses.clear()
        _cachedOrders.value = emptyMap()
        _ordersUiState.value = OrdersUiState(status = selectedStatus)
    }
}
