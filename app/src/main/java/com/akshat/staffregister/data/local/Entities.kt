package com.akshat.staffregister.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.akshat.staffregister.domain.model.AttendanceStatus
import com.akshat.staffregister.domain.model.BillStatus
import com.akshat.staffregister.domain.model.LedgerType
import com.akshat.staffregister.domain.model.PartyType
import com.akshat.staffregister.domain.model.PaymentMode
import com.akshat.staffregister.domain.model.PricingUnit
import com.akshat.staffregister.domain.model.RegisterBook
import com.akshat.staffregister.domain.model.RegisterEntryType
import androidx.room.ColumnInfo

@Entity(tableName = "employees")
data class EmployeeEntity(
    @PrimaryKey val id: String,
    val name: String,
    val isActive: Boolean = true,
    val notes: String? = null,
    val createdAt: Long,
    val updatedAt: Long
)

/**
 * Effective-dated daily wage. The rate for a date is the row with the latest
 * effectiveFrom <= that date. No row = "wage setup incomplete".
 */
@Entity(
    tableName = "wage_rates",
    foreignKeys = [ForeignKey(
        entity = EmployeeEntity::class,
        parentColumns = ["id"], childColumns = ["employeeId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index(value = ["employeeId", "effectiveFrom"], unique = true)]
)
data class WageRateEntity(
    @PrimaryKey val id: String,
    val employeeId: String,
    val effectiveFrom: String,      // YYYY-MM-DD
    val dailyWagePaise: Long
)

@Entity(
    tableName = "attendance",
    foreignKeys = [ForeignKey(
        entity = EmployeeEntity::class,
        parentColumns = ["id"], childColumns = ["employeeId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index(value = ["employeeId", "workDate"], unique = true)]
)
data class AttendanceEntity(
    @PrimaryKey val id: String,
    val employeeId: String,
    val workDate: String,                       // YYYY-MM-DD
    val firstHalf: AttendanceStatus? = null,    // null = Unmarked
    val secondHalf: AttendanceStatus? = null,   // null = Unmarked
    val appliedDailyWagePaise: Long? = null,    // rate snapshot used for this day's wage
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "ledger_transactions",
    foreignKeys = [
        ForeignKey(
            entity = EmployeeEntity::class,
            parentColumns = ["id"], childColumns = ["employeeId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = AttendanceEntity::class,
            parentColumns = ["id"], childColumns = ["attendanceRecordId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["employeeId", "transactionDate"]),
        // One wage credit per attendance record (NULLs, i.e. manual payments, are allowed many times).
        Index(value = ["attendanceRecordId"], unique = true)
    ]
)
data class LedgerTransactionEntity(
    @PrimaryKey val id: String,
    val employeeId: String,
    val transactionDate: String,        // YYYY-MM-DD
    val type: LedgerType,
    val signedAmountPaise: Long,        // + wage earned, - payment/advance
    val note: String? = null,
    val attendanceRecordId: String? = null,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(tableName = "audit_log")
data class AuditLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val entityType: String,
    val entityId: String,
    val action: String,
    val beforeValue: String? = null,
    val afterValue: String? = null,
    val changedAt: Long
)

// ----- Register lateral (database version 2; links added in version 3) -----

/** A customer or supplier, kept in the main register or the local register. */
@Entity(tableName = "parties", indices = [Index(value = ["book"])])
data class PartyEntity(
    @PrimaryKey val id: String,
    val name: String,
    val type: PartyType,
    val book: RegisterBook,
    val phone: String? = null,
    val note: String? = null,
    val isArchived: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
    /** The same person's party of the other type (database version 3, owner decision 20). */
    val linkedPartyId: String? = null
)

/**
 * One line of the daily page. Exactly one of [partyId] or [oneOffName] is set; a one-off name is
 * only allowed when the entry is [settledToday].
 *
 * Every entry is on the Daily Panna of its date. It is in the register, where it counts towards the
 * party's balance, only when it is [carriedOver]. An entry that is neither settled nor carried over
 * is waiting: the owner settles it or carries it over. A settled entry is never in the register.
 */
@Entity(
    tableName = "register_entries",
    foreignKeys = [ForeignKey(
        entity = PartyEntity::class,
        parentColumns = ["id"], childColumns = ["partyId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [
        Index(value = ["partyId", "entryDate"]),
        Index(value = ["entryDate"]),
        Index(value = ["billId", "type"], unique = true)
    ]
)
data class RegisterEntryEntity(
    @PrimaryKey val id: String,
    val partyId: String? = null,
    val oneOffName: String? = null,
    val entryDate: String,              // YYYY-MM-DD
    val type: RegisterEntryType,
    val signedAmountPaise: Long,        // sign follows the type; see RegisterEntryType
    val settledToday: Boolean = false,
    val note: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    /** For a set-off: the matching entry on the linked party's side (database version 3). */
    val pairedEntryId: String? = null,
    /**
     * The credit or part-paid bill that made this entry (database version 6). Such entries are
     * read-only in the register and are removed when the bill is cancelled. A bill makes at most
     * one entry of each type (its Credit sale and, when part paid, its Payment received).
     */
    val billId: String? = null,
    /**
     * In the register (database version 8). Entries from before this version were all in the
     * register unless settled, which the upgrade keeps.
     */
    @ColumnInfo(defaultValue = "1")
    val carriedOver: Boolean = !settledToday
) {
    /** On the Daily Panna only, still to be settled or carried over. */
    val isWaiting: Boolean get() = !settledToday && !carriedOver
}

// ----- Billing lateral: the item catalogue (database version 4) -----

/** An owner-made category of items (Grains, Oil, Spices …). Lower sortOrder comes first. */
@Entity(tableName = "item_categories")
data class ItemCategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val sortOrder: Int
)

/**
 * One line of the price list. The price is for one [pricingUnit] (a pack carries a [packLabel]
 * such as bag or tin). There is no stock quantity: this is a price list, not a stock register.
 * Deleting a category leaves its items without one.
 */
@Entity(
    tableName = "items",
    foreignKeys = [ForeignKey(
        entity = ItemCategoryEntity::class,
        parentColumns = ["id"], childColumns = ["categoryId"],
        onDelete = ForeignKey.SET_NULL
    )],
    indices = [Index(value = ["categoryId"])]
)
data class ItemEntity(
    @PrimaryKey val id: String,
    val name: String,
    val categoryId: String? = null,
    val pricingUnit: PricingUnit,
    val packLabel: String? = null,
    val pricePaise: Long,
    val isArchived: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long
)

// ----- Billing lateral: bills (database version 5) -----

/**
 * One generated bill. It can be edited and keeps its number (Phase B5); a cancelled one ([status]) is
 * kept and no longer changes. The totals are a copy of what was printed. [customerName] is copied too (null for a walk-in), so a
 * renamed or deleted party never changes an old bill; [partyId] only links a saved party.
 * [creditPaise] is the part left on credit and [creditBook] the register it went to (Phase B4);
 * [paidMode] is empty when nothing was paid. [imagePath] is filled from Phase B3. [editedAt] is the
 * time of the latest edit (Phase B5, database version 7); empty until the bill is first edited.
 */
@Entity(
    tableName = "bills",
    foreignKeys = [ForeignKey(
        entity = PartyEntity::class,
        parentColumns = ["id"], childColumns = ["partyId"],
        onDelete = ForeignKey.SET_NULL
    )],
    indices = [Index(value = ["billNumber"], unique = true), Index(value = ["billDate"]), Index(value = ["partyId"])]
)
data class BillEntity(
    @PrimaryKey val id: String,
    val billNumber: Int,
    val billDate: String,
    val createdAt: Long,
    val updatedAt: Long,
    val partyId: String? = null,
    val customerName: String? = null,
    val subtotalPaise: Long,
    val discountPaise: Long,
    val roundOffPaise: Long,
    val totalPaise: Long,
    val paidPaise: Long,
    val paidMode: PaymentMode? = null,
    val creditPaise: Long = 0,
    val creditBook: RegisterBook? = null,
    val status: BillStatus = BillStatus.ACTIVE,
    val imagePath: String? = null,
    val editedAt: Long? = null
)

/**
 * One line of a bill. The item's name, unit and rate are copied in, so a later price or name
 * change never alters an old bill. Quantity is in thousandths: grams or ml for loose items,
 * 1000 per piece or pack.
 */
@Entity(
    tableName = "bill_lines",
    foreignKeys = [
        ForeignKey(entity = BillEntity::class, parentColumns = ["id"], childColumns = ["billId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = ItemEntity::class, parentColumns = ["id"], childColumns = ["itemId"], onDelete = ForeignKey.SET_NULL)
    ],
    indices = [Index(value = ["billId"]), Index(value = ["itemId"])]
)
data class BillLineEntity(
    @PrimaryKey val id: String,
    val billId: String,
    val lineNo: Int,
    val itemId: String? = null,
    val itemName: String,
    val pricingUnit: PricingUnit,
    val packLabel: String? = null,
    val quantityMilli: Long,
    val ratePaise: Long,
    val amountPaise: Long
)
