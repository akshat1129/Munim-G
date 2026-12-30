package com.akshat.staffregister.data.local

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        EmployeeEntity::class,
        WageRateEntity::class,
        AttendanceEntity::class,
        LedgerTransactionEntity::class,
        AuditLogEntity::class,
        PartyEntity::class,
        RegisterEntryEntity::class,
        ItemCategoryEntity::class,
        ItemEntity::class,
        BillEntity::class,
        BillLineEntity::class
    ],
    version = 9,
    exportSchema = true,
    // Upgrades preserve the shop's records. Version 9 consolidates linked sale/payment pairs.
    // Never add a destructive fallback here.
    autoMigrations = [
        AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6), AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8, spec = StaffDatabase.SettledStayOut::class),
        AutoMigration(from = 8, to = 9, spec = StaffDatabase.NetBillCredit::class)
    ]
)
abstract class StaffDatabase : RoomDatabase() {
    abstract fun employeeDao(): EmployeeDao
    abstract fun wageRateDao(): WageRateDao
    abstract fun attendanceDao(): AttendanceDao
    abstract fun ledgerDao(): LedgerDao
    abstract fun auditDao(): AuditDao
    abstract fun backupDao(): BackupDao
    abstract fun registerDao(): RegisterDao
    abstract fun catalogueDao(): CatalogueDao
    abstract fun billDao(): BillDao

    /**
     * Version 8 adds "carriedOver", on for every existing entry: they were all in the register
     * already. Only entries settled the same day were not, so theirs is turned off.
     */
    class SettledStayOut : AutoMigrationSpec {
        override fun onPostMigrate(db: SupportSQLiteDatabase) {
            db.execSQL("UPDATE register_entries SET carriedOver = 0 WHERE settledToday = 1")
        }
    }

    /** Keep the sale id, date and settlement/carry-over flags. Standalone payments have no bill id. */
    class NetBillCredit : AutoMigrationSpec {
        override fun onPostMigrate(db: SupportSQLiteDatabase) {
            db.execSQL("""
                UPDATE register_entries SET signedAmountPaise =
                    (SELECT creditPaise FROM bills WHERE bills.id = register_entries.billId)
                WHERE type = 'CREDIT_SALE' AND billId IN (SELECT id FROM bills WHERE paidPaise > 0 AND creditPaise > 0)
            """.trimIndent())
            db.execSQL("""
                DELETE FROM register_entries WHERE type = 'PAYMENT_RECEIVED'
                AND billId IN (SELECT id FROM bills WHERE paidPaise > 0 AND creditPaise > 0)
            """.trimIndent())
        }
    }

    companion object {
        fun build(context: Context): StaffDatabase =
            Room.databaseBuilder(context.applicationContext, StaffDatabase::class.java, "staff_register.db")
                .build()
    }
}
