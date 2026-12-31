package com.akshat.staffregister.data.local

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import com.akshat.staffregister.domain.model.BillStatus
import com.akshat.staffregister.domain.model.PaymentMode
import com.akshat.staffregister.domain.model.RegisterBook
import com.akshat.staffregister.domain.model.RegisterEntryType
import kotlinx.coroutines.flow.Flow

@Dao
interface EmployeeDao {
    @Insert suspend fun insert(employee: EmployeeEntity)
    @Update suspend fun update(employee: EmployeeEntity)

    // Stable order: insertion order.
    @Query("SELECT * FROM employees WHERE isActive = 1 ORDER BY createdAt ASC, name ASC")
    fun observeActive(): Flow<List<EmployeeEntity>>

    @Query("SELECT * FROM employees WHERE isActive = 0 ORDER BY name ASC")
    fun observeInactive(): Flow<List<EmployeeEntity>>

    @Query("SELECT * FROM employees WHERE id = :id")
    suspend fun getById(id: String): EmployeeEntity?

    @Query("SELECT * FROM employees WHERE id = :id")
    fun observeById(id: String): Flow<EmployeeEntity?>

    /** Permanent delete. Foreign keys cascade to rates, attendance and ledger rows. */
    @Query("DELETE FROM employees WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface WageRateDao {
    // Replace on the (employeeId, effectiveFrom) unique index: setting a rate twice on one date overwrites.
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(rate: WageRateEntity)

    @Query(
        "SELECT * FROM wage_rates WHERE employeeId = :employeeId AND effectiveFrom <= :date " +
            "ORDER BY effectiveFrom DESC LIMIT 1"
    )
    suspend fun rateOn(employeeId: String, date: String): WageRateEntity?

    @Query("SELECT * FROM wage_rates WHERE employeeId = :employeeId ORDER BY effectiveFrom DESC")
    fun observeRates(employeeId: String): Flow<List<WageRateEntity>>

    @Query("SELECT DISTINCT employeeId FROM wage_rates")
    fun observeEmployeeIdsWithRates(): Flow<List<String>>
}

@Dao
interface AttendanceDao {
    @Upsert suspend fun upsert(record: AttendanceEntity)

    @Query("SELECT * FROM attendance WHERE employeeId = :employeeId AND workDate = :date")
    suspend fun find(employeeId: String, date: String): AttendanceEntity?

    @Query("SELECT * FROM attendance WHERE workDate = :date")
    fun observeForDate(date: String): Flow<List<AttendanceEntity>>

    @Query(
        "SELECT * FROM attendance WHERE employeeId = :employeeId " +
            "AND workDate >= :startInclusive AND workDate < :endExclusive ORDER BY workDate ASC"
    )
    fun observeForRange(employeeId: String, startInclusive: String, endExclusive: String): Flow<List<AttendanceEntity>>

    /** Attendance saved while the employee had no wage rate yet. */
    @Query("SELECT * FROM attendance WHERE employeeId = :employeeId AND appliedDailyWagePaise IS NULL")
    suspend fun findWithoutRate(employeeId: String): List<AttendanceEntity>

    /** Count of active employees whose first half is still unmarked on [date] (for reminders). */
    @Query(
        "SELECT COUNT(*) FROM employees e WHERE e.isActive = 1 AND NOT EXISTS (" +
            "SELECT 1 FROM attendance a WHERE a.employeeId = e.id AND a.workDate = :date " +
            "AND a.firstHalf IS NOT NULL)"
    )
    suspend fun countUnmarkedFirstHalf(date: String): Int

    @Query(
        "SELECT COUNT(*) FROM employees e WHERE e.isActive = 1 AND NOT EXISTS (" +
            "SELECT 1 FROM attendance a WHERE a.employeeId = e.id AND a.workDate = :date " +
            "AND a.secondHalf IS NOT NULL)"
    )
    suspend fun countUnmarkedSecondHalf(date: String): Int
}

data class EmployeeBalanceRow(val employeeId: String, val balancePaise: Long)

@Dao
interface LedgerDao {
    @Insert suspend fun insert(tx: LedgerTransactionEntity)
    @Update suspend fun update(tx: LedgerTransactionEntity)

