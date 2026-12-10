package com.micov.wxxyshall.data.local

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface TargetDao {
    @Query("SELECT * FROM targets ORDER BY createdAt ASC")
    fun observeAll(): Flow<List<TargetEntity>>

    @Query("SELECT * FROM targets ORDER BY createdAt ASC") suspend fun getAll(): List<TargetEntity>

    @Query("SELECT * FROM targets WHERE key = :key") suspend fun get(key: String): TargetEntity?

    @Query("SELECT * FROM targets WHERE nextDueAt <= :now ORDER BY createdAt ASC")
    suspend fun due(now: Long): List<TargetEntity>

    @Upsert suspend fun upsert(target: TargetEntity)

    @Query("UPDATE targets SET nextDueAt = :nextDueAt WHERE key = :key")
    suspend fun updateNextDue(key: String, nextDueAt: Long)

    @Query("DELETE FROM targets WHERE key = :key") suspend fun delete(key: String)

    @Transaction
    suspend fun deleteWithHistory(key: String) {
        deleteReadings(key)
        deleteNotificationState(key)
        delete(key)
    }

    @Query("DELETE FROM readings WHERE targetKey = :key") suspend fun deleteReadings(key: String)

    @Query("DELETE FROM notification_state WHERE targetKey = :key")
    suspend fun deleteNotificationState(key: String)
}

@Dao
interface ReadingDao {
    @Insert suspend fun insert(reading: ReadingEntity): Long

    @Query(
        "SELECT id, epoch, surplusCharge, totalUsage FROM (SELECT id, epoch, surplusCharge, totalUsage FROM readings WHERE targetKey = :key ORDER BY epoch DESC, id DESC LIMIT 500) ORDER BY epoch ASC, id ASC"
    )
    fun observeByTarget(key: String): Flow<List<ReadingLiteProjection>>

    @Query(
        """
        SELECT id, epoch, surplusCharge, totalUsage FROM readings WHERE id IN (
            SELECT MAX(id) FROM readings
            WHERE targetKey = :key AND (:cutoffEpoch = 0 OR epoch >= :cutoffEpoch)
            GROUP BY epoch / MAX(1, (
                SELECT (MAX(epoch) - MIN(epoch)) / 498 + 1 FROM readings
                WHERE targetKey = :key AND (:cutoffEpoch = 0 OR epoch >= :cutoffEpoch)
            ))
        ) ORDER BY epoch ASC, id ASC
    """
    )
    fun observeChart(key: String, cutoffEpoch: Long): Flow<List<ReadingLiteProjection>>

    @Query("SELECT COALESCE(MAX(id), 0) FROM readings WHERE targetKey = :key")
    suspend fun maxId(key: String): Long

    @Query(
        """
        SELECT * FROM readings WHERE targetKey = :key AND id <= :maxId
        AND (:cutoffEpoch = 0 OR epoch >= :cutoffEpoch)
        AND (epoch > :afterEpoch OR (epoch = :afterEpoch AND id > :afterId))
        ORDER BY epoch ASC, id ASC LIMIT 500
    """
    )
    suspend fun exportBatch(
        key: String,
        cutoffEpoch: Long,
        maxId: Long,
        afterEpoch: Long,
        afterId: Long,
    ): List<ReadingEntity>

    @Query(
        """
        SELECT * FROM readings
        WHERE targetKey = :key AND (:cutoffEpoch = 0 OR epoch >= :cutoffEpoch)
        ORDER BY epoch DESC, id DESC
        """
    )
    fun pagingNewest(key: String, cutoffEpoch: Long): PagingSource<Int, ReadingEntity>

    @Query(
        """
        SELECT * FROM readings
        WHERE targetKey = :key AND (:cutoffEpoch = 0 OR epoch >= :cutoffEpoch)
        ORDER BY epoch ASC, id ASC
        """
    )
    fun pagingOldest(key: String, cutoffEpoch: Long): PagingSource<Int, ReadingEntity>

    @Query(
        """
        SELECT COUNT(*) AS sampleCount,
               MIN(epoch) AS firstEpoch,
               MAX(epoch) AS lastEpoch,
               MIN(surplusCharge) AS minSurplus,
               MAX(surplusCharge) AS maxSurplus
        FROM readings
        WHERE targetKey = :key AND (:cutoffEpoch = 0 OR epoch >= :cutoffEpoch)
        """
    )
    fun observeSummary(key: String, cutoffEpoch: Long): Flow<ReadingSummaryProjection>

    @Query(
        """
        SELECT * FROM readings
        WHERE targetKey = :key AND (:cutoffEpoch = 0 OR epoch >= :cutoffEpoch)
        ORDER BY epoch ASC, id ASC
        """
    )
    suspend fun exportRows(key: String, cutoffEpoch: Long): List<ReadingEntity>

    @Query("SELECT * FROM readings WHERE targetKey = :key ORDER BY epoch DESC, id DESC LIMIT 1")
    suspend fun latest(key: String): ReadingEntity?

    @Query(
        """
        SELECT r.id, r.targetKey, r.epoch, r.surplusCharge, r.totalUsage
        FROM targets t JOIN readings r ON r.id = (
            SELECT newest.id FROM readings newest WHERE newest.targetKey = t.key
            ORDER BY newest.epoch DESC, newest.id DESC LIMIT 1
        )
        """
    )
    fun observeLatest(): Flow<List<TargetLatestReadingProjection>>
}

@Dao
interface NotificationStateDao {
    @Query("SELECT * FROM notification_state WHERE targetKey = :key")
    suspend fun get(key: String): NotificationStateEntity?

    @Upsert suspend fun upsert(state: NotificationStateEntity)
}

@Dao
interface PendingPaymentDao {
    @Transaction
    suspend fun replace(oldOrderId: String, payment: PendingPaymentEntity) {
        upsert(payment)
        if (oldOrderId != payment.orderId) delete(oldOrderId)
    }

    @Upsert suspend fun upsert(payment: PendingPaymentEntity)

    @Query("SELECT * FROM pending_payments WHERE orderId = :orderId")
    suspend fun get(orderId: String): PendingPaymentEntity?

    @Query("SELECT * FROM pending_payments WHERE ownerAccount = :account ORDER BY createdAt DESC")
    fun observeForAccount(account: String): Flow<List<PendingPaymentEntity>>

    @Query("SELECT * FROM pending_payments WHERE ownerAccount = :account ORDER BY createdAt DESC")
    suspend fun forAccount(account: String): List<PendingPaymentEntity>

    @Query(
        "UPDATE pending_payments SET stage = 'UNKNOWN' WHERE ownerAccount = :account AND stage = 'SUBMITTING'"
    )
    suspend fun recoverInterrupted(account: String)

    @Query("DELETE FROM pending_payments WHERE orderId = :orderId")
    suspend fun delete(orderId: String)

    @Query(
        "DELETE FROM pending_payments WHERE expiresAt < :now AND stage IN ('CREATED', 'PREPARED')"
    )
    suspend fun deleteExpired(now: Long)
}
