package com.akshat.staffregister.data

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.akshat.staffregister.data.local.ItemCategoryEntity
import com.akshat.staffregister.data.local.ItemEntity
import com.akshat.staffregister.data.local.PartyEntity
import com.akshat.staffregister.data.local.RegisterEntryEntity
import com.akshat.staffregister.data.local.StaffDatabase
import com.akshat.staffregister.data.repository.BillRepository
import com.akshat.staffregister.data.repository.EditResult
import com.akshat.staffregister.domain.BillCustomer
import com.akshat.staffregister.domain.BillPayment
import com.akshat.staffregister.domain.Cart
import com.akshat.staffregister.domain.CartLine
import com.akshat.staffregister.domain.model.PartyType
import com.akshat.staffregister.domain.model.PaymentMode
import com.akshat.staffregister.domain.model.PricingUnit
import com.akshat.staffregister.domain.model.RegisterBook
import com.akshat.staffregister.domain.model.RegisterEntryType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The shop phone holds real attendance data in database version 1 (and a test phone may hold
 * version 2 from Phase R1). This builds an older database from its exported schema
 * (schemas/.../N.json), fills it with records, then opens it with the app's own Room setup, exactly
 * as the updated app will on the phone. Room runs every upgrade up to the current version and checks
 * the result against that version's schema as it opens; any mismatch throws.
 *
 * (Room's MigrationTestHelper is not used: it needs a newer kotlinx-serialization than the app
 * ships, and changing the app's libraries just for a test helper is not worth the risk.)
 */
@RunWith(AndroidJUnit4::class)
class DatabaseMigrationTest {
    private val dbName = "migration-test.db"
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Before @After fun cleanUp() {
        context.deleteDatabase(dbName)
    }

    private fun schema(version: Int): JSONObject {
        val path = "com.akshat.staffregister.data.local.StaffDatabase/$version.json"
        val text = instrumentation.context.assets.open(path).bufferedReader().use { it.readText() }
        return JSONObject(text).getJSONObject("database")
    }

    private val currentVersion = 9

    /** Creates the tables, indices and Room bookkeeping of an old [version], then the shop's records. */
    private fun createDatabase(version: Int, extra: (SQLiteDatabase) -> Unit = {}) {
        val old = schema(version)
        val file = context.getDatabasePath(dbName).apply { parentFile?.mkdirs() }
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            val entities = old.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                val table = entity.getString("tableName")
                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = entity.optJSONArray("indices") ?: continue
                for (j in 0 until indices.length()) {
                    db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                }
            }
            val setup = old.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            db.version = version

            db.execSQL("INSERT INTO employees (id, name, isActive, notes, createdAt, updatedAt) VALUES ('e1', 'Ravi', 1, 'driver', 1, 2)")
            db.execSQL("INSERT INTO employees (id, name, isActive, notes, createdAt, updatedAt) VALUES ('e2', 'Sunil', 0, NULL, 1, 2)")
            db.execSQL("INSERT INTO wage_rates (id, employeeId, effectiveFrom, dailyWagePaise) VALUES ('r1', 'e1', '2026-01-01', 50000)")
            db.execSQL(
                "INSERT INTO attendance (id, employeeId, workDate, firstHalf, secondHalf, appliedDailyWagePaise, createdAt, updatedAt) " +
                    "VALUES ('a1', 'e1', '2026-11-01', 'PRESENT', 'ABSENT', 50000, 3, 4)"
            )
            db.execSQL(
                "INSERT INTO ledger_transactions (id, employeeId, transactionDate, type, signedAmountPaise, note, attendanceRecordId, createdAt, updatedAt) " +
                    "VALUES ('t1', 'e1', '2026-11-01', 'WAGE_EARNED', 25000, NULL, 'a1', 5, 6)"
            )
            db.execSQL(
                "INSERT INTO ledger_transactions (id, employeeId, transactionDate, type, signedAmountPaise, note, attendanceRecordId, createdAt, updatedAt) " +
                    "VALUES ('t2', 'e1', '2026-11-05', 'WAGE_PAYMENT', -10000, 'cash', NULL, 7, 8)"
            )
            db.execSQL(
                "INSERT INTO audit_log (entityType, entityId, action, beforeValue, afterValue, changedAt) " +
                    "VALUES ('attendance', 'a1', 'SET_FIRST', 'UNMARKED', 'PRESENT', 9)"
            )
            extra(db)
        } finally {
            db.close()
        }
    }

    private fun createVersion1Database() = createDatabase(1)

    private fun assertCurrentSchema(db: StaffDatabase) {
        val sql = db.openHelper.readableDatabase
        assertEquals(currentVersion, sql.version)
        sql.query("SELECT identity_hash FROM room_master_table WHERE id = 42").use { c ->
            c.moveToFirst()
            assertEquals(schema(currentVersion).getString("identityHash"), c.getString(0))
        }
    }

    @Test fun upgradeKeepsEveryExistingRecordAndTheRegisterWorks() = runBlocking {
        createVersion1Database()

        // Opened exactly as the app does (no destructive fallback): Room upgrades and validates here.
        val db = Room.databaseBuilder(context, StaffDatabase::class.java, dbName).build()
        try {
            val backup = db.backupDao()
            assertEquals(listOf("e1", "e2"), backup.employees().map { it.id }.sorted())
            assertEquals("driver", db.employeeDao().getById("e1")?.notes)
            assertEquals(1, backup.wageRates().size)
            assertEquals(1, backup.attendance().size)
            assertEquals(2, backup.ledger().size)
            assertEquals(1, backup.audit().size)
            assertEquals(15_000L, db.ledgerDao().getBalance("e1"))

            // Upgraded (1 -> 2 -> 3 -> 4) to the current schema's identity.
            assertCurrentSchema(db)

            // The new tables start empty and accept register data, including the foreign key.
            assertEquals(0, backup.parties().size)
            assertEquals(0, backup.registerEntries().size)
            val register = db.registerDao()
            register.insertParty(PartyEntity("p1", "Sharma Stores", PartyType.CUSTOMER, RegisterBook.MAIN, createdAt = 1, updatedAt = 1))
            register.insertEntry(
                RegisterEntryEntity(
                    "re1", partyId = "p1", entryDate = "2026-12-05", type = RegisterEntryType.CREDIT_SALE,
                    signedAmountPaise = 2_700_000, createdAt = 2, updatedAt = 2
                )
            )
            register.insertEntry(
                RegisterEntryEntity(
                    "re2", oneOffName = "Walk-in", entryDate = "2026-12-05", type = RegisterEntryType.CREDIT_SALE,
                    signedAmountPaise = 50_000, settledToday = true, createdAt = 3, updatedAt = 3
                )
            )
            assertEquals(listOf("Sharma Stores"), register.observeParties(RegisterBook.MAIN).first().map { it.name })
            val today = register.observeEntriesOn("2026-12-05").first()
            assertEquals(2, today.size)
            assertNull(today.last().partyId)
        } finally {
            db.close()
        }
    }

    /** A phone already on version 2 (Phase R1) keeps its parties and entries; the new links start empty. */
    @Test fun upgradeFromVersion2KeepsTheRegister() = runBlocking {
        createDatabase(2) { db ->
            db.execSQL(
                "INSERT INTO parties (id, name, type, book, phone, note, isArchived, createdAt, updatedAt) " +
                    "VALUES ('p1', 'Sharma Stores', 'CUSTOMER', 'MAIN', '98450', NULL, 0, 1, 1)"
            )
            db.execSQL(
                "INSERT INTO register_entries (id, partyId, oneOffName, entryDate, type, signedAmountPaise, settledToday, note, createdAt, updatedAt) " +
                    "VALUES ('re1', 'p1', NULL, '2026-12-01', 'CREDIT_SALE', 2700000, 0, 'bill', 2, 2)"
            )
            db.execSQL(
                "INSERT INTO register_entries (id, partyId, oneOffName, entryDate, type, signedAmountPaise, settledToday, note, createdAt, updatedAt) " +
                    "VALUES ('re2', NULL, 'Walk-in', '2026-12-01', 'CREDIT_SALE', 50000, 1, NULL, 3, 3)"
            )
        }
        val db = Room.databaseBuilder(context, StaffDatabase::class.java, dbName).build()
        try {
            assertCurrentSchema(db)
            assertEquals(2, db.backupDao().employees().size)
            val party = db.registerDao().getParty("p1")!!
            assertEquals("Sharma Stores", party.name)
            assertNull(party.linkedPartyId)
            assertEquals(2_700_000L, db.registerDao().partyBalance("p1"))
            val entries = db.backupDao().registerEntries().sortedBy { it.id }
            assertEquals(listOf("re1", "re2"), entries.map { it.id })
            assertEquals("bill", entries[0].note)
            assertNull(entries[0].pairedEntryId)
            assertEquals("Walk-in", entries[1].oneOffName)
        } finally {
            db.close()
        }
    }

    /**
     * A phone on version 3 (Phases R2 to S1, the build before B1) keeps its linked parties and
     * set-offs; the item list starts empty and works, and deleting a category keeps its items.
     */
    @Test fun upgradeFromVersion3KeepsTheRegisterAndAddsTheItemList() = runBlocking {
        createDatabase(3) { db ->
            db.execSQL(
                "INSERT INTO parties (id, name, type, book, phone, note, isArchived, createdAt, updatedAt, linkedPartyId) " +
                    "VALUES ('p1', 'Ramesh', 'CUSTOMER', 'MAIN', NULL, NULL, 0, 1, 1, 'p2')"
            )
            db.execSQL(
                "INSERT INTO parties (id, name, type, book, phone, note, isArchived, createdAt, updatedAt, linkedPartyId) " +
                    "VALUES ('p2', 'Ramesh', 'SUPPLIER', 'MAIN', NULL, NULL, 0, 1, 1, 'p1')"
            )
            db.execSQL(
                "INSERT INTO register_entries (id, partyId, oneOffName, entryDate, type, signedAmountPaise, settledToday, note, createdAt, updatedAt, pairedEntryId) " +
                    "VALUES ('re1', 'p1', NULL, '2026-12-01', 'CREDIT_SALE', 500000, 0, NULL, 2, 2, NULL)"
            )
            db.execSQL(
                "INSERT INTO register_entries (id, partyId, oneOffName, entryDate, type, signedAmountPaise, settledToday, note, createdAt, updatedAt, pairedEntryId) " +
                    "VALUES ('so1', 'p1', NULL, '2026-12-05', 'SET_OFF', -300000, 0, NULL, 3, 3, 'so2')"
            )
            db.execSQL(
                "INSERT INTO register_entries (id, partyId, oneOffName, entryDate, type, signedAmountPaise, settledToday, note, createdAt, updatedAt, pairedEntryId) " +
                    "VALUES ('so2', 'p2', NULL, '2026-12-05', 'SET_OFF', -300000, 0, NULL, 3, 3, 'so1')"
            )
        }
        val db = Room.databaseBuilder(context, StaffDatabase::class.java, dbName).build()
        try {
            assertCurrentSchema(db)
            assertEquals(2, db.backupDao().employees().size)
            assertEquals(2, db.backupDao().ledger().size)
            assertEquals("p2", db.registerDao().getParty("p1")!!.linkedPartyId)
            assertEquals(200_000L, db.registerDao().partyBalance("p1"))
            assertEquals("so1", db.registerDao().getEntry("so2")!!.pairedEntryId)

            val backup = db.backupDao()
            assertEquals(0, backup.itemCategories().size)
            assertEquals(0, backup.items().size)
            val catalogue = db.catalogueDao()
            catalogue.insertCategory(ItemCategoryEntity("c1", "Grains", 0))
            catalogue.insertItem(ItemEntity("i1", "Rice (loose)", "c1", PricingUnit.KG, null, 4_800, createdAt = 4, updatedAt = 4))
            catalogue.insertItem(ItemEntity("i2", "Rice 25 kg bag", "c1", PricingUnit.PACK, "bag", 115_000, createdAt = 5, updatedAt = 5))
            assertEquals(listOf("Rice (loose)", "Rice 25 kg bag"), catalogue.observeItems().first().map { it.name })
            assertEquals(PricingUnit.PACK, catalogue.getItem("i2")!!.pricingUnit)
            // The foreign key keeps items when their category goes.
            catalogue.deleteCategory("c1")
            assertNull(catalogue.getItem("i1")!!.categoryId)
        } finally {
            db.close()
        }
    }

    @Test fun upgradeFromVersion4KeepsTheItemListAndAddsBills() = runBlocking {
        createDatabase(4) { db ->
            db.execSQL(
                "INSERT INTO parties (id, name, type, book, phone, note, isArchived, createdAt, updatedAt, linkedPartyId) " +
                    "VALUES ('p1', 'Ramesh Kumar', 'CUSTOMER', 'MAIN', NULL, NULL, 0, 1, 1, NULL)"
            )
            db.execSQL("INSERT INTO item_categories (id, name, sortOrder) VALUES ('c1', 'Grains', 0)")
            db.execSQL(
                "INSERT INTO items (id, name, categoryId, pricingUnit, packLabel, pricePaise, isArchived, createdAt, updatedAt) " +
                    "VALUES ('i1', 'Sugar (loose)', 'c1', 'KG', NULL, 4400, 0, 4, 4)"
            )
            db.execSQL(
                "INSERT INTO items (id, name, categoryId, pricingUnit, packLabel, pricePaise, isArchived, createdAt, updatedAt) " +
                    "VALUES ('i2', 'Rice 25 kg bag', 'c1', 'PACK', 'bag', 115000, 0, 5, 5)"
            )
            db.execSQL(
                "INSERT INTO audit_log (entityType, entityId, action, beforeValue, afterValue, changedAt) " +
                    "VALUES ('item', 'i1', 'ADDED', NULL, 'Sugar (loose)', 6)"
            )
        }
        val db = Room.databaseBuilder(context, StaffDatabase::class.java, dbName).build()
        try {
            assertCurrentSchema(db)
            val backup = db.backupDao()
            assertEquals(2, backup.employees().size)
            assertEquals(1, backup.parties().size)
            assertEquals(listOf("Rice 25 kg bag", "Sugar (loose)"), db.catalogueDao().observeItems().first().map { it.name })
            assertEquals(2, backup.audit().size)
            assertEquals(0, backup.bills().size)
            assertEquals(0, backup.billLines().size)

            // Bills work on the upgraded database.
            val sugar = CartLine("i1", "Sugar (loose)", PricingUnit.KG, null, 4_400, 2_500, 11_000)
            val bag = CartLine("i2", "Rice 25 kg bag", PricingUnit.PACK, "bag", 115_000, 1_000, 115_000)
            val cart = Cart(BillCustomer.Party("p1", "Ramesh Kumar"), listOf(sugar, bag), discountPaise = 1_000)
            val saved = BillRepository(db).generate(cart, PaymentMode.CASH, "2026-12-05")!!
            assertEquals(1, saved.number)
            assertEquals(125_000L, backup.bills().single().totalPaise)
            // Deleting the item or the party keeps the bill and its copies, without the link.
            db.catalogueDao().deleteItem("i1")
            assertNull(backup.billLines().single { it.lineNo == 1 }.itemId)
            assertEquals("Sugar (loose)", backup.billLines().single { it.lineNo == 1 }.itemName)
            db.openHelper.writableDatabase.execSQL("DELETE FROM parties WHERE id = 'p1'")
            assertNull(backup.bills().single().partyId)
            assertEquals("Ramesh Kumar", backup.bills().single().customerName)
        } finally {
            db.close()
        }
    }

    @Test fun upgradeFromVersion5KeepsBillsAndTheRegisterAndAddsTheBillLink() = runBlocking {
        createDatabase(5) { db ->
            db.execSQL(
                "INSERT INTO parties (id, name, type, book, phone, note, isArchived, createdAt, updatedAt, linkedPartyId) " +
                    "VALUES ('p1', 'Ramesh Kumar', 'CUSTOMER', 'MAIN', NULL, NULL, 0, 1, 1, NULL)"
            )
            db.execSQL(
                "INSERT INTO register_entries (id, partyId, oneOffName, entryDate, type, signedAmountPaise, settledToday, note, createdAt, updatedAt, pairedEntryId) " +
                    "VALUES ('re1', 'p1', NULL, '2026-12-01', 'CREDIT_SALE', 200000, 0, NULL, 2, 2, NULL)"
            )
            db.execSQL(
                "INSERT INTO bills (id, billNumber, billDate, createdAt, updatedAt, partyId, customerName, subtotalPaise, discountPaise, " +
                    "roundOffPaise, totalPaise, paidPaise, paidMode, creditPaise, creditBook, status, imagePath) " +
                    "VALUES ('b1', 1, '2026-12-05', 3, 3, 'p1', 'Ramesh Kumar', 12000, 0, 0, 12000, 12000, 'CASH', 0, NULL, 'ACTIVE', NULL)"
            )
            db.execSQL(
                "INSERT INTO bill_lines (id, billId, lineNo, itemId, itemName, pricingUnit, packLabel, quantityMilli, ratePaise, amountPaise) " +
                    "VALUES ('l1', 'b1', 1, NULL, 'Rice (loose)', 'KG', NULL, 2500, 4800, 12000)"
            )
        }
        val db = Room.databaseBuilder(context, StaffDatabase::class.java, dbName).build()
        try {
            assertCurrentSchema(db)
            val backup = db.backupDao()
            assertEquals(2, backup.employees().size)
            assertEquals(listOf("b1"), backup.bills().map { it.id })
            assertEquals(1, backup.billLines().size)
            val old = backup.registerEntries().single()
            assertEquals("re1", old.id)
            assertNull(old.billId)
            assertEquals(200_000L, db.registerDao().partyBalance("p1"))

            // A part-paid bill on the upgraded database writes its linked entries.
            val line = CartLine(null, "Rice 25 kg bag", PricingUnit.PACK, "bag", 125_000, 1_000, 125_000)
            val cart = Cart(BillCustomer.Party("p1", "Ramesh Kumar"), listOf(line))
            val saved = BillRepository(db).generate(cart, BillPayment.PartPaid(100_000, PaymentMode.CASH), "2026-12-05")!!
            assertEquals(2, saved.number)
            assertEquals(25_000L, db.registerDao().entriesForBill(saved.id).single().signedAmountPaise)
            // The old balance stays in the register; the new bill waits on the Daily Panna.
            assertEquals(200_000L, db.registerDao().partyBalance("p1"))
            assertEquals(25_000L, db.registerDao().partyWaiting("p1"))
            // The unique index keeps one entry of each type per bill.
            val dup = db.registerDao().entriesForBill(saved.id).first().copy(id = "dup")
            assertTrue(runCatching { db.registerDao().insertEntry(dup) }.isFailure)
        } finally {
            db.close()
        }
    }

    @Test fun upgradeFromVersion6KeepsCreditBillsAndAddsTheEditTime() = runBlocking {
        createDatabase(6) { db ->
            db.execSQL(
                "INSERT INTO parties (id, name, type, book, phone, note, isArchived, createdAt, updatedAt, linkedPartyId) " +
                    "VALUES ('p1', 'Ramesh Kumar', 'CUSTOMER', 'MAIN', NULL, NULL, 0, 1, 1, NULL)"
            )
            db.execSQL(
                "INSERT INTO bills (id, billNumber, billDate, createdAt, updatedAt, partyId, customerName, subtotalPaise, discountPaise, " +
                    "roundOffPaise, totalPaise, paidPaise, paidMode, creditPaise, creditBook, status, imagePath) " +
                    "VALUES ('b1', 1, '2026-12-05', 3, 3, 'p1', 'Ramesh Kumar', 125000, 0, 0, 125000, 0, NULL, 125000, 'MAIN', 'ACTIVE', NULL)"
            )
            db.execSQL(
                "INSERT INTO bill_lines (id, billId, lineNo, itemId, itemName, pricingUnit, packLabel, quantityMilli, ratePaise, amountPaise) " +
                    "VALUES ('l1', 'b1', 1, NULL, 'Rice 25 kg bag', 'PACK', 'bag', 1000, 125000, 125000)"
            )
            db.execSQL(
                "INSERT INTO register_entries (id, partyId, oneOffName, entryDate, type, signedAmountPaise, settledToday, note, createdAt, updatedAt, pairedEntryId, billId) " +
                    "VALUES ('re1', 'p1', NULL, '2026-12-05', 'CREDIT_SALE', 125000, 0, 'Bill #1', 3, 3, NULL, 'b1')"
            )
        }
        val db = Room.databaseBuilder(context, StaffDatabase::class.java, dbName).build()
        try {
            assertCurrentSchema(db)
            val backup = db.backupDao()
            assertEquals(2, backup.employees().size)
            val bill = backup.bills().single()
            assertNull(bill.editedAt)
            assertEquals(125_000L, bill.creditPaise)
            assertEquals("b1", backup.registerEntries().single().billId)
            assertEquals(125_000L, db.registerDao().partyBalance("p1"))

            // The upgraded credit bill can be edited: same number, its entry follows, the time is kept.
            val line = CartLine(null, "Rice 25 kg bag", PricingUnit.PACK, "bag", 110_000, 1_000, 110_000)
            val cart = Cart(BillCustomer.Party("p1", "Ramesh Kumar"), listOf(line))
            val result = BillRepository(db).edit("b1", cart, BillPayment.Credit, "2026-12-06", now = 50)
            assertEquals(1, (result as EditResult.Saved).bill.number)
            assertEquals(50L, db.billDao().getBill("b1")!!.editedAt)
            assertNotNull(db.registerDao().entriesForBill("b1").singleOrNull { it.signedAmountPaise == 110_000L })
            assertEquals(110_000L, db.registerDao().partyBalance("p1"))
        } finally {
            db.close()
        }
    }

    @Test fun upgradeFromVersion7KeepsTheRegisterAsItWas() = runBlocking {
        createDatabase(7) { db ->
            db.execSQL(
                "INSERT INTO parties (id, name, type, book, phone, note, isArchived, createdAt, updatedAt, linkedPartyId) " +
                    "VALUES ('p1', 'Ramesh Kumar', 'CUSTOMER', 'MAIN', NULL, NULL, 0, 1, 1, NULL)"
            )
            fun entry(id: String, party: String?, name: String?, type: String, paise: Long, settled: Int) = db.execSQL(
                "INSERT INTO register_entries (id, partyId, oneOffName, entryDate, type, signedAmountPaise, settledToday, note, createdAt, updatedAt, pairedEntryId, billId) " +
                    "VALUES (?, ?, ?, '2026-12-16', '$type', $paise, $settled, NULL, 3, 3, NULL, NULL)", arrayOf(id, party, name)
            )
            entry("sale", "p1", null, "CREDIT_SALE", 125_000, 0)
            entry("paid", "p1", null, "PAYMENT_RECEIVED", -25_000, 0)
            entry("settled", "p1", null, "CREDIT_SALE", 7_000, 1)
            entry("walkin", null, "Walk-in", "CREDIT_SALE", 5_000, 1)
        }
        val db = Room.databaseBuilder(context, StaffDatabase::class.java, dbName).build()
        try {
            assertCurrentSchema(db)
            val byId = db.backupDao().registerEntries().associateBy { it.id }
            assertEquals(mapOf("sale" to true, "paid" to true, "settled" to false, "walkin" to false), byId.mapValues { it.value.carriedOver })
            // Nothing the shop already wrote is asked to be carried over, and no balance moves.
            assertEquals(0, db.registerDao().waitingCount())
            assertEquals(100_000L, db.registerDao().partyBalance("p1"))
        } finally {
            db.close()
        }
    }

    @Test fun version8PartPaymentKeepsTheSaleAndAnySeparatePayment() = runBlocking {
        createDatabase(8) { db ->
            db.execSQL("""
                INSERT INTO parties (id, name, type, book, isArchived, createdAt, updatedAt)
                VALUES ('p1','Customer','CUSTOMER','MAIN',0,1,1)
            """.trimIndent())
            db.execSQL("""
                INSERT INTO bills (id,billNumber,billDate,createdAt,updatedAt,partyId,customerName,
                    subtotalPaise,discountPaise,roundOffPaise,totalPaise,paidPaise,paidMode,creditPaise,creditBook,status)
                VALUES ('b',1,'2026-12-05',1,1,'p1','Customer',45000,0,0,45000,20000,'UPI',25000,'MAIN','ACTIVE')
            """.trimIndent())
            db.execSQL("""
                INSERT INTO register_entries (id,partyId,entryDate,type,signedAmountPaise,settledToday,createdAt,updatedAt,billId,carriedOver)
                VALUES ('sale','p1','2026-12-05','CREDIT_SALE',45000,0,1,1,'b',0),
                       ('checkout','p1','2026-12-05','PAYMENT_RECEIVED',-20000,0,2,2,'b',0),
                       ('later','p1','2026-12-05','PAYMENT_RECEIVED',-5000,0,3,3,NULL,1)
            """.trimIndent())
        }
        val db = Room.databaseBuilder(context, StaffDatabase::class.java, dbName).build()
        try {
            assertCurrentSchema(db)
            val dao = db.registerDao()
            val sale = dao.entriesForBill("b").single()
            assertEquals("sale", sale.id)
            assertEquals(25_000L, sale.signedAmountPaise)
            assertTrue(sale.isWaiting)
            assertEquals(-5_000L, dao.partyBalance("p1"))
            assertEquals(25_000L, dao.partyWaiting("p1"))
            assertEquals(20_000L, db.billDao().getBill("b")!!.paidPaise)
        } finally {
            db.close()
        }
    }

    @Test fun reopeningAnUpgradedDatabaseChangesNothing() = runBlocking {
        createVersion1Database()
        Room.databaseBuilder(context, StaffDatabase::class.java, dbName).build().apply {
            backupDao().employees(); close()
        }
        val db = Room.databaseBuilder(context, StaffDatabase::class.java, dbName).build()
        try {
            assertEquals(2, db.backupDao().employees().size)
            assertEquals(2, db.backupDao().ledger().size)
        } finally {
            db.close()
        }
    }
}
