package com.akshat.staffregister.data.backup

import com.akshat.staffregister.data.local.BillEntity
import com.akshat.staffregister.data.local.RegisterEntryEntity
import com.akshat.staffregister.domain.model.BillStatus
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Backup format 5 (register entries made by credit bills, Phase B4) and reading format 4 files. */
class BackupFormatV5Test {
    private fun errors(s: BackupSnapshot) = BackupValidator.structuralErrors(s)

    private fun withEntry(s: BackupSnapshot, id: String, change: (RegisterEntryEntity) -> RegisterEntryEntity) =
        s.copy(registerEntries = s.registerEntries.map { if (it.id == id) change(it) else it })

    private fun withBill(s: BackupSnapshot, id: String, change: (BillEntity) -> BillEntity) =
        s.copy(bills = s.bills.map { if (it.id == id) change(it) else it })

    private val entryProblem = "a credit bill's register entries do not match the bill"

    @Test fun netSaleIsRequiredInFormat8AndLegacyPairsMustMatchBeforeRestore() {
        val net = sampleSnapshotWithCreditBills()
        val old = sampleSnapshotWithCreditBills(legacy = true)
        assertTrue(errors(old).isEmpty())
        assertTrue(errors(net.copy(formatVersion = 7)).contains(entryProblem))
        assertTrue(errors(old.copy(formatVersion = 8)).contains(entryProblem))
        assertTrue(errors(withEntry(net, "re6") { it.copy(signedAmountPaise = 125_000) }).contains(entryProblem))
    }

    @Test fun newBackupsKeepTheBillLink() {
        val original = sampleSnapshotWithCreditBills()
        val json = JSONObject(BackupCodec.encode(original))
        assertTrue(json.getInt("formatVersion") >= 5)
        val entries = json.getJSONArray("registerEntries")
        val linked = (0 until entries.length()).map { entries.getJSONObject(it) }.filter { it.has("billId") }
        assertEquals(listOf("b3", "b4"), linked.map { it.getString("billId") })

        val decoded = BackupCodec.decode(BackupCodec.encode(original))
        assertEquals(original, decoded)
        assertTrue(errors(decoded).toString(), errors(decoded).isEmpty())
    }

    @Test fun version4FileReadsAsBeforeWithNoBillLinks() {
        val json = JSONObject(BackupCodec.encode(sampleSnapshotWithBills()))
        json.put("formatVersion", 4)
        val decoded = BackupCodec.decode(json.toString())
        assertEquals(sampleSnapshotWithBills().copy(formatVersion = 4), decoded)
        assertTrue(decoded.registerEntries.all { it.billId == null })
        assertTrue(errors(decoded).isEmpty())
    }

    @Test fun anEntryMustPointToABillInTheFile() {
        val s = withEntry(sampleSnapshotWithCreditBills(), "re8") { it.copy(billId = "missing") }
        assertTrue(errors(s).contains("a register entry points to a missing bill"))
    }

    @Test fun aCreditBillNeedsItsCreditSaleForTheTotal() {
        val s = sampleSnapshotWithCreditBills()
        assertTrue(errors(s.copy(registerEntries = s.registerEntries.filter { it.id != "re8" })).contains(entryProblem))
        assertTrue(errors(withEntry(s, "re8") { it.copy(signedAmountPaise = 40_000) }).contains(entryProblem))
        assertTrue(errors(withEntry(s, "re8") { it.copy(entryDate = "2026-12-07") }).contains(entryProblem))
        assertTrue(errors(withEntry(s, "re8") { it.copy(settledToday = true) }).isNotEmpty())
    }

    @Test fun aPartPaidBillNeedsItsPaymentForThePartPaid() {
        val s = sampleSnapshotWithCreditBills(legacy = true)
        assertTrue(errors(s.copy(registerEntries = s.registerEntries.filter { it.id != "re7" })).contains(entryProblem))
        assertTrue(errors(withEntry(s, "re7") { it.copy(signedAmountPaise = -90_000) }).contains(entryProblem))
    }

    @Test fun cancelledAndPaidBillsHaveNoEntries() {
        val s = sampleSnapshotWithCreditBills()
        assertTrue(errors(withBill(s, "b4") { it.copy(status = BillStatus.CANCELLED) }).contains(entryProblem))
        assertTrue(errors(withEntry(s, "re3") { it.copy(billId = "b1") }).contains(entryProblem))
    }

    @Test fun aCreditBillNamesItsRegister() {
        val s = withBill(sampleSnapshotWithCreditBills(), "b4") { it.copy(creditBook = null) }
        assertTrue(errors(s).contains("a credit bill's register is missing"))
    }

    @Test fun aCreditBillWhosePartyIsGoneKeepsNoEntries() {
        // Only after restoring a file older than format 4 over credit bills: the party is gone.
        val s = sampleSnapshotWithCreditBills()
        val gone = s.copy(
            bills = s.bills.map { if (it.id == "b4") it.copy(partyId = null) else it },
            registerEntries = s.registerEntries.filter { it.id != "re8" }
        )
        assertTrue(errors(gone).toString(), errors(gone).isEmpty())
        assertNull(gone.bills.single { it.id == "b4" }.partyId)
    }
}
