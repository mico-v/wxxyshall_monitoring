package com.micov.wxxyshall

import android.content.Context
import androidx.room.Room
import com.micov.wxxyshall.collector.Collector
import com.micov.wxxyshall.data.AppSettingsStore
import com.micov.wxxyshall.data.AuthAlertStore
import com.micov.wxxyshall.data.PendingPaymentRepository
import com.micov.wxxyshall.data.ReadingRepository
import com.micov.wxxyshall.data.RechargeRepository
import com.micov.wxxyshall.data.TargetRepository
import com.micov.wxxyshall.data.local.AppDatabase
import com.micov.wxxyshall.data.remote.RequestPacer
import com.micov.wxxyshall.data.remote.SchoolCardClient
import com.micov.wxxyshall.data.remote.SchoolChargeClient
import com.micov.wxxyshall.data.remote.SchoolLoginClient
import com.micov.wxxyshall.domain.DEFAULT_BASE_URL
import com.micov.wxxyshall.domain.SchoolSession
import com.micov.wxxyshall.notifications.NotificationCoordinator
import com.micov.wxxyshall.security.SecureSessionStore
import com.micov.wxxyshall.work.CollectionScheduler
import kotlinx.serialization.json.Json

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val json = Json { ignoreUnknownKeys = true }
    val database: AppDatabase by lazy {
        Room.databaseBuilder(appContext, AppDatabase::class.java, "wxxyshall.db")
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .build()
    }
    val sessionStore by lazy { SecureSessionStore(appContext) }
    val appSettings by lazy { AppSettingsStore(appContext) }
    val schoolDisplayCache by lazy {
        com.micov.wxxyshall.data.cache.SchoolDisplayCache(
            java.io.File(appContext.filesDir, "school-display-cache")
        )
    }
    val campusCardCache by lazy {
        com.micov.wxxyshall.data.cache.CampusCardCache(
            java.io.File(appContext.filesDir, "campus-card-cache")
        )
    }
    val targetRepository by lazy { TargetRepository(database.targetDao()) }
    val readingRepository by lazy { ReadingRepository(database.readingDao(), json) }
    val pendingPaymentRepository by lazy { PendingPaymentRepository(database.pendingPaymentDao()) }
    private val pacer by lazy { RequestPacer() }
    private val notifications by lazy { NotificationCoordinator(appContext) }
    private val authAlertStore by lazy { AuthAlertStore(appContext) }
    val loginClient by lazy { SchoolLoginClient(DEFAULT_BASE_URL, pacer = pacer) }
    val scheduler by lazy { CollectionScheduler(appContext) }
    private val chargeClients = mutableMapOf<String, SchoolChargeClient>()
    private val cardClients = mutableMapOf<String, SchoolCardClient>()
    val rechargeRepository by lazy {
        RechargeRepository(
            loadSession = { sessionStore.load() },
            pendingRepository = pendingPaymentRepository,
            chargeClientFactory = { session -> chargeClient(session) },
        )
    }

    val collectionStatus by lazy { com.micov.wxxyshall.collector.CollectionStatusStore(appContext) }
    val collector by lazy {
        Collector(
            database = database,
            targetRepository = targetRepository,
            readingRepository = readingRepository,
            notificationDao = database.notificationStateDao(),
            loadSession = { sessionStore.load() },
            invalidateSession = { sessionStore.invalidate(it) },
            chargeClientFactory = { session -> chargeClient(session) },
            notifications = notifications,
            authAlertStore = authAlertStore,
        )
    }

    fun chargeClient(session: SchoolSession): SchoolChargeClient =
        synchronized(chargeClients) {
            chargeClients.getOrPut(session.accessToken) {
                SchoolChargeClient(
                    baseUrl = DEFAULT_BASE_URL,
                    token = session.accessToken,
                    pacer = pacer,
                    json = json,
                )
            }
        }

    fun cardClient(session: SchoolSession): SchoolCardClient =
        synchronized(cardClients) {
            cardClients.getOrPut(session.accessToken) {
                SchoolCardClient(
                    baseUrl = DEFAULT_BASE_URL,
                    token = session.accessToken,
                    pacer = pacer,
                    json = json,
                )
            }
        }

    fun forgetChargeSession(session: SchoolSession) {
        synchronized(chargeClients) { chargeClients.remove(session.accessToken) }
        synchronized(cardClients) { cardClients.remove(session.accessToken) }
    }

    fun clearChargeSessions() {
        synchronized(chargeClients) { chargeClients.clear() }
        synchronized(cardClients) { cardClients.clear() }
    }

    fun resetAuthAlert() {
        authAlertStore.reset()
        notifications.clearAuthExpired()
    }

    fun createNotificationChannels() = notifications.createChannels()

    suspend fun logoutAndClear() {
        val current = sessionStore.load()
        sessionStore.clear()
        if (current != null) forgetChargeSession(current)
    }
}