    @Query("DELETE FROM ledger_transactions WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT * FROM ledger_transactions WHERE id = :id")
    suspend fun getById(id: String): LedgerTransactionEntity?

    @Query("SELECT * FROM ledger_transactions WHERE attendanceRecordId = :attendanceId")
    suspend fun getByAttendanceId(attendanceId: String): LedgerTransactionEntity?

    @Query(
        "SELECT * FROM ledger_transactions WHERE employeeId = :employeeId " +
            "ORDER BY transactionDate ASC, createdAt ASC"
    )
    fun observeForEmployee(employeeId: String): Flow<List<LedgerTransactionEntity>>

    @Query("SELECT COALESCE(SUM(signedAmountPaise), 0) FROM ledger_transactions WHERE employeeId = :employeeId")
    fun observeBalance(employeeId: String): Flow<Long>

    @Query("SELECT COALESCE(SUM(signedAmountPaise), 0) FROM ledger_transactions WHERE employeeId = :employeeId")
    suspend fun getBalance(employeeId: String): Long

    /** Employees with no transactions are absent from this list: treat them as 0. */
    @Query("SELECT employeeId, SUM(signedAmountPaise) AS balancePaise FROM ledger_transactions GROUP BY employeeId")
    fun observeAllBalances(): Flow<List<EmployeeBalanceRow>>
}

@Dao
interface AuditDao {
    @Insert suspend fun insert(entry: AuditLogEntity)
}

/** A party's balance: settled-today entries never count (see RegisterBalances). */
data class PartyBalanceRow(val partyId: String, val balancePaise: Long)

/** A party's latest register entry, for the line under its name in the lists. */
data class LatestEntryRow(
    val partyId: String,
    val type: RegisterEntryType,
    val signedAmountPaise: Long,
    val entryDate: String,
    val billNumber: Int?
)

/** Parties and register entries. */
/** The checkout payment contributes to Money in without becoming a second ledger entry. */
data class DailyRow(@Embedded val entry: RegisterEntryEntity, val paidAtCheckout: Long)

@Dao
interface RegisterDao {
    @Insert suspend fun insertParty(party: PartyEntity)
    @Update suspend fun updateParty(party: PartyEntity)

    @Query("SELECT * FROM parties WHERE id = :id")
    suspend fun getParty(id: String): PartyEntity?

    @Query("SELECT * FROM parties WHERE id = :id")
    fun observeParty(id: String): Flow<PartyEntity?>

    /** Every party, archived included; the lists filter by book and archive state. */
    @Query("SELECT * FROM parties ORDER BY name COLLATE NOCASE ASC")
    fun observeAllParties(): Flow<List<PartyEntity>>

    @Query("SELECT * FROM parties")
    suspend fun allParties(): List<PartyEntity>

    /** Permanent delete. The foreign key cascades to the party's register entries. */
    @Query("DELETE FROM parties WHERE id = :id")
    suspend fun deleteParty(id: String)

    @Query(
        "SELECT partyId, SUM(signedAmountPaise) AS balancePaise FROM register_entries " +
            "WHERE partyId IS NOT NULL AND settledToday = 0 AND carriedOver = 1 GROUP BY partyId"
    )
    fun observePartyBalances(): Flow<List<PartyBalanceRow>>

    /** What each party's entries still waiting on the Daily Panna would add to its balance. */
    @Query(
        "SELECT partyId, SUM(signedAmountPaise) AS balancePaise FROM register_entries " +
            "WHERE partyId IS NOT NULL AND settledToday = 0 AND carriedOver = 0 GROUP BY partyId"
    )
    fun observePartyWaiting(): Flow<List<PartyBalanceRow>>

    /** The balance in the register: carried-over entries only. */
    @Query(
        "SELECT COALESCE(SUM(signedAmountPaise), 0) FROM register_entries " +
            "WHERE partyId = :partyId AND settledToday = 0 AND carriedOver = 1"
    )
    suspend fun partyBalance(partyId: String): Long

