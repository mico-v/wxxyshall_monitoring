package com.micov.wxxyshall.data.cache

import com.micov.wxxyshall.domain.Option
import com.micov.wxxyshall.domain.RechargeOrder
import com.micov.wxxyshall.domain.parseOrderDateMillis
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable data class CachedOrderList(val orders: List<RechargeOrder>, val updatedAt: Long)

@Serializable data class CachedOptions(val options: List<Option>, val updatedAt: Long)

@Serializable
data class SchoolDisplaySnapshot(
    val orders: Map<Int, CachedOrderList> = emptyMap(),
    val options: Map<String, CachedOptions> = emptyMap(),
)

object SchoolOptionKeys {
    const val CAMPUSES = "campuses"

    fun buildings(campus: String) = Json.encodeToString(listOf("buildings", campus))

    fun rooms(campus: String, building: String) =
        Json.encodeToString(listOf("rooms", campus, building))
}

/** Paid history is incremental; pending lists are authoritative snapshots, never accumulated. */
fun mergeSchoolOrders(
    previous: Map<Int, CachedOrderList>,
    status: Int,
    incoming: List<RechargeOrder>,
    now: Long,
): Map<Int, CachedOrderList> {
    require(status == 0 || status == 1)
    val valid =
        incoming.filter { it.status == status && it.orderId.isNotBlank() }.distinctBy { it.orderId }
    val byId =
        if (status == 1)
            previous[status]?.orders.orEmpty().associateBy { it.orderId }.toMutableMap()
        else mutableMapOf()
    valid.forEach { byId[it.orderId] = it }
    val zone = java.time.ZoneId.of("Asia/Shanghai")
    val dates = byId.mapValues { (_, order) -> parseOrderDateMillis(order.commitDate, zone) ?: 0L }
    val sorted =
        byId.values.sortedWith(
            compareByDescending<RechargeOrder> { dates[it.orderId] ?: 0L }
                .thenByDescending { it.orderId }
        )
    val ids = valid.mapTo(hashSetOf()) { it.orderId }
    return previous.mapValues { (otherStatus, list) ->
        if (otherStatus == status) list
        else list.copy(orders = list.orders.filterNot { it.orderId in ids })
    } + (status to CachedOrderList(sorted, now))
}

/** Non-authoritative, app-private read cache. Never used to approve or submit a payment. */
class SchoolDisplayCache(private val directory: File) {
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val maxBytes = 8 * 1024 * 1024L

    private fun file(account: String): File {
        require(account.isNotBlank())
        val key =
            MessageDigest.getInstance("SHA-256").digest(account.toByteArray()).joinToString("") {
                "%02x".format(it)
            }
        return File(directory, "$key.json")
    }

    private fun readLocked(account: String): SchoolDisplaySnapshot {
        val file = file(account)
        if (!file.isFile || file.length() > maxBytes) return SchoolDisplaySnapshot()
        return try {
            json.decodeFromString<SchoolDisplaySnapshot>(file.readText())
        } catch (_: java.io.IOException) {
            SchoolDisplaySnapshot()
        } catch (_: SerializationException) {
            SchoolDisplaySnapshot()
        }
    }

    suspend fun read(account: String): SchoolDisplaySnapshot =
        withContext(Dispatchers.IO) { mutex.withLock { readLocked(account) } }

    suspend fun orders(
        account: String,
        status: Int,
        orders: List<RechargeOrder>,
        now: Long,
        isCurrent: () -> Boolean = { true },
    ): SchoolDisplaySnapshot =
        update(account, isCurrent) {
            it.copy(orders = mergeSchoolOrders(it.orders, status, orders, now))
        }

    suspend fun options(
        account: String,
        key: String,
        options: List<Option>,
        now: Long,
        isCurrent: () -> Boolean = { true },
    ): SchoolDisplaySnapshot =
        update(account, isCurrent) {
            // Bound option branches; opening a new branch evicts the least recently fetched branch.
            it.copy(
                options =
                    (it.options + (key to CachedOptions(options, now)))
                        .entries
                        .sortedByDescending { entry -> entry.value.updatedAt }
                        .take(64)
                        .associate { entry -> entry.toPair() }
            )
        }

    private suspend fun update(
        account: String,
        isCurrent: () -> Boolean,
        transform: (SchoolDisplaySnapshot) -> SchoolDisplaySnapshot,
    ): SchoolDisplaySnapshot =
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
                            java.io.FileOutputStream(temporary).use {
                                it.write(bytes)
                                it.fd.sync()
                            }
                            check(temporary.renameTo(destination))
                        } finally {
                            temporary.delete()
                        }
                    }
                } catch (_: java.io.IOException) {
                    // Cache/storage failures must not turn a successful school request into a
                    // failure.
                } catch (_: SerializationException) {
                    // Malformed/non-finite display data must not break the network result.
                } catch (_: IllegalStateException) {
                    // A read cache is optional; the newly fetched data is still returned to the UI.
                }
                next
            }
        }

    suspend fun clear(account: String) =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val destination = file(account)
                if (destination.exists() && !destination.delete())
                    throw java.io.IOException("Cannot clear display cache")
                File(directory, destination.name + ".tmp").delete()
            }
        }
}
