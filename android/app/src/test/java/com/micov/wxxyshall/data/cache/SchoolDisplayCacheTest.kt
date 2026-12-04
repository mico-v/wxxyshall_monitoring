package com.micov.wxxyshall.data.cache

import com.micov.wxxyshall.domain.Option
import com.micov.wxxyshall.domain.RechargeOrder
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SchoolDisplayCacheTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun order(
        id: String,
        status: Int = 1,
        amount: Double = 10.0,
        date: String = "2026-12-04 08:00:00",
    ) = RechargeOrder(id, amount, amount, status, date, "", "", null, "test", 409, null)

    @Test
    fun restartRestoresBothStatusesAndSchoolOptions() = runTest {
        val folder = temporary.newFolder()
        val first = SchoolDisplayCache(folder)
        first.orders("account-a", 1, listOf(order("paid")), 100)
        first.orders("account-a", 0, listOf(order("pending", 0)), 200)
        first.options("account-a", SchoolOptionKeys.rooms("a", "b"), listOf(Option("r", "宿舍")), 300)
        val restored = SchoolDisplayCache(folder).read("account-a")
        assertEquals("paid", restored.orders[1]!!.orders.single().orderId)
        assertEquals("pending", restored.orders[0]!!.orders.single().orderId)
        assertEquals(100L, restored.orders[1]!!.updatedAt)
        assertEquals(
            "宿舍",
            restored.options[SchoolOptionKeys.rooms("a", "b")]!!.options.single().name,
        )
    }

    @Test
    fun paidRefreshUpsertsAndPreservesOlderHistoryWithoutDuplicates() {
        val old = listOf(order("old"), order("changed"))
        val merged =
            mergeSchoolOrders(
                mapOf(1 to CachedOrderList(old, 1)),
                1,
                listOf(order("new", date = "2026-12-04 09:00:00"), order("changed", amount = 20.0)),
                2,
            )
        assertEquals(listOf("new", "old", "changed"), merged[1]!!.orders.map { it.orderId })
        assertEquals(20.0, merged[1]!!.orders.single { it.orderId == "changed" }.tranAmount, 0.0)
    }

    @Test
    fun pendingRefreshRemovesMissingOrdersRatherThanRetainingGhostPayments() {
        val old = mapOf(0 to CachedOrderList(listOf(order("gone", 0), order("kept", 0)), 1))
        val merged = mergeSchoolOrders(old, 0, listOf(order("kept", 0)), 2)
        assertEquals(listOf("kept"), merged[0]!!.orders.map { it.orderId })
        assertTrue(mergeSchoolOrders(merged, 0, emptyList(), 3)[0]!!.orders.isEmpty())
    }

    @Test
    fun paidOrdersAreRemovedFromCachedPendingList() {
        val old = mapOf(0 to CachedOrderList(listOf(order("settled", 0)), 1))
        val merged = mergeSchoolOrders(old, 1, listOf(order("settled")), 2)
        assertTrue(merged[0]!!.orders.isEmpty())
        assertEquals("settled", merged[1]!!.orders.single().orderId)
    }

    @Test
    fun duplicateAndWrongStatusRowsCannotCorruptBuckets() {
        val merged =
            mergeSchoolOrders(
                emptyMap(),
                1,
                listOf(order("same"), order("same"), order("wrong", 0)),
                1,
            )
        assertEquals(listOf("same"), merged[1]!!.orders.map { it.orderId })
    }

    @Test
    fun accountsAreIsolatedAndLogoutClearsOnlyTheOwner() = runTest {
        val folder = temporary.newFolder()
        val cache = SchoolDisplayCache(folder)
        cache.orders("private-account-a", 1, listOf(order("a")), 1)
        cache.orders("private-account-b", 1, listOf(order("b")), 1)
        assertEquals("a", cache.read("private-account-a").orders[1]!!.orders.single().orderId)
        assertTrue(folder.listFiles()!!.none { it.name.contains("private-account") })
        cache.clear("private-account-a")
        assertTrue(cache.read("private-account-a").orders.isEmpty())
        assertEquals("b", cache.read("private-account-b").orders[1]!!.orders.single().orderId)
    }

    @Test
    fun obsoleteRequestCannotRecreateLoggedOutCache() = runTest {
        val folder = temporary.newFolder()
        val cache = SchoolDisplayCache(folder)
        cache.orders("account", 1, listOf(order("old")), 1)
        cache.clear("account")
        cache.orders("account", 1, listOf(order("late")), 2, isCurrent = { false })
        assertTrue(cache.read("account").orders.isEmpty())
        assertTrue(folder.listFiles()!!.isEmpty())
    }

    @Test
    fun concurrentOrderAndOptionUpdatesDoNotOverwriteEachOther() = runTest {
        val cache = SchoolDisplayCache(temporary.newFolder())
        val orders = async { cache.orders("account", 1, listOf(order("paid")), 1) }
        val options = async {
            cache.options("account", SchoolOptionKeys.CAMPUSES, listOf(Option("a", "校区")), 1)
        }
        orders.await()
        options.await()
        assertEquals(1, cache.read("account").orders.size)
        assertEquals(1, cache.read("account").options.size)
    }

    @Test
    fun corruptAndOversizedCacheAreNonFatal() = runTest {
        val folder = temporary.newFolder()
        val cache = SchoolDisplayCache(folder)
        cache.orders("account", 1, listOf(order("paid")), 1)
        val file = folder.listFiles()!!.single()
        file.writeText("{broken")
        assertTrue(cache.read("account").orders.isEmpty())
        java.io.RandomAccessFile(file, "rw").use { it.setLength(8 * 1024 * 1024 + 1L) }
        assertTrue(cache.read("account").orders.isEmpty())
    }

    @Test
    fun storageFailureDoesNotDiscardNewlyFetchedData() = runTest {
        val notADirectory = temporary.newFile()
        val result =
            SchoolDisplayCache(notADirectory).orders("account", 1, listOf(order("fresh")), 1)
        assertEquals("fresh", result.orders[1]!!.orders.single().orderId)
    }

    @Test
    fun optionBranchesAreBoundedAndHierarchyKeysCannotCollide() = runTest {
        val cache = SchoolDisplayCache(temporary.newFolder())
        repeat(70) {
            cache.options(
                "account",
                SchoolOptionKeys.rooms("campus", "$it"),
                listOf(Option("r", "房间")),
                it.toLong(),
            )
        }
        val saved = cache.read("account")
        assertEquals(64, saved.options.size)
        assertFalse(saved.options.containsKey(SchoolOptionKeys.rooms("campus", "0")))
        assertNotEquals(SchoolOptionKeys.rooms("a|b", "c"), SchoolOptionKeys.rooms("a", "b|c"))
    }
}