    @Query(
        "SELECT COALESCE(SUM(signedAmountPaise), 0) FROM register_entries " +
            "WHERE partyId = :partyId AND settledToday = 0 AND carriedOver = 0"
    )
    suspend fun partyWaiting(partyId: String): Long

    /** Goods less the money and discounts for them, among a party's settled entries of one day. */
    @Query(
        "SELECT COALESCE(SUM(signedAmountPaise), 0) FROM register_entries " +
            "WHERE partyId = :partyId AND entryDate = :date AND settledToday = 1"
    )
    suspend fun settledNet(partyId: String, date: String): Long

    /** How many entries are waiting on the Daily Panna, on any day. */
    @Query("SELECT COUNT(*) FROM register_entries WHERE settledToday = 0 AND carriedOver = 0")
    suspend fun waitingCount(): Int

    @Query("SELECT COUNT(*) FROM register_entries WHERE settledToday = 0 AND carriedOver = 0")
    fun observeWaitingCount(): Flow<Int>

    /**
     * The carry-over list: everything of [today], whatever is still waiting from other days, and
     * what was settled on those days. In the order it was written.
     */
    @Query(
        "SELECT * FROM register_entries WHERE entryDate = :today OR (settledToday = 0 AND carriedOver = 0) OR " +
            "(settledToday = 1 AND entryDate IN (SELECT entryDate FROM register_entries WHERE settledToday = 0 AND carriedOver = 0)) " +
            "ORDER BY entryDate ASC, createdAt ASC, rowid ASC"
    )
    fun observeCarryOverList(today: String): Flow<List<RegisterEntryEntity>>

    @Query("SELECT type FROM register_entries WHERE partyId = :partyId")
    suspend fun entryTypesFor(partyId: String): List<RegisterEntryType>

    @Query("SELECT * FROM register_entries WHERE id = :id")
    suspend fun getEntry(id: String): RegisterEntryEntity?

    @Query("SELECT * FROM parties WHERE book = :book AND isArchived = 0 ORDER BY name COLLATE NOCASE ASC")
    fun observeParties(book: RegisterBook): Flow<List<PartyEntity>>

    @Insert suspend fun insertEntry(entry: RegisterEntryEntity)
    @Update suspend fun updateEntry(entry: RegisterEntryEntity)

    @Query("DELETE FROM register_entries WHERE id = :id")
    suspend fun deleteEntry(id: String)

    @Query("SELECT * FROM register_entries WHERE entryDate = :date ORDER BY createdAt ASC, rowid ASC")
    fun observeEntriesOn(date: String): Flow<List<RegisterEntryEntity>>

    @Query(
        "SELECT e.*, COALESCE(b.paidPaise, 0) AS paidAtCheckout FROM register_entries e " +
            "LEFT JOIN bills b ON b.id = e.billId WHERE e.entryDate = :date ORDER BY e.createdAt, e.rowid"
    )
    fun observeDailyRows(date: String): Flow<List<DailyRow>>

    @Query("SELECT * FROM register_entries WHERE partyId = :partyId ORDER BY entryDate ASC, createdAt ASC, rowid ASC")
    fun observeEntriesFor(partyId: String): Flow<List<RegisterEntryEntity>>

    @Query("SELECT * FROM register_entries WHERE partyId = :partyId ORDER BY entryDate ASC, createdAt ASC, rowid ASC")
    suspend fun entriesFor(partyId: String): List<RegisterEntryEntity>

    /** Parties most recently written to, newest first (for the entry form's party search). */
    @Query(
        "SELECT partyId FROM register_entries WHERE partyId IS NOT NULL " +
            "GROUP BY partyId ORDER BY MAX(createdAt) DESC, MAX(rowid) DESC LIMIT 12"
    )
    fun observeRecentPartyIds(): Flow<List<String>>

    /** The other halves (on the linked side) of this party's set-offs. */
    @Query(
        "SELECT * FROM register_entries WHERE pairedEntryId IN " +
            "(SELECT id FROM register_entries WHERE partyId = :partyId) AND partyId != :partyId"
    )
    suspend fun setOffPartnersOf(partyId: String): List<RegisterEntryEntity>

