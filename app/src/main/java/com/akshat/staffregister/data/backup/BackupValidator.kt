package com.akshat.staffregister.data.backup

import com.akshat.staffregister.domain.CatalogueRules
import com.akshat.staffregister.domain.WageCalculator
import com.akshat.staffregister.domain.model.BillStatus
import com.akshat.staffregister.domain.model.LedgerType
import com.akshat.staffregister.domain.model.RegisterEntryType

/** Checks a decoded backup before anything on the phone is touched. Pure logic, fully testable. */
object BackupValidator {
    private val DATE = Regex("""\d{4}-\d{2}-\d{2}""")

    /** Problems that make a backup unsafe to restore (empty list = safe). */
    fun structuralErrors(s: BackupSnapshot): List<String> {
        val errors = mutableListOf<String>()
        val employeeIds = s.employees.map { it.id }.toSet()
        if (employeeIds.size != s.employees.size) errors += "duplicate employee ids"

        if (s.wageRates.any { it.employeeId !in employeeIds }) errors += "a wage rate points to a missing employee"
        if (s.wageRates.map { it.employeeId to it.effectiveFrom }.toSet().size != s.wageRates.size) {
            errors += "duplicate wage rates"
        }
        if (s.wageRates.any { !DATE.matches(it.effectiveFrom) }) errors += "a wage rate has an invalid date"

        val attendanceIds = s.attendance.map { it.id }.toSet()
        if (attendanceIds.size != s.attendance.size) errors += "duplicate attendance ids"
        if (s.attendance.any { it.employeeId !in employeeIds }) errors += "an attendance record points to a missing employee"
        if (s.attendance.map { it.employeeId to it.workDate }.toSet().size != s.attendance.size) {
            errors += "two attendance records for the same employee and date"
        }
        if (s.attendance.any { !DATE.matches(it.workDate) }) errors += "an attendance record has an invalid date"

        if (s.ledger.map { it.id }.toSet().size != s.ledger.size) errors += "duplicate ledger ids"
        if (s.ledger.any { it.employeeId !in employeeIds }) errors += "a ledger entry points to a missing employee"
        if (s.ledger.any { it.attendanceRecordId != null && it.attendanceRecordId !in attendanceIds }) {
            errors += "a wage credit points to a missing attendance record"
        }
        val links = s.ledger.mapNotNull { it.attendanceRecordId }
        if (links.toSet().size != links.size) errors += "two wage credits for one attendance record"
        if (s.ledger.any { !DATE.matches(it.transactionDate) }) errors += "a ledger entry has an invalid date"
        if (s.ledger.any { it.type == LedgerType.WAGE_EARNED && it.signedAmountPaise < 0 }) {
            errors += "a wage credit has a negative amount"
        }
        if (s.ledger.any { (it.type == LedgerType.WAGE_PAYMENT || it.type == LedgerType.ADVANCE) && it.signedAmountPaise >= 0 }) {
            errors += "a payment or advance has a non-negative amount"
        }
        errors += registerErrors(s)
        errors += catalogueErrors(s)
        errors += billErrors(s)
        return errors
    }

    /** Checks for the register tables (backup format 2). A version 1 file has none, so passes. */
    private fun registerErrors(s: BackupSnapshot): List<String> {
        val errors = mutableListOf<String>()
        val partyIds = s.parties.map { it.id }.toSet()
        if (partyIds.size != s.parties.size) errors += "duplicate party ids"
        if (s.parties.any { it.name.isBlank() }) errors += "a party has no name"

        val entries = s.registerEntries
        if (entries.map { it.id }.toSet().size != entries.size) errors += "duplicate register entry ids"
        if (entries.any { it.partyId != null && it.partyId !in partyIds }) errors += "a register entry points to a missing party"
        if (entries.any { (it.partyId == null) == it.oneOffName.isNullOrBlank() }) {
            errors += "a register entry needs either a party or a one-off name"
        }
        if (entries.any { it.partyId == null && !it.settledToday }) {
            errors += "an unsettled register entry has no party"
        }
        if (entries.any { it.settledToday && (!it.type.canSettle || (it.partyId == null && !it.type.canBeSettledToday)) }) {
            errors += "a register entry of this type cannot be settled today"
        }
        if (entries.any { it.settledToday && it.carriedOver }) errors += "a settled entry is also in the register"
        if (entries.any { !DATE.matches(it.entryDate) }) errors += "a register entry has an invalid date"
        if (entries.any { !signMatches(it.type, it.signedAmountPaise) }) {
            errors += "a register entry amount does not match its type"
        }
        errors += linkErrors(s)
        return errors
    }

