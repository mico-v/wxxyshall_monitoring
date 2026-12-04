package com.micov.wxxyshall.data

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import com.micov.wxxyshall.data.local.ReadingDao
import com.micov.wxxyshall.data.local.ReadingEntity
import com.micov.wxxyshall.data.local.toDomain
import com.micov.wxxyshall.data.local.toLiteDomain
import com.micov.wxxyshall.domain.Reading
import com.micov.wxxyshall.domain.ReadingSort
import com.micov.wxxyshall.domain.ReadingTableSummary
import com.micov.wxxyshall.domain.Target
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class ReadingRepository(private val dao: ReadingDao, private val json: Json = Json) {
    fun observe(targetKey: String): Flow<List<Reading>> =
        dao.observeByTarget(targetKey)
            .map { rows -> rows.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)

    fun observeLite(targetKey: String): Flow<List<Reading>> =
        dao.observeByTarget(targetKey)
            .map { rows -> rows.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)

    fun chart(targetKey: String, days: Int): Flow<List<Reading>> =
        dao.observeChart(targetKey, cutoffEpoch(days))
            .map { rows -> rows.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)

    fun observeLatest(): Flow<Map<String, Reading>> =
        dao.observeLatest()
            .map { rows -> rows.associate { it.targetKey to it.toLiteDomain() } }
            .flowOn(Dispatchers.Default)

    fun paged(targetKey: String, days: Int, sort: ReadingSort): Flow<PagingData<Reading>> {
        val cutoff = cutoffEpoch(days)
        return Pager(
                config =
                    PagingConfig(
                        pageSize = 50,
                        initialLoadSize = 100,
                        prefetchDistance = 20,
                        enablePlaceholders = false,
                    ),
                pagingSourceFactory = {
                    when (sort) {
                        ReadingSort.NEWEST -> dao.pagingNewest(targetKey, cutoff)
                        ReadingSort.OLDEST -> dao.pagingOldest(targetKey, cutoff)
                    }
                },
            )
            .flow
            .map { data -> data.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)
    }

    fun summary(targetKey: String, days: Int): Flow<ReadingTableSummary> {
        val cutoff = cutoffEpoch(days)
        return dao.observeSummary(targetKey, cutoff).map {
            ReadingTableSummary(
                sampleCount = it.sampleCount,
                firstEpoch = it.firstEpoch,
                lastEpoch = it.lastEpoch,
                minSurplus = it.minSurplus,
                maxSurplus = it.maxSurplus,
            )
        }
    }

    suspend fun exportCsv(targetKey: String, days: Int, file: File) {
        val cutoff = cutoffEpoch(days)
        val maxId = dao.maxId(targetKey)
        suspend fun scan(consume: (List<Reading>) -> Unit) {
            var epoch = Long.MIN_VALUE
            var id = 0L
            while (true) {
                coroutineContext.ensureActive()
                val batch = dao.exportBatch(targetKey, cutoff, maxId, epoch, id)
                if (batch.isEmpty()) break
                consume(batch.map { it.toDomain() })
                epoch = batch.last().epoch
                id = batch.last().id
            }
        }
        val showKeys = sortedSetOf<String>()
        scan { rows -> rows.forEach { showKeys.addAll(it.show.keys) } }
        try {
            file.bufferedWriter(Charsets.UTF_8).use { writer ->
                com.micov.wxxyshall.domain.writeReadingsCsvHeader(writer, showKeys.toList())
                scan { rows ->
                    com.micov.wxxyshall.domain.writeReadingsCsvRows(writer, rows, showKeys.toList())
                }
            }
        } catch (error: Exception) {
            file.delete()
            throw error
        }
    }

    suspend fun latest(targetKey: String): Reading? = dao.latest(targetKey)?.toDomain()

    suspend fun insert(target: Target, reading: Reading): Reading {
        dao.insert(
            ReadingEntity(
                targetKey = target.key,
                label = target.label,
                campus = target.campus,
                building = target.building,
                room = target.room,
                epoch = reading.epoch,
                surplusCharge = reading.surplusCharge,
                totalUsage = reading.totalUsage,
                showJson = json.encodeToString(reading.show),
                rawJson = json.encodeToString(reading.raw),
            )
        )
        return reading
    }

    private fun cutoffEpoch(days: Int): Long =
        if (days > 0) {
            System.currentTimeMillis() / 1000 - days * 86_400L
        } else {
            0L
        }
}