    /** Entries joined to this one: a discount let go with a payment, or the other half of a set-off. */
    @Query("SELECT * FROM register_entries WHERE pairedEntryId = :id")
    suspend fun entriesPairedTo(id: String): List<RegisterEntryEntity>

    /**
     * The latest register entry of each active party in one book (Phase U1: the line under its name),
     * with the number of the bill that made it, if any. Latest means the last in register order.
     */
    @Query(
        "SELECT e.partyId AS partyId, e.type AS type, e.signedAmountPaise AS signedAmountPaise, " +
            "e.entryDate AS entryDate, b.billNumber AS billNumber " +
            "FROM register_entries e JOIN parties p ON p.id = e.partyId LEFT JOIN bills b ON b.id = e.billId " +
            "WHERE p.book = :book AND p.isArchived = 0 AND e.rowid = (" +
            "SELECT e2.rowid FROM register_entries e2 WHERE e2.partyId = e.partyId AND e2.settledToday = 0 AND e2.carriedOver = 1 " +
            "ORDER BY e2.entryDate DESC, e2.createdAt DESC, e2.rowid DESC LIMIT 1)"
    )
    fun observeLatestEntries(book: RegisterBook): Flow<List<LatestEntryRow>>

    /** Every entry in the register of the active parties in one book, in order (for the overdue check). */
    @Query(
        "SELECT e.* FROM register_entries e JOIN parties p ON p.id = e.partyId " +
            "WHERE p.book = :book AND p.isArchived = 0 AND e.settledToday = 0 AND e.carriedOver = 1 ORDER BY e.entryDate ASC, e.createdAt ASC, e.rowid ASC"
    )
    fun observeEntriesInBook(book: RegisterBook): Flow<List<RegisterEntryEntity>>

    @Query("UPDATE parties SET linkedPartyId = NULL, updatedAt = :now WHERE linkedPartyId = :partyId")
    suspend fun clearLinksTo(partyId: String, now: Long)

    /** The entries a credit or part-paid bill made (Phase B4). */
    @Query("SELECT * FROM register_entries WHERE billId = :billId ORDER BY createdAt ASC, rowid ASC")
    suspend fun entriesForBill(billId: String): List<RegisterEntryEntity>

    /** How many bills have entries in this party's account: a party with any cannot be deleted. */
    @Query("SELECT COUNT(DISTINCT billId) FROM register_entries WHERE partyId = :partyId AND billId IS NOT NULL")
    suspend fun creditBillCount(partyId: String): Int
}

@Dao
interface CatalogueDao {
    /** Last saved sale per active item. Editing an older bill keeps its original bill number. */
    @Query("""
        WITH last_sale AS (
            SELECT l.itemId, MAX(b.billNumber) AS lastNumber
            FROM bill_lines l JOIN bills b ON b.id = l.billId
            JOIN items i ON i.id = l.itemId
            WHERE b.status = 'ACTIVE' AND i.isArchived = 0
            GROUP BY l.itemId
        )
        SELECT s.itemId FROM last_sale s JOIN bills b ON b.billNumber = s.lastNumber
        JOIN bill_lines l ON l.billId = b.id AND l.itemId = s.itemId
        GROUP BY s.itemId, s.lastNumber
        ORDER BY s.lastNumber DESC, MAX(l.lineNo) DESC, s.itemId
        LIMIT :limit
    """)
    fun observeRecentItemIds(limit: Int): Flow<List<String>>


    @Insert suspend fun insertItem(item: ItemEntity)
    @Update suspend fun updateItem(item: ItemEntity)

    @Query("SELECT * FROM items WHERE id = :id")
    suspend fun getItem(id: String): ItemEntity?

    /** Every item, archived included; the screens filter. */
    @Query("SELECT * FROM items ORDER BY name COLLATE NOCASE ASC")
    fun observeItems(): Flow<List<ItemEntity>>

    @Query("DELETE FROM items WHERE id = :id")
    suspend fun deleteItem(id: String)

    @Insert suspend fun insertCategory(category: ItemCategoryEntity)
    @Update suspend fun updateCategory(category: ItemCategoryEntity)
    @Update suspend fun updateCategories(categories: List<ItemCategoryEntity>)

