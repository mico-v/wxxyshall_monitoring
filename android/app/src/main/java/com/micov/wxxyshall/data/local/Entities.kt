package com.micov.wxxyshall.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "targets")
data class TargetEntity(
    @PrimaryKey val key: String,
    val feeItemId: Int,
    val appId: Int,
    val campus: String,
    val building: String,
    val room: String,
    val label: String,
    val pollIntervalMinutes: Int,
    val notifyMode: String,
    val notifyTime: String,
    val lowBalanceThreshold: Double,
    val nextDueAt: Long,
    val createdAt: Long,
    @ColumnInfo(defaultValue = "''") val colorHex: String = "",
)

@Entity(
    tableName = "readings",
    indices = [Index(value = ["targetKey", "epoch"]), Index(value = ["epoch"])],
)
data class ReadingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val targetKey: String,
    val label: String,
    val campus: String,
    val building: String,
    val room: String,
    val epoch: Long,
    val surplusCharge: Double?,
    val totalUsage: Double?,
    val showJson: String,
    val rawJson: String,
)

data class ReadingSummaryProjection(
    val sampleCount: Int,
    val firstEpoch: Long?,
    val lastEpoch: Long?,
    val minSurplus: Double?,
    val maxSurplus: Double?,
)

@Entity(tableName = "notification_state")
data class NotificationStateEntity(
    @PrimaryKey val targetKey: String,
    val wasLow: Boolean = false,
    val lastDailyDay: String = "",
)

@Entity(tableName = "pending_payments")
data class PendingPaymentEntity(
    @PrimaryKey val orderId: String,
    val targetKey: String,
    val roomLabel: String,
    val amount: Double,
    val payId: Int,
    val methodName: String,
    val methodCode: String,
    val methodNoPassword: Int,
    val methodChooseAccount: Boolean,
    @ColumnInfo(defaultValue = "''") val campusName: String = "",
    @ColumnInfo(defaultValue = "''") val buildingName: String = "",
    @ColumnInfo(defaultValue = "''") val roomName: String = "",
    @ColumnInfo(defaultValue = "''") val ownerAccount: String = "",
    @ColumnInfo(defaultValue = "''") val campus: String = "",
    @ColumnInfo(defaultValue = "''") val building: String = "",
    @ColumnInfo(defaultValue = "''") val room: String = "",
    @ColumnInfo(defaultValue = "409") val feeItemId: Int = 409,
    val stage: String,
    val expiresAt: Long,
    val createdAt: Long,
)

/** Hot-path projections deliberately omit the potentially large JSON blobs. */
data class ReadingLiteProjection(
    val id: Long,
    val epoch: Long,
    val surplusCharge: Double?,
    val totalUsage: Double?,
)

data class TargetLatestReadingProjection(
    val id: Long,
    val targetKey: String,
    val epoch: Long,
    val surplusCharge: Double?,
    val totalUsage: Double?,
)