    /** Linked parties (one customer, one supplier, both ways) and set-off pairs (phase R2). */
    private fun linkErrors(s: BackupSnapshot): List<String> {
        val errors = mutableListOf<String>()
        val parties = s.parties.associateBy { it.id }
        val linksOk = s.parties.all { p ->
            val other = p.linkedPartyId?.let { parties[it] } ?: return@all p.linkedPartyId == null
            other.linkedPartyId == p.id && other.type != p.type
        }
        if (!linksOk) errors += "a party link does not join a customer and a supplier both ways"

        val entries = s.registerEntries.associateBy { it.id }
        val pairsOk = s.registerEntries.all { e ->
            val isSetOff = e.type == RegisterEntryType.SET_OFF
            val partner = e.pairedEntryId?.let { entries[it] }
            when {
                // A discount let go with a payment (phase R3) points to that payment: same party, same date.
                e.type == RegisterEntryType.DISCOUNT -> e.pairedEntryId == null || (
                    partner != null && e.partyId != null && partner.partyId == e.partyId && partner.entryDate == e.entryDate &&
                        (partner.type == RegisterEntryType.PAYMENT_RECEIVED || partner.type == RegisterEntryType.PAYMENT_MADE)
                    )
                !isSetOff -> e.pairedEntryId == null
                partner == null -> false
                else -> partner.type == RegisterEntryType.SET_OFF && partner.pairedEntryId == e.id &&
                    partner.partyId != null && e.partyId != null && partner.partyId != e.partyId &&
                    partner.signedAmountPaise == e.signedAmountPaise && partner.entryDate == e.entryDate
            }
        }
        if (!pairsOk) errors += "a set-off is not a matching pair across two parties, or a discount's payment does not match"
        return errors
    }

    /** Checks for the item list (backup format 3). Older files have none, so pass. */
    private fun catalogueErrors(s: BackupSnapshot): List<String> {
        val errors = mutableListOf<String>()
        val categoryIds = s.itemCategories.map { it.id }.toSet()
        if (categoryIds.size != s.itemCategories.size) errors += "duplicate category ids"
        if (s.itemCategories.any { it.name.isBlank() }) errors += "a category has no name"
        if (s.itemCategories.map { CatalogueRules.normalizeName(it.name) }.toSet().size != s.itemCategories.size) {
            errors += "two categories with the same name"
        }
        if (s.items.map { it.id }.toSet().size != s.items.size) errors += "duplicate item ids"
        if (s.items.any { it.name.isBlank() }) errors += "an item has no name"
        if (s.items.any { it.categoryId != null && it.categoryId !in categoryIds }) errors += "an item points to a missing category"
        if (s.items.any { it.pricePaise <= 0 }) errors += "an item has no price"
        if (s.items.any { it.pricingUnit.needsPackLabel == it.packLabel.isNullOrBlank() }) {
            errors += "an item's pack label does not match how it is priced"
        }
        return errors
    }

