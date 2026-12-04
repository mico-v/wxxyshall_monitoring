package com.micov.wxxyshall.data.local

import androidx.paging.PagingSource
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppDatabaseTest {
    private lateinit var database: AppDatabase

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database =
            Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun storesTargetsAndReturnsLatestReading() = runBlocking {
        val target =
            TargetEntity(
                key = "A|B|C",
                feeItemId = 409,
                appId = 34,
                campus = "A",
                building = "B",
                room = "C",
                label = "测试宿舍",
                pollIntervalMinutes = 60,
                notifyMode = "alert",
                notifyTime = "08:00",
                lowBalanceThreshold = 10.0,
                nextDueAt = 0,
                createdAt = 1,
            )
        database.targetDao().upsert(target)
        database
            .readingDao()
            .insert(
                ReadingEntity(
                    targetKey = target.key,
                    label = target.label,
                    campus = target.campus,
                    building = target.building,
                    room = target.room,
                    epoch = 100,
                    surplusCharge = 12.3,
                    totalUsage = 200.0,
                    showJson = """{"电表总用电量":"200"}""",
                    rawJson = "{}",
                )
            )
        database
            .readingDao()
            .insert(
                ReadingEntity(
                    targetKey = target.key,
                    label = target.label,
                    campus = target.campus,
                    building = target.building,
                    room = target.room,
                    epoch = 200,
                    surplusCharge = 11.8,
                    totalUsage = 201.0,
                    showJson = """{"电表总用电量":"201"}""",
                    rawJson = "{}",
                )
            )

        assertEquals(1, database.targetDao().getAll().size)
        assertEquals(11.8, database.readingDao().latest(target.key)?.surplusCharge ?: 0.0, 0.001)
        assertEquals(1, database.readingDao().observeLatest().first().size)
        assertEquals(1, database.targetDao().due(300).size)
    }

    @Test
    fun paginatesReadingsAndComputesSummary() = runBlocking {
        val targetKey = "A|B|C"
        repeat(5) { index ->
            database
                .readingDao()
                .insert(
                    ReadingEntity(
                        targetKey = targetKey,
                        label = "测试宿舍",
                        campus = "A",
                        building = "B",
                        room = "C",
                        epoch = 100L + index,
                        surplusCharge = 20.0 - index,
                        totalUsage = 100.0 + index,
                        showJson = "{}",
                        rawJson = "{}",
                    )
                )
        }

        val newest =
            database
                .readingDao()
                .pagingNewest(targetKey, 0)
                .load(
                    PagingSource.LoadParams.Refresh(
                        key = null,
                        loadSize = 3,
                        placeholdersEnabled = false,
                    )
                ) as PagingSource.LoadResult.Page
        val summary = database.readingDao().observeSummary(targetKey, 0).first()

        assertEquals(listOf(104L, 103L, 102L), newest.data.map { it.epoch })
        assertEquals(5, summary.sampleCount)
        assertEquals(16.0, summary.minSurplus ?: 0.0, 0.001)
        assertEquals(20.0, summary.maxSurplus ?: 0.0, 0.001)
    }

    private fun sampleTarget() =
        TargetEntity("A|B|C", 409, 34, "A", "B", "C", "测试宿舍", 15, "alert", "08:00", 10.0, 0, 1)

    private fun sampleReading(epoch: Long, balance: Double) =
        ReadingEntity(
            targetKey = "A|B|C",
            label = "测试宿舍",
            campus = "A",
            building = "B",
            room = "C",
            epoch = epoch,
            surplusCharge = balance,
            totalUsage = null,
            showJson = "{}",
            rawJson = "{}",
        )

    @Test
    fun latestTieUsesNewestIdAndDeletedTargetsHaveNoOrphans() = runBlocking {
        database.targetDao().upsert(sampleTarget())
        database.readingDao().insert(sampleReading(100, 20.0))
        database.readingDao().insert(sampleReading(100, 19.0))
        val latest = database.readingDao().observeLatest().first()
        assertEquals(1, latest.size)
        assertEquals(19.0, latest.single().surplusCharge!!, 0.001)
        database.targetDao().deleteWithHistory("A|B|C")
        assertEquals(0, database.readingDao().observeSummary("A|B|C", 0).first().sampleCount)
        assertEquals(0, database.readingDao().observeLatest().first().size)
    }

    @Test
    fun longHistoryUsesRecentProjectionsAndExportsEveryRow() = runBlocking {
        database.targetDao().upsert(sampleTarget())
        database.withTransaction {
            repeat(10005) { database.readingDao().insert(sampleReading(100L + it, it.toDouble())) }
        }
        val recent = database.readingDao().observeByTarget("A|B|C").first()
        assertEquals(500, recent.size)
        assertEquals(10104L, recent.last().epoch)
        val chart = database.readingDao().observeChart("A|B|C", 0).first()
        org.junit.Assert.assertTrue(chart.size <= 500)
        assertEquals(10104L, chart.last().epoch)
        val filtered = database.readingDao().observeChart("A|B|C", 10000).first()
        org.junit.Assert.assertTrue(filtered.all { it.epoch >= 10000 })
        val file =
            java.io.File.createTempFile(
                "history-test",
                ".csv",
                InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,
            )
        try {
            com.micov.wxxyshall.data
                .ReadingRepository(database.readingDao())
                .exportCsv("A|B|C", 0, file)
            assertEquals(10006, file.useLines { it.count() })
        } finally {
            file.delete()
        }
    }

    @Test
    fun versionOneMigrationPreservesHistoryAndQuarantinesLegacyPayments() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val name = "migration-${java.util.UUID.randomUUID()}.db"
        val json =
            instrumentation.context.assets
                .open("com.micov.wxxyshall.data.local.AppDatabase/1.json")
                .bufferedReader()
                .use { org.json.JSONObject(it.readText()).getJSONObject("database") }
        val path = context.getDatabasePath(name)
        path.parentFile!!.mkdirs()
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(path, null).use { old ->
            val entities = json.getJSONArray("entities")
            repeat(entities.length()) { index ->
                val entity = entities.getJSONObject(index)
                old.execSQL(
                    entity
                        .getString("createSql")
                        .replace("\${TABLE_NAME}", entity.getString("tableName"))
                )
                val indices = entity.getJSONArray("indices")
                repeat(indices.length()) { n ->
                    old.execSQL(
                        indices
                            .getJSONObject(n)
                            .getString("createSql")
                            .replace("\${TABLE_NAME}", entity.getString("tableName"))
                    )
                }
            }
            old.execSQL(
                "INSERT INTO targets VALUES ('A|B|C',409,34,'A','B','C','测试',15,'alert','08:00',10,0,1)"
            )
            old.execSQL(
                "INSERT INTO readings VALUES (1,'A|B|C','测试','A','B','C',100,12.3,NULL,'{}','{}')"
            )
            old.execSQL(
                "INSERT INTO pending_payments VALUES ('legacy','A|B|C','测试',10,1,'卡','CARDTSM',0,0,'SUBMITTING',0,1)"
            )
            old.version = 1
        }
        val migrated =
            Room.databaseBuilder(context, AppDatabase::class.java, name)
                .addMigrations(AppDatabase.MIGRATION_1_2)
                .build()
        try {
            assertEquals(12.3, migrated.readingDao().latest("A|B|C")!!.surplusCharge!!, 0.001)
            val legacy = migrated.pendingPaymentDao().get("legacy")!!
            assertEquals("", legacy.ownerAccount)
            assertEquals("UNKNOWN", legacy.stage)
            assertEquals(0, migrated.pendingPaymentDao().forAccount("new-account").size)
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun failedManualCollectionRemainsDueForTheNextRetry() = runBlocking {
        database.targetDao().upsert(sampleTarget().copy(nextDueAt = 999999))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        var requests = 0
        var fail = true
        val fake =
            object : com.micov.wxxyshall.data.remote.ChargeApi {
                override suspend fun queryRoomSnapshot(
                    campus: String,
                    building: String,
                    room: String,
                    feeItemId: Int,
                ): com.micov.wxxyshall.domain.RoomSnapshot {
                    requests++
                    if (fail)
                        throw com.micov.wxxyshall.domain.SchoolException(
                            com.micov.wxxyshall.domain.SchoolErrorKind.UNAVAILABLE,
                            "synthetic network failure",
                        )
                    return com.micov.wxxyshall.domain.RoomSnapshot(
                        com.micov.wxxyshall.domain.Reading(20.0, emptyMap(), emptyMap()),
                        "{}",
                        "A",
                        "B",
                        "C",
                    )
                }

                override suspend fun listOrders(
                    status: Int
                ): List<com.micov.wxxyshall.domain.RechargeOrder> = error("not used")

                override suspend fun getOrder(
                    orderId: String
                ): Pair<
                    com.micov.wxxyshall.domain.RechargeOrder,
                    List<com.micov.wxxyshall.domain.PaymentMethod>,
                > = error("not used")

                override suspend fun createOrder(
                    feeItemId: Int,
                    amount: Double,
                    roomRawMap: String,
                ): String = error("not used")

                override suspend fun getPasswordMap(
                    orderId: String,
                    method: com.micov.wxxyshall.domain.PaymentMethod,
                ): com.micov.wxxyshall.domain.PasswordMap = error("not used")

                override suspend fun submitPassword(
                    orderId: String,
                    method: com.micov.wxxyshall.domain.PaymentMethod,
                    passwordIndexes: String,
                    uuid: String,
                ): kotlinx.serialization.json.JsonObject = error("not used")

                override suspend fun cancelOrder(orderId: String): Unit = error("not used")
            }
        val collector =
            com.micov.wxxyshall.collector.Collector(
                database = database,
                targetRepository = com.micov.wxxyshall.data.TargetRepository(database.targetDao()),
                readingRepository =
                    com.micov.wxxyshall.data.ReadingRepository(database.readingDao()),
                notificationDao = database.notificationStateDao(),
                loadSession = {
                    com.micov.wxxyshall.domain.SchoolSession(
                        "synthetic",
                        expiresIn = 3600,
                        loginTime = System.currentTimeMillis() / 1000,
                        sno = "test",
                    )
                },
                invalidateSession = {},
                chargeClientFactory = { fake },
                notifications = com.micov.wxxyshall.notifications.NotificationCoordinator(context),
                authAlertStore = com.micov.wxxyshall.data.AuthAlertStore(context),
            )
        assertEquals(1, collector.collectAll(1000).failed)
        assertEquals(1, database.targetDao().due(1001).size)
        fail = false
        assertEquals(1, collector.collectDue(1001).success)
        assertEquals(2, requests)
        assertEquals(0, database.targetDao().due(1002).size)
        assertEquals(1, database.readingDao().observeSummary("A|B|C", 0).first().sampleCount)
    }
}
