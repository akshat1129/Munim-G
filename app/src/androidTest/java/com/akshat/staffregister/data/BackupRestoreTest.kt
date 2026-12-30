package com.akshat.staffregister.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.akshat.staffregister.data.backup.BackupRepository
import com.akshat.staffregister.data.backup.BackupSettings
import com.akshat.staffregister.data.backup.BackupSnapshot
import com.akshat.staffregister.data.local.AuditLogEntity
import com.akshat.staffregister.data.local.EmployeeEntity
import com.akshat.staffregister.data.local.ItemCategoryEntity
import com.akshat.staffregister.data.local.ItemEntity
import com.akshat.staffregister.data.local.PartyEntity
import com.akshat.staffregister.data.local.RegisterEntryEntity
import com.akshat.staffregister.data.local.StaffDatabase
import com.akshat.staffregister.data.repository.BillRepository
import com.akshat.staffregister.data.repository.SavedBill
import com.akshat.staffregister.domain.BillCustomer
import com.akshat.staffregister.domain.Cart
import com.akshat.staffregister.domain.CartLine
import com.akshat.staffregister.domain.model.BillStatus
import com.akshat.staffregister.domain.model.PartyType
import com.akshat.staffregister.domain.model.PaymentMode
import com.akshat.staffregister.domain.model.PricingUnit
import com.akshat.staffregister.domain.model.RegisterBook
import com.akshat.staffregister.domain.model.RegisterEntryType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Restoring a backup on a real Room database: version 1 files must leave the register alone. */
@RunWith(AndroidJUnit4::class)
class BackupRestoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: StaffDatabase
    private lateinit var repo: BackupRepository
    private lateinit var safetyDir: File

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, StaffDatabase::class.java).build()
        safetyDir = File(context.cacheDir, "restore-test").apply { deleteRecursively(); mkdirs() }
        repo = BackupRepository(db, BackupSettings(context), safetyDir)
    }

    @After fun tearDown() {
        db.close()
        safetyDir.deleteRecursively()
    }

    private val party = PartyEntity("p1", "Sharma Stores", PartyType.CUSTOMER, RegisterBook.MAIN, createdAt = 1, updatedAt = 1)
    private val entry = RegisterEntryEntity(
        "re1", partyId = "p1", entryDate = "2026-12-01", type = RegisterEntryType.CREDIT_SALE,
        signedAmountPaise = 2_700_000, createdAt = 2, updatedAt = 2
    )

    /** The phone today: one employee plus some register data and a register audit row. */
    private fun seedPhone() = runBlocking {
        db.employeeDao().insert(EmployeeEntity("old", "Old Employee", createdAt = 1, updatedAt = 1))
        db.registerDao().insertParty(party)
        db.registerDao().insertEntry(entry)
        db.auditDao().insert(AuditLogEntity(entityType = "party", entityId = "p1", action = "ADDED", changedAt = 1))
        db.auditDao().insert(AuditLogEntity(entityType = "attendance", entityId = "x", action = "SET_FIRST", changedAt = 2))
    }

    private fun attendanceSnapshot(version: Int) = BackupSnapshot(
        createdAt = 100,
        employees = listOf(EmployeeEntity("e1", "Ravi", createdAt = 1, updatedAt = 1)),
        wageRates = emptyList(), attendance = emptyList(), ledger = emptyList(),
        audit = listOf(AuditLogEntity(id = 1, entityType = "attendance", entityId = "a1", action = "SET_FIRST", changedAt = 3)),
        formatVersion = version
    )

    @Test fun version1RestoreReplacesAttendanceButKeepsTheRegister() = runBlocking {
        seedPhone()
        val summary = repo.restore(attendanceSnapshot(version = 1))

        val dao = db.backupDao()
        assertTrue(summary.attendanceOnly)
        assertEquals(listOf("e1"), dao.employees().map { it.id })
        assertEquals(listOf(party), dao.parties())
        assertEquals(listOf(entry), dao.registerEntries())

        val audit = dao.audit()
        assertTrue("register audit row kept", audit.any { it.entityType == "party" })
        assertFalse("old attendance audit row replaced", audit.any { it.entityId == "x" })
        assertTrue("backup's audit row restored", audit.any { it.entityId == "a1" })
        assertTrue("restore recorded", audit.any { it.action == "RESTORED" })
    }

    @Test fun version2RestoreReplacesEverythingIncludingTheRegister() = runBlocking {
        seedPhone()
        val newParty = party.copy(id = "p2", name = "Gupta Oils", type = PartyType.SUPPLIER, book = RegisterBook.LOCAL)
        val snapshot = attendanceSnapshot(version = 2).copy(parties = listOf(newParty), registerEntries = emptyList())
        val summary = repo.restore(snapshot)

        val dao = db.backupDao()
        assertFalse(summary.attendanceOnly)
        assertEquals(1, summary.parties)
        assertEquals(listOf(newParty), dao.parties())
        assertTrue(dao.registerEntries().isEmpty())
        assertFalse(dao.audit().any { it.entityType == "party" })
    }

    private val category = ItemCategoryEntity("c1", "Grains", 0)
    private val rice = ItemEntity("i1", "Rice (loose)", "c1", PricingUnit.KG, null, 4_800, createdAt = 4, updatedAt = 4)

    /** The phone also holds an item list with its audit rows (Phase B1). */
    private fun seedItems() = runBlocking {
        db.catalogueDao().insertCategory(category)
        db.catalogueDao().insertItem(rice)
        db.auditDao().insert(AuditLogEntity(entityType = "item", entityId = "i1", action = "ADDED", changedAt = 5))
        db.auditDao().insert(AuditLogEntity(entityType = "item_category", entityId = "c1", action = "ADDED", changedAt = 6))
    }

    @Test fun version2RestoreReplacesTheRegisterButKeepsTheItemList() = runBlocking {
        seedPhone()
        seedItems()
        val newParty = party.copy(id = "p2", name = "Gupta Oils", type = PartyType.SUPPLIER)
        val summary = repo.restore(attendanceSnapshot(version = 2).copy(parties = listOf(newParty)))

        val dao = db.backupDao()
        assertTrue(summary.catalogueKept)
        assertFalse(summary.attendanceOnly)
        assertEquals(listOf(newParty), dao.parties())
        assertEquals(listOf(category), dao.itemCategories())
        assertEquals(listOf(rice), dao.items())
        val audit = dao.audit()
        assertEquals("item audit rows kept", 2, audit.count { it.entityType == "item" || it.entityType == "item_category" })
        assertFalse("register audit rows replaced", audit.any { it.entityType == "party" })
        assertTrue("backup's audit row restored", audit.any { it.entityId == "a1" })
    }

    @Test fun version1RestoreKeepsTheRegisterAndTheItemList() = runBlocking {
        seedPhone()
        seedItems()
        val summary = repo.restore(attendanceSnapshot(version = 1))
        val dao = db.backupDao()
        assertTrue(summary.attendanceOnly)
        assertTrue(summary.catalogueKept)
        assertEquals(listOf(party), dao.parties())
        assertEquals(listOf(rice), dao.items())
        val types = dao.audit().map { it.entityType }
        assertTrue(types.contains("party") && types.contains("item") && types.contains("item_category"))
    }

    @Test fun version3BackupAndRestoreCarriesTheItemList() = runBlocking {
        seedPhone()
        seedItems()
        val text = com.akshat.staffregister.data.backup.BackupCodec.encode(repo.createSnapshot())

        // The list changes after the backup; restoring puts it back as it was.
        val catalogue = com.akshat.staffregister.data.repository.CatalogueRepository(db)
        catalogue.addItem(com.akshat.staffregister.domain.ItemDraft("Jeera", null, PricingUnit.HUNDRED_GRAM, null, 6_000))
        catalogue.deleteCategory("c1")

        val summary = repo.restore(repo.parseAndValidate(text))
        val dao = db.backupDao()
        assertFalse(summary.catalogueKept)
        assertEquals(1, summary.items)
        assertEquals(listOf(category), dao.itemCategories())
        assertEquals(listOf(rice), dao.items())
        assertEquals(listOf(party), dao.parties())
    }

    private val riceLine = CartLine("i1", "Rice (loose)", PricingUnit.KG, null, 4_800, 2_500, 12_000)

    /** The phone also holds a bill for Sharma Stores (Phase B2). */
    private fun seedBill(): SavedBill = runBlocking {
        BillRepository(db).generate(Cart(BillCustomer.Party("p1", "Sharma Stores"), listOf(riceLine)), PaymentMode.CASH, "2026-12-05")!!
    }

    @Test fun version3RestoreKeepsTheBillsAndTheirPartyLink() = runBlocking {
        seedPhone()
        seedItems()
        val bill = seedBill()
        val snapshot = attendanceSnapshot(version = 3).copy(parties = listOf(party), itemCategories = listOf(category), items = listOf(rice))
        val summary = repo.restore(snapshot)

        val dao = db.backupDao()
        assertTrue(summary.billsKept)
        assertEquals(listOf(bill.id), dao.bills().map { it.id })
        assertEquals("p1", dao.bills().single().partyId)
        assertEquals(1, dao.billLines().size)
        assertEquals(1, dao.audit().count { it.entityType == "bill" })
        // The register was replaced and the item list too, from the file.
        assertEquals(listOf(party), dao.parties())
        assertEquals(listOf(rice), dao.items())
    }

    @Test fun version3RestoreWithoutTheBillsPartyKeepsTheNameOnly() = runBlocking {
        seedPhone()
        seedItems()
        seedBill()
        repo.restore(attendanceSnapshot(version = 3))
        val bill = db.backupDao().bills().single()
        assertEquals(null, bill.partyId)
        assertEquals("Sharma Stores", bill.customerName)
    }

    @Test fun version4BackupAndRestoreCarriesTheBills() = runBlocking {
        seedPhone()
        seedItems()
        val bills = BillRepository(db)
        seedBill()
        val second = bills.generate(Cart(lines = listOf(riceLine)), PaymentMode.UPI, "2026-12-05")!!
        bills.cancel(second.id)
        val text = com.akshat.staffregister.data.backup.BackupCodec.encode(repo.createSnapshot())

        // A bill made after the backup is gone again after restoring it.
        bills.generate(Cart(lines = listOf(riceLine)), PaymentMode.CASH, "2026-12-06")!!
        val summary = repo.restore(repo.parseAndValidate(text))

        val dao = db.backupDao()
        assertFalse(summary.billsKept)
        assertEquals(2, summary.bills)
        assertEquals(listOf(1, 2), dao.bills().map { it.billNumber }.sorted())
        assertEquals(BillStatus.CANCELLED, dao.bills().single { it.billNumber == 2 }.status)
        assertEquals(2, dao.billLines().size)
        assertEquals(3, bills.generate(Cart(lines = listOf(riceLine)), PaymentMode.CASH, "2026-12-06")!!.number)
    }

    @Test fun oldPartPaymentRestoresAsOneWaitingSaleAndRoundTrips() = runBlocking {
        seedPhone()
        seedItems()
        val cart = Cart(BillCustomer.Party("p1", "Sharma Stores"), listOf(riceLine))
        val id = BillRepository(db).generate(cart, com.akshat.staffregister.domain.BillPayment.PartPaid(
            10_000, PaymentMode.UPI), "2026-12-05")!!.id
        val current = repo.createSnapshot()
        val sale = current.registerEntries.single { it.billId == id }
        val legacy = current.copy(
            formatVersion = 7,
            registerEntries = current.registerEntries.filter { it.billId != id } + listOf(
                sale.copy(signedAmountPaise = 12_000),
                sale.copy(id = "checkout", type = RegisterEntryType.PAYMENT_RECEIVED, signedAmountPaise = -10_000)
            )
        )
        val json = org.json.JSONObject(com.akshat.staffregister.data.backup.BackupCodec.encode(legacy))
        json.put("formatVersion", 7)
        repo.restore(repo.parseAndValidate(json.toString()))
        assertEquals(sale, db.registerDao().entriesForBill(id).single())
        assertTrue(sale.isWaiting)
        val fresh = repo.createSnapshot()
        assertEquals(8, fresh.formatVersion)
        repo.parseAndValidate(com.akshat.staffregister.data.backup.BackupCodec.encode(fresh))
        Unit
    }

    @Test fun version8BackupAndRestoreCarriesCreditBillsAndTheirEntries() = runBlocking {
        seedPhone()
        seedItems()
        val bills = BillRepository(db)
        val cart = Cart(BillCustomer.Party("p1", "Sharma Stores"), listOf(riceLine))
        val credit = bills.generate(cart, com.akshat.staffregister.domain.BillPayment.PartPaid(10_000, PaymentMode.UPI), "2026-12-05")!!
        val text = com.akshat.staffregister.data.backup.BackupCodec.encode(repo.createSnapshot())
        bills.cancel(credit.id)

        repo.restore(repo.parseAndValidate(text))
        val dao = db.backupDao()
        val linked = dao.registerEntries().filter { it.billId == credit.id }
        assertEquals(RegisterEntryType.CREDIT_SALE, linked.single().type)
        assertEquals(BillStatus.ACTIVE, dao.bills().single { it.id == credit.id }.status)
        assertEquals(2_700_000L + 2_000L, db.registerDao().run { partyBalance("p1") + partyWaiting("p1") })
        // Cancelling after the restore still removes them.
        assertTrue(bills.cancel(credit.id))
        assertEquals(2_700_000L, db.registerDao().run { partyBalance("p1") + partyWaiting("p1") })
    }

    /** Phase B5: an edited bill keeps its edit time and its changed entries through a backup and restore. */
    @Test fun version6BackupAndRestoreCarriesAnEditedBill() = runBlocking {
        seedPhone()
        seedItems()
        val bills = BillRepository(db)
        val cart = Cart(BillCustomer.Party("p1", "Sharma Stores"), listOf(riceLine))
        val credit = bills.generate(cart, com.akshat.staffregister.domain.BillPayment.PartPaid(10_000, PaymentMode.UPI), "2026-12-05", now = 500)!!
        val edit = bills.edit(credit.id, cart, com.akshat.staffregister.domain.BillPayment.Credit, "2026-12-06", now = 777)
        assertTrue(edit is com.akshat.staffregister.data.repository.EditResult.Saved)
        val text = com.akshat.staffregister.data.backup.BackupCodec.encode(repo.createSnapshot())
        assertEquals(8, org.json.JSONObject(text).getInt("formatVersion"))
        // Changed again after the backup: paid in cash, so the entries go.
        bills.edit(credit.id, cart, com.akshat.staffregister.domain.BillPayment.Full(PaymentMode.CASH), "2026-12-06", now = 888)
        assertTrue(db.registerDao().entriesForBill(credit.id).isEmpty())

        repo.restore(repo.parseAndValidate(text))
        val dao = db.backupDao()
        val bill = dao.bills().single { it.id == credit.id }
        assertEquals(777L, bill.editedAt)
        assertEquals(0L, bill.paidPaise)
        assertEquals(listOf(RegisterEntryType.CREDIT_SALE), dao.registerEntries().filter { it.billId == credit.id }.map { it.type })
        assertEquals(2_700_000L + bill.totalPaise, db.registerDao().run { partyBalance("p1") + partyWaiting("p1") })
    }

    @Test fun anOlderFileKeepsTheCreditEntriesOfTheBillsItKeeps() = runBlocking {
        seedPhone()
        seedItems()
        val cart = Cart(BillCustomer.Party("p1", "Sharma Stores"), listOf(riceLine))
        val credit = BillRepository(db).generate(cart, com.akshat.staffregister.domain.BillPayment.Credit, "2026-12-05")!!
        // A format 3 file: it replaces the register but has no bills, so the phone's bills stay.
        repo.restore(attendanceSnapshot(version = 3).copy(parties = listOf(party), registerEntries = listOf(entry), itemCategories = listOf(category), items = listOf(rice)))
        val dao = db.backupDao()
        assertEquals(listOf(credit.id), dao.registerEntries().mapNotNull { it.billId })
        assertEquals(2_700_000L + 12_000L, db.registerDao().run { partyBalance("p1") + partyWaiting("p1") })
        // And the phone's next backup still passes its checks.
        assertTrue(com.akshat.staffregister.data.backup.BackupValidator.structuralErrors(repo.createSnapshot()).isEmpty())
    }

    @Test fun snapshotOfThePhoneIncludesTheRegister() = runBlocking {
        seedPhone()
        val snapshot = repo.createSnapshot()
        assertEquals(listOf(party), snapshot.parties)
        assertEquals(listOf(entry), snapshot.registerEntries)
        assertEquals(com.akshat.staffregister.data.backup.BackupCodec.FORMAT_VERSION, snapshot.formatVersion)
    }

    /** Phase R2: a linked customer and supplier with a set-off go through a backup and restore intact. */
    @Test fun linksAndSetOffsSurviveBackupAndRestore() = runBlocking {
        val register = com.akshat.staffregister.data.repository.RegisterRepository(db) { "2026-12-05" }
        val customer = register.addParty(
            com.akshat.staffregister.data.repository.PartyDraft("Ramesh", PartyType.CUSTOMER, RegisterBook.MAIN, null, null)
        )!!
        val supplier = register.addLinkedParty(customer)!!
        register.addEntry(customer, RegisterEntryType.CREDIT_SALE, "2026-12-01", 500_000, null)
        register.addEntry(supplier, RegisterEntryType.PURCHASE_ON_CREDIT, "2026-12-01", 300_000, null)
        register.setOff(customer, 300_000, "2026-12-05", null)!!

        val snapshot = repo.createSnapshot()
        val text = com.akshat.staffregister.data.backup.BackupCodec.encode(snapshot)
        db.backupDao().clearRegisterEntries()
        db.backupDao().clearParties()
        repo.restore(com.akshat.staffregister.data.backup.BackupCodec.decode(text))

        val dao = db.registerDao()
        assertEquals(supplier, dao.getParty(customer)!!.linkedPartyId)
        assertEquals(customer, dao.getParty(supplier)!!.linkedPartyId)
        assertEquals(200_000L, dao.run { partyBalance(customer) + partyWaiting(customer) })
        assertEquals(0L, dao.run { partyBalance(supplier) + partyWaiting(supplier) })
        // The restored pair still deletes as one.
        val setOff = db.backupDao().registerEntries().first { it.type == RegisterEntryType.SET_OFF }
        assertEquals(2, register.deleteEntry(setOff.id).size)
    }

    // ----- Phase S2 -----

    @Test fun noSafetyCopyMeansNothingIsRestored() = runBlocking {
        seedPhone()
        // A plain file where the safety folder should be: the safety copy cannot be written.
        val blocked = File(context.cacheDir, "restore-test-blocked").apply { deleteRecursively(); writeText("x") }
        val stuck = BackupRepository(db, BackupSettings(context), blocked)
        try {
            stuck.restore(attendanceSnapshot(version = 1))
            org.junit.Assert.fail("The restore should have been refused")
        } catch (e: com.akshat.staffregister.data.backup.SafetyCopyException) {
            // expected
        } finally {
            blocked.delete()
        }
        // The phone's data is exactly as it was.
        assertEquals(listOf("old"), db.backupDao().employees().map { it.id })
        assertEquals(listOf("p1"), db.backupDao().parties().map { it.id })
    }

    @Test fun makingTheFileAloneDoesNotCountAsABackup() = runBlocking {
        val settings = BackupSettings(context)
        settings.markBackup(1_000L)
        repo.exportToFile(File(context.cacheDir, "restore-test"))
        // Only picking an app in the share sheet counts (BackupSharedReceiver).
        assertEquals(1_000L, settings.lastBackupAt.value)
    }
}