    /** Checks for bills (backup format 4). Older files have none, so pass. */
    private fun billErrors(s: BackupSnapshot): List<String> {
        val errors = mutableListOf<String>()
        val bills = s.bills
        val billIds = bills.map { it.id }.toSet()
        if (billIds.size != bills.size) errors += "duplicate bill ids"
        if (bills.map { it.billNumber }.toSet().size != bills.size) errors += "two bills with the same number"
        if (bills.any { it.billNumber < 1 }) errors += "a bill has no number"
        if (bills.any { !DATE.matches(it.billDate) }) errors += "a bill has an invalid date"
        val partyIds = s.parties.map { it.id }.toSet()
        if (bills.any { it.partyId != null && it.partyId !in partyIds }) errors += "a bill points to a missing party"
        if (bills.any { it.discountPaise < 0 || it.totalPaise <= 0 || it.paidPaise < 0 || it.creditPaise < 0 }) {
            errors += "a bill has a negative or zero amount"
        }
        if (bills.any { it.totalPaise != it.subtotalPaise - it.discountPaise + it.roundOffPaise }) {
            errors += "a bill's total does not add up"
        }
        if (bills.any { it.paidPaise + it.creditPaise != it.totalPaise }) errors += "a bill's payment does not match its total"
        if (bills.any { (it.paidPaise > 0) != (it.paidMode != null) }) errors += "a bill's payment mode is missing"
        if (bills.any { (it.creditPaise > 0) != (it.creditBook != null) }) errors += "a credit bill's register is missing"
        errors += billEntryErrors(s)

        val lines = s.billLines
        if (lines.map { it.id }.toSet().size != lines.size) errors += "duplicate bill line ids"
        if (lines.any { it.billId !in billIds }) errors += "a bill line points to a missing bill"
        val itemIds = s.items.map { it.id }.toSet()
        if (lines.any { it.itemId != null && it.itemId !in itemIds }) errors += "a bill line points to a missing item"
        if (lines.any { it.itemName.isBlank() || it.quantityMilli <= 0 || it.ratePaise <= 0 || it.amountPaise <= 0 }) {
            errors += "a bill line has no name, quantity or amount"
        }
        val sums = lines.groupBy { it.billId }.mapValues { (_, l) -> l.sumOf { it.amountPaise } }
        if (bills.any { (sums[it.id] ?: 0L) != it.subtotalPaise }) errors += "a bill's lines do not add up to its subtotal"
        return errors
    }

    /**
     * Register entries made by credit bills (backup format 5): each active bill with a credit part has
     * exactly its Credit sale for the total and, when part paid, its Payment received, for the bill's
     * party on the bill's date. Cancelled and fully paid bills have none.
     */
    private fun billEntryErrors(s: BackupSnapshot): List<String> {
        val errors = mutableListOf<String>()
        val bills = s.bills.associateBy { it.id }
        val linked = s.registerEntries.filter { it.billId != null }
        if (linked.any { it.billId !in bills }) {
            errors += "a register entry points to a missing bill"
            return errors
        }
        val byBill = linked.groupBy { it.billId!! }
        val ok = s.bills.all { b ->
            val entries = byBill[b.id].orEmpty()
            // A bill whose party is gone (only after restoring a file older than format 4) keeps no entries.
            val wanted = b.status == BillStatus.ACTIVE && b.creditPaise > 0 && b.partyId != null
            if (!wanted) return@all entries.isEmpty()
            val sale = entries.filter { it.type == RegisterEntryType.CREDIT_SALE }
            val paid = entries.filter { it.type == RegisterEntryType.PAYMENT_RECEIVED }
            sale.size == 1 && sale[0].signedAmountPaise == b.totalPaise &&
                paid.size == (if (b.paidPaise > 0) 1 else 0) && paid.all { it.signedAmountPaise == -b.paidPaise } &&
                entries.size == sale.size + paid.size &&
                entries.all { it.partyId != null && it.partyId == b.partyId && it.entryDate == b.billDate } &&
                // Settled, waiting or in the register: always the whole bill.
                entries.map { it.settledToday to it.carriedOver }.distinct().size == 1
        }
        if (!ok) errors += "a credit bill's register entries do not match the bill"
        return errors
    }

    /** Amounts are never zero; fixed-sign types must have that sign, an opening balance may be either. */
    private fun signMatches(type: RegisterEntryType, amount: Long): Boolean = when {
        amount == 0L -> false
        type.sign == 0 -> true
        else -> (amount > 0) == (type.sign > 0)
    }

    /**
     * Attendance days whose wage credit does not match what the attendance says it should be.
     * Not blocking (the data is still consistent); reported to the owner after a restore.
     */
    fun wageLinkMismatches(s: BackupSnapshot): List<String> {
        val creditByAttendance = s.ledger.filter { it.attendanceRecordId != null }.associateBy { it.attendanceRecordId }
        return s.attendance.filter { a ->
            val rate = a.appliedDailyWagePaise
            val expected = rate?.let { WageCalculator.earnedPaise(it, a.firstHalf, a.secondHalf) }?.takeIf { it > 0 }
            expected != creditByAttendance[a.id]?.signedAmountPaise
        }.map { it.id }
    }
}
