package com.micov.wxxyshall.data.cache

import com.micov.wxxyshall.domain.CampusCardAccount
import com.micov.wxxyshall.domain.CampusCardItem
import com.micov.wxxyshall.domain.CampusCardMonthlySummary
import com.micov.wxxyshall.domain.CampusCardOverview
import com.micov.wxxyshall.domain.CampusCardTransaction
import com.micov.wxxyshall.domain.CampusCardTransactionPage
import com.micov.wxxyshall.domain.DailySpendingPoint
import com.micov.wxxyshall.domain.SpendingCategory
import com.micov.wxxyshall.domain.TransactionDirection
import java.io.RandomAccessFile
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CampusCardCacheTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun sampleOverview(rawAccount: String = "202688881234"): CampusCardOverview =
        CampusCardOverview(
            cards =
                listOf(
                    CampusCardItem(
                        name = "校园卡",
                        maskedAccount = rawAccount,
                        balanceCents = 3446,
                        cardBalanceCents = 6916,
                        pendingCents = -3970,
                        debtCents = 0,
                        lost = false,
                        frozen = false,
                        accounts = listOf(CampusCardAccount("电子账户", 500)),
                    )
                ),
            totalBalanceCents = 3446,
            totalDebtCents = 0,
        )

    private fun sampleSummary(month: String): CampusCardMonthlySummary =
        CampusCardMonthlySummary(
            month = month,
            incomeCents = 100,
            expensesCents = 22715,
            daily = listOf(DailySpendingPoint("$month-01", 1909)),
            categories = listOf(SpendingCategory("4", "二维码支付", 20200)),
        )

    private fun samplePage(): CampusCardTransactionPage =
        CampusCardTransactionPage(
            current = 1,
            size = 20,
            pages = 1,
            total = 1,
            records =
                listOf(
                    CampusCardTransaction(
                        time = "2026-12-13 18:12:05",
                        amountCents = 1200,
                        direction = TransactionDirection.EXPENSE,
                        typeId = "4",
                        typeLabel = "二维码支付",
                        merchant = "示例食堂",
                    )
                ),
        )

    @Test
    fun persistsSanitizedOverviewSummaryAndFirstPageAcrossRestarts() = runTest {
        val folder = temporary.newFolder()
        val first = CampusCardCache(folder)
        first.saveOverview("private-sno-001", sampleOverview("202688881234"), 100L)
        first.saveSummary("private-sno-001", sampleSummary("2026-12"), 200L)
        first.saveFirstPage("private-sno-001", "2026-12", samplePage(), 300L)

        val files = folder.listFiles()!!.toList()
        assertEquals(1, files.size)
        assertFalse(files.single().name.contains("private-sno"))
        assertFalse(files.single().readText().contains("202688881234"))

        val restored = CampusCardCache(folder).read("private-sno-001")
        assertEquals("**** 1234", restored.overview!!.primary!!.maskedAccount)
        assertEquals(3446L, restored.overview!!.totalBalanceCents)
        assertEquals(22715L, restored.months["2026-12"]!!.summary!!.expensesCents)
        assertEquals("示例食堂", restored.months["2026-12"]!!.firstPage!!.records.single().merchant)
    }

    @Test
    fun retainsAtMostSixMostRecentlyUpdatedMonths() = runTest {
        val cache = CampusCardCache(temporary.newFolder())
        repeat(8) { index ->
            val month = String.format("2026-%02d", index + 1)
            cache.saveSummary("account", sampleSummary(month), (index + 1).toLong())
        }
        val restored = cache.read("account")
        assertEquals(CampusCardCache.MAX_CACHED_MONTHS, restored.months.size)
        assertFalse(restored.months.containsKey("2026-01"))
        assertFalse(restored.months.containsKey("2026-02"))
        assertTrue(restored.months.containsKey("2026-08"))
    }

    @Test
    fun accountsAreIsolatedAndObsoleteRequestsCannotRecreateClearedCache() = runTest {
        val folder = temporary.newFolder()
        val cache = CampusCardCache(folder)
        cache.saveOverview("user-a", sampleOverview(), 1L)
        cache.saveOverview("user-b", sampleOverview("999900004321"), 2L)

        cache.clear("user-a")
        cache.saveOverview("user-a", sampleOverview(), 3L, isCurrent = { false })

        assertNull(cache.read("user-a").overview)
        assertEquals("**** 4321", cache.read("user-b").overview!!.primary!!.maskedAccount)
    }

    @Test
    fun corruptAndOversizedFilesDegradeGracefully() = runTest {
        val folder = temporary.newFolder()
        val cache = CampusCardCache(folder)
        cache.saveOverview("account", sampleOverview(), 1L)
        val file = folder.listFiles()!!.single()

        file.writeText("{not-json")
        assertNull(cache.read("account").overview)

        RandomAccessFile(file, "rw").use {
            it.setLength(CampusCardCache.DEFAULT_MAX_BYTES + 1L)
        }
        assertNull(cache.read("account").overview)
    }
}
