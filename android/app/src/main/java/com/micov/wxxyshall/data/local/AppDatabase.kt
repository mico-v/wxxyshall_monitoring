package com.micov.wxxyshall.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities =
        [
            TargetEntity::class,
            ReadingEntity::class,
            NotificationStateEntity::class,
            PendingPaymentEntity::class,
        ],
    version = 3,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    companion object {
        val MIGRATION_1_2 =
            object : Migration(1, 2) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "ALTER TABLE pending_payments ADD COLUMN ownerAccount TEXT NOT NULL DEFAULT ''"
                    )
                    db.execSQL(
                        "ALTER TABLE pending_payments ADD COLUMN campus TEXT NOT NULL DEFAULT ''"
                    )
                    db.execSQL(
                        "ALTER TABLE pending_payments ADD COLUMN building TEXT NOT NULL DEFAULT ''"
                    )
                    db.execSQL(
                        "ALTER TABLE pending_payments ADD COLUMN room TEXT NOT NULL DEFAULT ''"
                    )
                    db.execSQL(
                        "ALTER TABLE pending_payments ADD COLUMN feeItemId INTEGER NOT NULL DEFAULT 409"
                    )
                    db.execSQL(
                        "ALTER TABLE pending_payments ADD COLUMN campusName TEXT NOT NULL DEFAULT ''"
                    )
                    db.execSQL(
                        "ALTER TABLE pending_payments ADD COLUMN buildingName TEXT NOT NULL DEFAULT ''"
                    )
                    db.execSQL(
                        "ALTER TABLE pending_payments ADD COLUMN roomName TEXT NOT NULL DEFAULT ''"
                    )
                    // Legacy payments have no trustworthy account ownership. Retain for manual
                    // recovery,
                    // but never attach them to the next account or automatically submit them.
                    db.execSQL(
                        "UPDATE pending_payments SET stage = 'UNKNOWN' WHERE stage IN ('SUBMITTING', 'PREPARED')"
                    )
                }
            }

        val MIGRATION_2_3 =
            object : Migration(2, 3) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "ALTER TABLE targets ADD COLUMN colorHex TEXT NOT NULL DEFAULT ''"
                    )
                }
            }
    }

    abstract fun targetDao(): TargetDao

    abstract fun readingDao(): ReadingDao

    abstract fun notificationStateDao(): NotificationStateDao

    abstract fun pendingPaymentDao(): PendingPaymentDao
}
