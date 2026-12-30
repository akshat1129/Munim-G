package com.akshat.staffregister.data.backup

import com.akshat.staffregister.data.local.AttendanceEntity
import com.akshat.staffregister.data.local.AuditLogEntity
import com.akshat.staffregister.data.local.BillEntity
import com.akshat.staffregister.data.local.BillLineEntity
import com.akshat.staffregister.data.local.EmployeeEntity
import com.akshat.staffregister.data.local.ItemCategoryEntity
import com.akshat.staffregister.data.local.ItemEntity
import com.akshat.staffregister.data.local.LedgerTransactionEntity
import com.akshat.staffregister.data.local.PartyEntity
import com.akshat.staffregister.data.local.RegisterEntryEntity
import com.akshat.staffregister.data.local.WageRateEntity
import com.akshat.staffregister.domain.model.AttendanceStatus
import com.akshat.staffregister.domain.model.BillStatus
import com.akshat.staffregister.domain.model.LedgerType
import com.akshat.staffregister.domain.model.PartyType
import com.akshat.staffregister.domain.model.PaymentMode
import com.akshat.staffregister.domain.model.PricingUnit
import com.akshat.staffregister.domain.model.RegisterBook
import com.akshat.staffregister.domain.model.RegisterEntryType

/** One employee with a full day (credit), a half day (credit), an unmarked day and a payment. */
fun sampleSnapshot(): BackupSnapshot {
    val emp = EmployeeEntity("e1", "Ravi", true, "driver", 1L, 2L)
    val rate = WageRateEntity("r1", "e1", "2000-01-01", 50_000)
    val a1 = AttendanceEntity("a1", "e1", "2026-11-01", AttendanceStatus.PRESENT, AttendanceStatus.PRESENT, 50_000, 3L, 4L)
    val a2 = AttendanceEntity("a2", "e1", "2026-11-02", AttendanceStatus.PRESENT, AttendanceStatus.ABSENT, 50_000, 3L, 4L)
    val a3 = AttendanceEntity("a3", "e1", "2026-11-03", AttendanceStatus.PRESENT, null, 50_000, 3L, 4L)
    val c1 = LedgerTransactionEntity("t1", "e1", "2026-11-01", LedgerType.WAGE_EARNED, 50_000, null, "a1", 5L, 6L)
    val c2 = LedgerTransactionEntity("t2", "e1", "2026-11-02", LedgerType.WAGE_EARNED, 25_000, null, "a2", 5L, 6L)
    val pay = LedgerTransactionEntity("t3", "e1", "2026-11-05", LedgerType.WAGE_PAYMENT, -30_000, "part payment", null, 7L, 8L)
    val log = AuditLogEntity(1, "attendance", "a1", "SET_FIRST", "UNMARKED", "PRESENT", 9L)
    return BackupSnapshot(100L, listOf(emp), listOf(rate), listOf(a1, a2, a3), listOf(c1, c2, pay), listOf(log))
}

/**
 * The attendance sample plus a register: a main-book customer with an opening balance, a credit
 * sale and a payment; an archived local supplier with an advance (negative opening balance); and a
 * walk-in cash sale settled the same day under a one-off name.
 */
fun sampleSnapshotWithRegister(): BackupSnapshot {
    val customer = PartyEntity("p1", "Sharma Stores", PartyType.CUSTOMER, RegisterBook.MAIN, "98450 00000", "near bus stand", false, 10L, 11L)
    val supplier = PartyEntity("p2", "Gupta Oils", PartyType.SUPPLIER, RegisterBook.LOCAL, null, null, true, 12L, 13L)
    val entries = listOf(
        RegisterEntryEntity("re1", "p1", null, "2026-11-01", RegisterEntryType.OPENING_BALANCE, 1_000_000, false, "from paper register", 14L, 15L),
        RegisterEntryEntity("re2", "p1", null, "2026-11-03", RegisterEntryType.CREDIT_SALE, 2_700_000, false, null, 16L, 17L),
        RegisterEntryEntity("re3", "p1", null, "2026-11-04", RegisterEntryType.PAYMENT_RECEIVED, -1_500_000, false, null, 18L, 19L),
        RegisterEntryEntity("re4", "p2", null, "2026-11-02", RegisterEntryType.OPENING_BALANCE, -50_000, false, null, 20L, 21L),
        RegisterEntryEntity("re5", null, "Walk-in", "2026-11-04", RegisterEntryType.CREDIT_SALE, 120_000, true, null, 22L, 23L)
    )
    return sampleSnapshot().copy(parties = listOf(customer, supplier), registerEntries = entries)
}

/**
 * The register sample plus an item list: two categories; loose rice and a bag of rice in Grains;
 * an archived oil priced per litre; and a matchbox with no category.
 */