    @Query("SELECT * FROM item_categories WHERE id = :id")
    suspend fun getCategory(id: String): ItemCategoryEntity?

    @Query("SELECT * FROM item_categories ORDER BY sortOrder ASC, name COLLATE NOCASE ASC")
    fun observeCategories(): Flow<List<ItemCategoryEntity>>

    @Query("SELECT * FROM item_categories ORDER BY sortOrder ASC, name COLLATE NOCASE ASC")
    suspend fun categories(): List<ItemCategoryEntity>

    @Query("SELECT * FROM items WHERE categoryId = :categoryId")
    suspend fun itemsIn(categoryId: String): List<ItemEntity>

    @Query("DELETE FROM item_categories WHERE id = :id")
    suspend fun deleteCategory(id: String)
}

/** A bill as listed on the Bills tab. */
data class BillRow(
    val id: String,
    val billNumber: Int,
    val billDate: String,
    val createdAt: Long,
    val customerName: String?,
    val totalPaise: Long,
    val paidMode: PaymentMode?,
    val creditPaise: Long,
    val status: BillStatus,
    val lineCount: Int,
    /** Set once the bill has been edited (Phase B5). */
    val editedAt: Long? = null,
    val settled: Boolean = false,
    val settledAt: Long? = null
)

// The Panna controls current status. Read the last settlement event, since an edit can
// change updatedAt and an undo leaves earlier audit events intact.
private const val BILL_LIST = """
    SELECT b.id, b.billNumber, b.billDate, b.createdAt, b.customerName, b.totalPaise,
           b.paidMode, b.creditPaise, b.status, b.editedAt,
           (SELECT COUNT(*) FROM bill_lines WHERE billId = b.id) AS lineCount,
           COALESCE(e.settledToday, 0) AS settled, a.changedAt AS settledAt
    FROM bills b
    LEFT JOIN register_entries e ON e.billId = b.id AND e.type = 'CREDIT_SALE'
        AND e.settledToday = 1 AND b.status = 'ACTIVE'
    LEFT JOIN (
        SELECT entityId, MAX(id) AS eventId FROM audit_log
        WHERE entityType = 'register_entry' AND action = 'SETTLED' GROUP BY entityId
    ) latest ON latest.entityId = e.id
    LEFT JOIN audit_log a ON a.id = latest.eventId
"""

@Dao
interface BillDao {
    @Insert suspend fun insertBill(bill: BillEntity)
    @Insert suspend fun insertLines(lines: List<BillLineEntity>)
    @Update suspend fun updateBill(bill: BillEntity)

    /** Where the bill's gallery image is (Phase B3). Not a change to the bill itself, so no audit line. */
    @Query("UPDATE bills SET imagePath = :path WHERE id = :id")
    suspend fun setImagePath(id: String, path: String?)

    @Query("SELECT * FROM bills WHERE id = :id")
    suspend fun getBill(id: String): BillEntity?

    @Query("SELECT * FROM bills WHERE id = :id")
    fun observeBill(id: String): Flow<BillEntity?>

    @Query("SELECT * FROM bill_lines WHERE billId = :billId ORDER BY lineNo")
    fun observeLines(billId: String): Flow<List<BillLineEntity>>

    @Query("SELECT * FROM bill_lines WHERE billId = :billId ORDER BY lineNo")
    suspend fun lines(billId: String): List<BillLineEntity>

    /** An edit replaces all of a bill's lines (Phase B5). */
    @Query("DELETE FROM bill_lines WHERE billId = :billId")
    suspend fun deleteLines(billId: String)

    @Query("SELECT MAX(billNumber) FROM bills")
    suspend fun maxBillNumber(): Int?

    @Query(BILL_LIST + " WHERE b.billDate = :date ORDER BY b.billNumber DESC")
    fun observeBillsOn(date: String): Flow<List<BillRow>>

    /** Every bill, newest first; the Bills tab's search filters these. */
    @Query(BILL_LIST + " ORDER BY b.billNumber DESC")
    fun observeAllBills(): Flow<List<BillRow>>
}
