package com.akshat.staffregister.data.backup

import androidx.room.withTransaction
import com.akshat.staffregister.domain.model.RegisterEntryType
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.data.local.AuditLogEntity
import com.akshat.staffregister.data.local.StaffDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class BackupRepository(
    private val db: StaffDatabase,
    private val settings: BackupSettings,
    private val safetyDir: File
) {
    private val safetyFile get() = File(safetyDir, "safety-copy.json")

    /** Reads every table in one consistent transaction. */
    suspend fun createSnapshot(): BackupSnapshot = db.withTransaction {
        val dao = db.backupDao()
        BackupSnapshot(
            createdAt = System.currentTimeMillis(),
            employees = dao.employees(),
            wageRates = dao.wageRates(),
            attendance = dao.attendance(),
            ledger = dao.ledger(),
            audit = dao.audit(),
            parties = dao.parties(),
            registerEntries = dao.registerEntries(),
            itemCategories = dao.itemCategories(),
            items = dao.items(),
            bills = dao.bills(),
            billLines = dao.billLines()
        )
    }

    /**
     * Writes a dated backup file into [dir]. Returns the file. It does not count as a backup yet:
     * that is recorded with [BackupSettings.markBackup] once the file has gone somewhere (Phase S2:
     * when an app is picked in the share sheet).
     */
    suspend fun exportToFile(dir: File): File {
        val file = File(dir, "staff-register-backup-${Dates.today()}.json")
        writeSnapshotTo(file)
        return file
    }

    private suspend fun writeSnapshotTo(file: File) {
        val text = BackupCodec.encode(createSnapshot())
        withContext(Dispatchers.IO) {
            file.parentFile?.mkdirs()
            file.writeText(text)
        }
    }

    /**
     * Saves the current data inside the app's private storage. Done automatically just before a
     * restore or a permanent delete, so "Undo" can bring the data back. Only the latest copy is kept.
     */
    suspend fun saveSafetyCopy() {
        writeSnapshotTo(safetyFile)
        settings.markSafetyCopy(System.currentTimeMillis())
    }

    suspend fun readSafetyCopy(): String = withContext(Dispatchers.IO) { safetyFile.readText() }

    /** Reads and fully validates a backup file's text without changing anything. */
    @Throws(BackupFormatException::class)
    suspend fun parseAndValidate(text: String): BackupSnapshot = withContext(Dispatchers.Default) {
        val snapshot = BackupCodec.decode(text)
        val errors = BackupValidator.structuralErrors(snapshot)
        if (errors.isNotEmpty()) {
            throw BackupFormatException("The backup contains inconsistent data (${errors.first()}), so it was not used.")
        }
        snapshot
    }

    /**
     * Replaces the data on this phone with the snapshot, all or nothing. A copy of the current
     * data is saved first; if it cannot be saved, nothing is restored ([SafetyCopyException]). If
     * anything else fails, the transaction rolls back and nothing changes.
     *
     * A version 1 file holds attendance data only: restoring it replaces the attendance tables and
     * leaves the register (parties, entries and their audit rows) exactly as it is. In the same way,
     * a file older than format 3 has no item list, so the phone's items and categories are kept,
     * and a file older than format 4 has no bills, so the phone's bills are kept.
     */
    @Throws(SafetyCopyException::class)
    suspend fun restore(snapshot: BackupSnapshot): RestoreSummary {
        // No safety copy, no restore (Phase S2), the same rule as a permanent delete: "Undo" must
        // always be able to bring back what the restore replaced.
        try {
            saveSafetyCopy()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            throw SafetyCopyException(e)
        }
        val warnings = BackupValidator.wageLinkMismatches(snapshot)
        // Formats 5–7 stored the checkout payment as a second row. Keep the original sale id
        // and its place on the Daily Panna or in the register, just like the Room upgrade.
        val entries = if (snapshot.formatVersion in 5..7) {
            val bills = snapshot.bills.associateBy { it.id }
            snapshot.registerEntries.mapNotNull { entry ->
                val bill = entry.billId?.let { bills.getValue(it) } ?: return@mapNotNull entry
                if (entry.type == RegisterEntryType.CREDIT_SALE) entry.copy(signedAmountPaise = bill.creditPaise)
                else null
            }
        } else snapshot.registerEntries
        val attendanceOnly = snapshot.isAttendanceOnly
        val keepCatalogue = !snapshot.hasCatalogue
        val keepBills = !snapshot.hasBills
        // Audit rows of the parts this file does not hold stay with those parts.
        val keptAuditTypes = (if (attendanceOnly) REGISTER_AUDIT_TYPES else emptyList()) +
            (if (keepCatalogue) CATALOGUE_AUDIT_TYPES else emptyList()) +
            (if (keepBills) BILL_AUDIT_TYPES else emptyList())
        db.withTransaction {
            val dao = db.backupDao()
            if (keptAuditTypes.isEmpty()) dao.clearAudit() else dao.clearAuditExcept(keptAuditTypes)
            // Kept bills lose their party link when the parties are replaced; it is put back below
            // for every party the file still holds. The bill's own copy of the name never changes.
            val keptPartyLinks = if (keepBills) dao.bills().mapNotNull { b -> b.partyId?.let { b.id to it } } else emptyList()
            // Their credit entries are kept the same way, so a kept credit bill keeps its Credit sale.
            val keptBillEntries = if (keepBills && !attendanceOnly) dao.registerEntries().filter { it.billId != null } else emptyList()
            if (!keepBills) {
                dao.clearBillLines()
                dao.clearBills()
            }
            if (!attendanceOnly) {
                dao.clearRegisterEntries()
                dao.clearParties()
            }
            if (!keepCatalogue) {
                dao.clearItems()
                dao.clearItemCategories()
            }
            dao.clearLedger()
            dao.clearAttendance()
            dao.clearWageRates()
            dao.clearEmployees()
            dao.insertEmployees(snapshot.employees)
            dao.insertWageRates(snapshot.wageRates)
            dao.insertAttendance(snapshot.attendance)
            dao.insertLedger(snapshot.ledger)
            if (keptAuditTypes.isNotEmpty()) {
                // Kept audit rows may already use these ids, so the old rows get new ones.
                // Nothing refers to audit ids; their order in time is kept by changedAt.
                dao.insertAudit(snapshot.audit.map { it.copy(id = 0) })
            } else {
                dao.insertAudit(snapshot.audit)
            }
            if (!attendanceOnly) {
                dao.insertParties(snapshot.parties)
                dao.insertRegisterEntries(entries)
            }
            if (!keepCatalogue) {
                dao.insertItemCategories(snapshot.itemCategories)
                dao.insertItems(snapshot.items)
            }
            if (!keepBills) {
                dao.insertBills(snapshot.bills)
                dao.insertBillLines(snapshot.billLines)
            } else if (!attendanceOnly) {
                val restoredParties = snapshot.parties.map { it.id }.toSet()
                keptPartyLinks.filter { it.second in restoredParties }.forEach { (bill, party) -> dao.setBillParty(bill, party) }
                dao.insertRegisterEntries(keptBillEntries.filter { it.partyId in restoredParties })
            }
            val registerPart = if (attendanceOnly) {
                "register kept (version 1 file)"
            } else {
                "${snapshot.parties.size} parties, ${entries.size} register entries"
            }
            val cataloguePart = if (keepCatalogue) "item list kept" else "${snapshot.items.size} items"
            val billPart = if (keepBills) "bills kept" else "${snapshot.bills.size} bills"
            db.auditDao().insert(
                AuditLogEntity(
                    entityType = "backup", entityId = "restore", action = "RESTORED",
                    afterValue = "backup created ${snapshot.createdAt}: ${snapshot.employees.size} employees, " +
                        "${snapshot.attendance.size} attendance days, ${snapshot.ledger.size} ledger entries, " +
                        "$registerPart, $cataloguePart, $billPart",
                    changedAt = System.currentTimeMillis()
                )
            )
        }
        return RestoreSummary(
            employees = snapshot.employees.size,
            attendanceDays = snapshot.attendance.size,
            entries = snapshot.ledger.count { it.attendanceRecordId == null },
            wageLinkWarnings = warnings.size,
            parties = snapshot.parties.size,
            registerEntries = entries.size,
            attendanceOnly = attendanceOnly,
            items = snapshot.items.size,
            catalogueKept = keepCatalogue,
            bills = snapshot.bills.size,
            billsKept = keepBills
        )
    }

    companion object {
        /** Audit entity types written by the register lateral (kept by a version 1 restore). */
        val REGISTER_AUDIT_TYPES = listOf("party", "register_entry")

        /** Audit entity types written by the item list (kept by a restore of a file older than format 3). */
        val CATALOGUE_AUDIT_TYPES = listOf("item", "item_category")

        /** Audit entity type written by bills (kept by a restore of a file older than format 4). */
        val BILL_AUDIT_TYPES = listOf("bill")
    }
}

/** A restore was stopped before anything changed, because the safety copy of the current data could not be saved. */
class SafetyCopyException(cause: Throwable) : Exception("The safety copy could not be saved", cause)