fun sampleSnapshotWithCatalogue(): BackupSnapshot {
    val grains = ItemCategoryEntity("c1", "Grains", 0)
    val oil = ItemCategoryEntity("c2", "Oil", 1)
    val items = listOf(
        ItemEntity("i1", "Rice (loose)", "c1", PricingUnit.KG, null, 4_800, false, 30L, 31L),
        ItemEntity("i2", "Rice 25 kg bag", "c1", PricingUnit.PACK, "bag", 115_000, false, 32L, 33L),
        ItemEntity("i3", "Mustard oil", "c2", PricingUnit.LITRE, null, 18_000, true, 34L, 35L),
        ItemEntity("i4", "Matchbox", null, PricingUnit.PIECE, null, 200, false, 36L, 37L)
    )
    return sampleSnapshotWithRegister().copy(itemCategories = listOf(grains, oil), items = items)
}

/**
 * The catalogue sample plus two bills: #1, a walk-in cash bill of loose rice and a bag of rice
 * with a ₹10 discount; #2, a cancelled UPI bill for Sharma Stores whose item was since deleted.
 */
fun sampleSnapshotWithBills(): BackupSnapshot {
    val bills = listOf(
        BillEntity(
            "b1", 1, "2026-12-05", 40L, 40L, null, null,
            subtotalPaise = 127_000, discountPaise = 1_000, roundOffPaise = 0, totalPaise = 126_000,
            paidPaise = 126_000, paidMode = PaymentMode.CASH
        ),
        BillEntity(
            "b2", 2, "2026-12-05", 41L, 42L, "p1", "Sharma Stores",
            subtotalPaise = 750, discountPaise = 0, roundOffPaise = 50, totalPaise = 800,
            paidPaise = 800, paidMode = PaymentMode.UPI, status = BillStatus.CANCELLED
        )
    )
    val lines = listOf(
        BillLineEntity("l1", "b1", 1, "i1", "Rice (loose)", PricingUnit.KG, null, 2_500, 4_800, 12_000),
        BillLineEntity("l2", "b1", 2, "i2", "Rice 25 kg bag", PricingUnit.PACK, "bag", 1_000, 115_000, 115_000),
        BillLineEntity("l3", "b2", 1, null, "Candle", PricingUnit.PIECE, null, 3_000, 250, 750)
    )
    return sampleSnapshotWithCatalogue().copy(bills = bills, billLines = lines)
}

/**
 * The bills sample plus two credit bills for Sharma Stores (a Main register customer), with the
 * register entries they made: #3, Rs 1,250 part paid (Rs 1,000 cash, Rs 250 on credit); #4, Rs 500
 * all on credit. Phase B4, backup format 5.
 */
fun sampleSnapshotWithCreditBills(legacy: Boolean = false): BackupSnapshot {
    val base = sampleSnapshotWithBills()
    val bills = listOf(
        BillEntity(
            "b3", 3, "2026-12-06", 50L, 50L, "p1", "Sharma Stores",
            subtotalPaise = 125_000, discountPaise = 0, roundOffPaise = 0, totalPaise = 125_000,
            paidPaise = 100_000, paidMode = PaymentMode.CASH, creditPaise = 25_000, creditBook = RegisterBook.MAIN
        ),
        BillEntity(
            "b4", 4, "2026-12-06", 51L, 51L, "p1", "Sharma Stores",
            subtotalPaise = 50_000, discountPaise = 0, roundOffPaise = 0, totalPaise = 50_000,
            paidPaise = 0, paidMode = null, creditPaise = 50_000, creditBook = RegisterBook.MAIN
        )
    )
    val lines = listOf(
        BillLineEntity("l4", "b3", 1, "i2", "Rice 25 kg bag", PricingUnit.PACK, "bag", 1_000, 125_000, 125_000),
        BillLineEntity("l5", "b4", 1, "i1", "Rice (loose)", PricingUnit.KG, null, 10_000, 5_000, 50_000)
    )
    val entries = listOf(
        RegisterEntryEntity("re6", "p1", null, "2026-12-06", RegisterEntryType.CREDIT_SALE, if (legacy) 125_000 else 25_000, false, "Bill #3", 50L, 50L, billId = "b3"),
        if (legacy) RegisterEntryEntity("re7", "p1", null, "2026-12-06", RegisterEntryType.PAYMENT_RECEIVED, -100_000, false, "Bill #3", 51L, 51L, billId = "b3") else null,
        RegisterEntryEntity("re8", "p1", null, "2026-12-06", RegisterEntryType.CREDIT_SALE, 50_000, false, "Bill #4", 52L, 52L, billId = "b4")
    )
    return base.copy(
        bills = base.bills + bills,
        billLines = base.billLines + lines,
        registerEntries = base.registerEntries + entries.filterNotNull(),
        formatVersion = if (legacy) 7 else BackupCodec.FORMAT_VERSION
    )
}
