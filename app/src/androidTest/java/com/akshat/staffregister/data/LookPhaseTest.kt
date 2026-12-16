package com.akshat.staffregister.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.akshat.staffregister.data.local.StaffDatabase
import com.akshat.staffregister.data.repository.AttendanceRepository
import com.akshat.staffregister.data.repository.BillRepository
import com.akshat.staffregister.data.repository.EmployeeRepository
import com.akshat.staffregister.data.repository.EntryDraft
import com.akshat.staffregister.data.repository.PartyDraft
import com.akshat.staffregister.data.repository.RegisterRepository
import com.akshat.staffregister.domain.BillCustomer
import com.akshat.staffregister.domain.BillPayment
import com.akshat.staffregister.domain.Cart
import com.akshat.staffregister.domain.CartLine
import com.akshat.staffregister.domain.LastActivity
import com.akshat.staffregister.domain.model.AttendanceStatus
import com.akshat.staffregister.domain.model.Half
import com.akshat.staffregister.domain.model.PartyType
import com.akshat.staffregister.domain.model.PricingUnit
import com.akshat.staffregister.domain.model.RegisterBook
import com.akshat.staffregister.domain.model.RegisterEntryType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Phase U1's two data features against a real Room database: "All present" and the line under a party's name. */
@RunWith(AndroidJUnit4::class)
class LookPhaseTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val day = "2026-12-06"
    private lateinit var db: StaffDatabase
    private lateinit var attendance: AttendanceRepository
    private lateinit var employees: EmployeeRepository
    private lateinit var register: RegisterRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, StaffDatabase::class.java).build()
        attendance = AttendanceRepository(db)
        employees = EmployeeRepository(db, attendance)
        register = RegisterRepository(db) { day }
    }

    @After fun tearDown() = db.close()

    private suspend fun marks(id: String) = db.attendanceDao().find(id, day).let { it?.firstHalf to it?.secondHalf }

    @Test fun allPresentFillsOnlyBlankHalvesAndUndoClearsExactlyThose() = runBlocking {
        val ravi = employees.addEmployee("Ravi", 50_000, null)
        val sunita = employees.addEmployee("Sunita", 45_000, null)
        val mohan = employees.addEmployee("Mohan", null, null)
        attendance.setStatus(sunita, day, Half.FIRST, AttendanceStatus.ABSENT)
        attendance.setStatus(mohan, day, Half.FIRST, AttendanceStatus.PRESENT)
        attendance.setStatus(mohan, day, Half.SECOND, AttendanceStatus.PRESENT)

        val changed = attendance.markUnmarkedPresent(listOf(ravi, sunita, mohan), day)

        assertEquals(setOf(ravi to Half.FIRST, ravi to Half.SECOND, sunita to Half.SECOND), changed.toSet())
        assertEquals(AttendanceStatus.PRESENT to AttendanceStatus.PRESENT, marks(ravi))
        // A deliberate Absent is never overwritten.
        assertEquals(AttendanceStatus.ABSENT to AttendanceStatus.PRESENT, marks(sunita))
        assertEquals(AttendanceStatus.PRESENT to AttendanceStatus.PRESENT, marks(mohan))
        // Wages follow the marks as for a tap: Ravi earns a full day.
        assertEquals(50_000L, db.ledgerDao().getBalance(ravi))

        attendance.clearHalves(changed, day)

        assertEquals(null to null, marks(ravi))
        assertEquals(AttendanceStatus.ABSENT to null, marks(sunita))
        assertEquals(AttendanceStatus.PRESENT to AttendanceStatus.PRESENT, marks(mohan))
        assertEquals(0L, db.ledgerDao().getBalance(ravi))
    }

    @Test fun allPresentWithEverythingMarkedChangesNothing() = runBlocking {
        val ravi = employees.addEmployee("Ravi", 50_000, null)
        attendance.setStatus(ravi, day, Half.FIRST, AttendanceStatus.ABSENT)
        attendance.setStatus(ravi, day, Half.SECOND, AttendanceStatus.ABSENT)
        assertTrue(attendance.markUnmarkedPresent(listOf(ravi), day).isEmpty())
        assertEquals(AttendanceStatus.ABSENT to AttendanceStatus.ABSENT, marks(ravi))
    }

    @Test fun eachPartysLatestEntryIsFoundWithItsBillNumber() = runBlocking {
        val ramesh = register.addParty(PartyDraft("Ramesh Kumar", PartyType.CUSTOMER, RegisterBook.MAIN, null, null))!!
        val gupta = register.addParty(PartyDraft("Gupta Wholesale", PartyType.SUPPLIER, RegisterBook.MAIN, null, null))!!
        val quiet = register.addParty(PartyDraft("No entries", PartyType.CUSTOMER, RegisterBook.MAIN, null, null))!!
        val local = register.addParty(PartyDraft("Ravi", PartyType.CUSTOMER, RegisterBook.LOCAL, null, null))!!

        register.addEntry(EntryDraft(ramesh, null, RegisterEntryType.CREDIT_SALE, "2026-12-04", 200_000))
        register.addEntry(EntryDraft(gupta, null, RegisterEntryType.PURCHASE_ON_CREDIT, day, 500_000))
        register.addEntry(EntryDraft(local, null, RegisterEntryType.CREDIT_SALE, day, 80_000))
        // Ramesh's latest is a credit bill written today.
        val line = CartLine(null, "Rice 25 kg bag", PricingUnit.PACK, "bag", 115_000, 2_000, 230_000)
        val bill = BillRepository(db).generate(Cart(BillCustomer.Party(ramesh, "Ramesh Kumar"), listOf(line)), BillPayment.Credit, day)!!

        assertTrue(register.observeLatestEntries(RegisterBook.MAIN).first().isEmpty()) // nothing carried over yet
        register.carryOver(register.observeCarryOverList(day).first().map { it.entry.id })
        val main = register.observeLatestEntries(RegisterBook.MAIN).first()

        assertEquals(setOf(ramesh, gupta), main.keys)
        assertNull(main[quiet])
        val r = main.getValue(ramesh)
        assertEquals(RegisterEntryType.CREDIT_SALE, r.type)
        assertEquals(bill.number, r.billNumber)
        assertEquals("Bill #${bill.number} on credit today", LastActivity.describe(r.type, r.signedAmountPaise, r.entryDate, r.billNumber, day))
        val g = main.getValue(gupta)
        assertEquals("bought ₹5,000 on credit today", LastActivity.describe(g.type, g.signedAmountPaise, g.entryDate, g.billNumber, day))
        assertNull(g.billNumber)
        // Each book only lists its own parties.
        assertEquals(setOf(local), register.observeLatestEntries(RegisterBook.LOCAL).first().keys)
    }

    @Test fun archivedPartiesAreLeftOut() = runBlocking {
        val ramesh = register.addParty(PartyDraft("Ramesh Kumar", PartyType.CUSTOMER, RegisterBook.MAIN, null, null))!!
        register.addEntry(EntryDraft(ramesh, null, RegisterEntryType.CREDIT_SALE, day, 10_000))
        register.addEntry(EntryDraft(ramesh, null, RegisterEntryType.PAYMENT_RECEIVED, day, 10_000))
        register.carryOver(register.observeCarryOverList(day).first().map { it.entry.id })
        assertEquals(RegisterEntryType.PAYMENT_RECEIVED, register.observeLatestEntries(RegisterBook.MAIN).first().getValue(ramesh).type)
        register.setArchived(ramesh, true)
        assertFalse(register.observeLatestEntries(RegisterBook.MAIN).first().containsKey(ramesh))
    }
}
