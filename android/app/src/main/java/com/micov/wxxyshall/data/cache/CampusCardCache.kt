package com.micov.wxxyshall.data.cache

import com.micov.wxxyshall.domain.CampusCardMonthlySummary
import com.micov.wxxyshall.domain.CampusCardOverview
import com.micov.wxxyshall.domain.CampusCardTransactionPage
import com.micov.wxxyshall.domain.maskCardAccount
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class CachedCampusCardMonth(
    val summary: CampusCardMonthlySummary? = null,
    val firstPage: CampusCardTransactionPage? = null,
    val updatedAt: Long = 0,
)

@Serializable
data class CampusCardSnapshot(
    val overview: CampusCardOverview? = null,
    val overviewUpdatedAt: Long? = null,
    val months: Map<String, CachedCampusCardMonth> = emptyMap(),
)

/**
 * App-private, read-only display cache for campus card balance and recent monthly bills.
 *
 * Keyed by `SHA-256(sno)` so raw student numbers never appear in file names. Card numbers are
 * re-masked before persistence, and at most [MAX_CACHED_MONTHS] months are retained.
 */
class CampusCardCache(
    private val directory: File,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
) {
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    private fun file(account: String): File {
        require(account.isNotBlank())
        val key =
            MessageDigest.getInstance("SHA-256").digest(account.toByteArray()).joinToString("") {
                "%02x".format(it)
            }
        return File(directory, "$key.json")
    }

    private fun readLocked(account: String): CampusCardSnapshot {
        val file = file(account)
        if (!file.isFile || file.length() > maxBytes) return CampusCardSnapshot()
        return try {
            json.decodeFromString<CampusCardSnapshot>(file.readText())
        } catch (_: IOException) {
            CampusCardSnapshot()
        } catch (_: SerializationException) {
            CampusCardSnapshot()
        }
    }

    suspend fun read(account: String): CampusCardSnapshot =
        withContext(Dispatchers.IO) { mutex.withLock { readLocked(account) } }

    suspend fun saveOverview(
        account: String,
        overview: CampusCardOverview,
        now: Long,
        isCurrent: () -> Boolean = { true },
    ): CampusCardSnapshot {
        val sanitized =
            overview.copy(
                cards =
                    overview.cards.map { card ->
                        card.copy(maskedAccount = maskCardAccount(card.maskedAccount))
                    }
            )
        return update(account, isCurrent) { previous ->
            previous.copy(overview = sanitized, overviewUpdatedAt = now)
        }
    }

    suspend fun saveSummary(
        account: String,
        summary: CampusCardMonthlySummary,
        now: Long,
        isCurrent: () -> Boolean = { true },
    ): CampusCardSnapshot =
        update(account, isCurrent) { previous ->
            val existing = previous.months[summary.month]
            val entry =
                CachedCampusCardMonth(
                    summary = summary,
                    firstPage = existing?.firstPage,
                    updatedAt = now,
                )
            previous.copy(months = boundedMonths(previous.months + (summary.month to entry)))
        }

    suspend fun saveFirstPage(
        account: String,
        month: String,
        firstPage: CampusCardTransactionPage,
        now: Long,
        isCurrent: () -> Boolean = { true },
    ): CampusCardSnapshot =
        update(account, isCurrent) { previous ->
            val existing = previous.months[month]
            val entry =
                CachedCampusCardMonth(
                    summary = existing?.summary,
                    firstPage = firstPage,
                    updatedAt = now,
                )
            previous.copy(months = boundedMonths(previous.months + (month to entry)))
        }

    private fun boundedMonths(
        months: Map<String, CachedCampusCardMonth>
    ): Map<String, CachedCampusCardMonth> =
        months.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, CachedCampusCardMonth>> { it.value.updatedAt }
                    .thenByDescending { it.key }
            )
            .take(MAX_CACHED_MONTHS)
            .associate { it.toPair() }

    private suspend fun update(
        account: String,
        isCurrent: () -> Boolean,
        transform: (CampusCardSnapshot) -> CampusCardSnapshot,
    ): CampusCardSnapshot =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val previous = readLocked(account)
                if (!isCurrent()) return@withLock previous
                val next = transform(previous)
                try {
                    check(directory.isDirectory || directory.mkdirs())
                    val bytes = json.encodeToString(next).toByteArray()
                    if (bytes.size <= maxBytes) {
                        val destination = file(account)
                        val temporary = File(directory, destination.name + ".tmp")
                        try {
                            FileOutputStream(temporary).use {
                                it.write(bytes)
                                it.fd.sync()
                            }
                            check(temporary.renameTo(destination))
                        } finally {
                            temporary.delete()
                        }
                    }
                } catch (_: IOException) {
                    // Cache failures must never fail a successful school request.
                } catch (_: SerializationException) {
                    // Non-fatal read cache failure.
                } catch (_: IllegalStateException) {
                    // Non-fatal read cache failure.
                }
                next
            }
        }

    suspend fun clear(account: String) =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val destination = file(account)
                if (destination.exists() && !destination.delete()) {
                    throw IOException("Cannot clear campus card cache")
                }
                File(directory, destination.name + ".tmp").delete()
            }
        }

    companion object {
        const val MAX_CACHED_MONTHS = 6
        const val DEFAULT_MAX_BYTES = 2 * 1024 * 1024L
    }
}
