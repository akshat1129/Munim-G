package com.akshat.staffregister.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.akshat.staffregister.data.local.StaffDatabase
import com.akshat.staffregister.data.repository.EntryDraft
import com.akshat.staffregister.data.repository.PartyDraft
import com.akshat.staffregister.data.repository.RegisterRepository
import com.akshat.staffregister.domain.DailyPageLogic
import com.akshat.staffregister.domain.DailyTotals
import com.akshat.staffregister.domain.LinkRules
import com.akshat.staffregister.domain.RegisterLine
import com.akshat.staffregister.domain.model.PartyType
import com.akshat.staffregister.domain.model.RegisterBook
import com.akshat.staffregister.domain.model.RegisterEntryType.CREDIT_SALE
import com.akshat.staffregister.domain.model.RegisterEntryType.PAYMENT_MADE
import com.akshat.staffregister.domain.model.RegisterEntryType.PAYMENT_RECEIVED
import com.akshat.staffregister.domain.model.RegisterEntryType.PURCHASE_ON_CREDIT
import com.akshat.staffregister.domain.model.RegisterEntryType.SET_OFF
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Phase R2 against a real Room database: the daily page, one-off names, linked parties and set-off. */
@RunWith(AndroidJUnit4::class)
class DailyPageRepositoryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: StaffDatabase
    private lateinit var repo: RegisterRepository
    private val today = "2026-12-05"

    private fun r(rupees: Long) = rupees * 100

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, StaffDatabase::class.java).build()
        repo = RegisterRepository(db) { today }
    }

    @After fun tearDown() = db.close()

    /** With the entries still waiting on the Daily Panna counted. */
    private suspend fun balanceOf(id: String) = repo.observeParties().first().single { it.id == id }.expectedPaise
    private suspend fun party(name: String, type: PartyType = PartyType.CUSTOMER, book: RegisterBook = RegisterBook.MAIN) =
        repo.addParty(PartyDraft(name, type, book, null, null))!!

    private suspend fun dayTotals(date: String = today) =
        DailyPageLogic.totals(repo.observeDay(date).first().map { RegisterLine(it.entry.entryDate, it.entry.type, it.entry.signedAmountPaise, it.entry.settledToday) })

    @Test fun aPaperDayGivesTheSameTotalsAndBalances() = runBlocking {
        val sharma = party("Sharma Stores")
        val ravi = party("Ravi", book = RegisterBook.LOCAL)
        val gupta = party("Gupta Oils", PartyType.SUPPLIER)

        assertNotNull(repo.addEntry(EntryDraft(sharma, null, CREDIT_SALE, today, r(27_000))))
        assertNotNull(repo.addEntry(EntryDraft(null, "Walk-in", CREDIT_SALE, today, r(1_200), settledToday = true)))
        assertNotNull(repo.addEntry(EntryDraft(ravi, null, CREDIT_SALE, today, r(800), settledToday = true)))
        assertNotNull(repo.addEntry(EntryDraft(sharma, null, PAYMENT_RECEIVED, today, r(15_000), note = "cash")))
        assertNotNull(repo.addEntry(EntryDraft(gupta, null, PURCHASE_ON_CREDIT, today, r(8_000))))
        assertNotNull(repo.addEntry(EntryDraft(gupta, null, PAYMENT_MADE, today, r(3_000))))
        assertNotNull(repo.addEntry(EntryDraft(null, "Tempo driver", PURCHASE_ON_CREDIT, today, r(500), settledToday = true)))
        // A back-dated entry belongs to its own day.
        assertNotNull(repo.addEntry(EntryDraft(sharma, null, CREDIT_SALE, "2026-12-01", r(4_000))))

        val day = repo.observeDay(today).first()
        assertEquals(
            listOf("Sharma Stores", "Walk-in", "Ravi", "Sharma Stores", "Gupta Oils", "Gupta Oils", "Tempo driver"),
            day.map { it.name }
        )
        assertEquals(listOf(RegisterBook.MAIN, null, RegisterBook.LOCAL), day.take(3).map { it.book })
        assertEquals(DailyTotals(moneyInPaise = r(17_000), moneyOutPaise = r(3_500)), dayTotals())

        assertEquals(r(16_000), balanceOf(sharma))    // 27,000 + 4,000 - 15,000
        assertEquals(0L, balanceOf(ravi))             // settled the same day
        assertEquals(r(5_000), balanceOf(gupta))
        assertEquals(1, repo.observeDay("2026-12-01").first().size)
        assertEquals(listOf(sharma, gupta, ravi), repo.observeRecentPartyIds().first())
    }

    @Test fun theFormsRulesAreEnforced() = runBlocking {
        val sharma = party("Sharma Stores")
        // A one-off name only for goods settled the same day.
        assertNull(repo.addEntry(EntryDraft(null, "Walk-in", CREDIT_SALE, today, r(100))))
        assertNull(repo.addEntry(EntryDraft(null, "Walk-in", PAYMENT_RECEIVED, today, r(100), settledToday = true)))
        assertNull(repo.addEntry(EntryDraft(null, "  ", CREDIT_SALE, today, r(100), settledToday = true)))
        // Payments are never "settled today"; a set-off is never made from the form; no future dates.
        assertNull(repo.addEntry(EntryDraft(sharma, null, PAYMENT_RECEIVED, today, r(100), settledToday = true)))
        assertNull(repo.addEntry(EntryDraft(sharma, null, SET_OFF, today, r(100))))
        assertNull(repo.addEntry(EntryDraft(sharma, null, CREDIT_SALE, "2026-12-06", r(100))))
        assertNull(repo.addEntry(EntryDraft("missing", null, CREDIT_SALE, today, r(100))))
        // A party wins over a typed name: the one-off name is dropped.
        val id = repo.addEntry(EntryDraft(sharma, "ignored", CREDIT_SALE, today, r(100)))!!
        assertNull(db.registerDao().getEntry(id)!!.oneOffName)
        assertTrue(repo.observeDay(today).first().size == 1)
    }

    @Test fun editingMovesMoneyBetweenDayAndRegister() = runBlocking {
        val sharma = party("Sharma Stores")
        val gupta = party("Gupta Stores")
        val id = repo.addEntry(EntryDraft(sharma, null, CREDIT_SALE, today, r(2_000), settledToday = true))!!
        assertEquals(0L, balanceOf(sharma))
        assertEquals(r(2_000), dayTotals().moneyInPaise)

        // Next morning: not paid after all, so the mark comes off and the balance updates.
        val before = repo.updateEntry(id, EntryDraft(sharma, null, CREDIT_SALE, today, r(2_000), settledToday = false))!!
        assertTrue(before.settledToday)
        assertEquals(r(2_000), balanceOf(sharma))
        assertEquals(0L, dayTotals().moneyInPaise)

        // Wrong party: moved to Gupta Stores.
        repo.updateEntry(id, EntryDraft(gupta, null, CREDIT_SALE, today, r(2_000)))
        assertEquals(0L, balanceOf(sharma))
        assertEquals(r(2_000), balanceOf(gupta))

        // Back to a walk-in settled the same day, then Undo all the way.
        val beforeOneOff = repo.updateEntry(id, EntryDraft(null, "Walk-in", CREDIT_SALE, today, r(2_000), settledToday = true))!!
        assertEquals(0L, balanceOf(gupta))
        assertEquals("Walk-in", repo.observeDay(today).first().single().name)
        repo.revertEntry(beforeOneOff)
        assertEquals(r(2_000), balanceOf(gupta))
        // Refused: an unsettled entry without a party.
        assertNull(repo.updateEntry(id, EntryDraft(null, "Walk-in", CREDIT_SALE, today, r(2_000))))
    }

    @Test fun linkingAPersonWhoIsBothCustomerAndSupplier() = runBlocking {
        val rameshC = party("Ramesh")
        val other = party("Kiran")
        // A link joins one customer and one supplier.
        assertNotNull(repo.linkParties(rameshC, other))

        val rameshS = repo.addLinkedParty(rameshC)!!
        val all = repo.observeParties().first().associateBy { it.id }
        assertEquals(PartyType.SUPPLIER, all.getValue(rameshS).type)
        assertEquals("Ramesh", all.getValue(rameshS).name)
        assertEquals(rameshS, all.getValue(rameshC).linkedPartyId)
        assertEquals(rameshC, all.getValue(rameshS).linkedPartyId)
        assertNull(repo.addLinkedParty(rameshC)) // already linked

        // A linked party keeps its type.
        assertFalse(repo.canChangeType(rameshC))
        assertFalse(repo.updateParty(rameshC, PartyDraft("Ramesh", PartyType.SUPPLIER, RegisterBook.MAIN, null, null)))

        repo.unlinkParty(rameshS)
        val after = repo.observeParties().first().associateBy { it.id }
        assertNull(after.getValue(rameshC).linkedPartyId)
        assertNull(after.getValue(rameshS).linkedPartyId)
        assertTrue(repo.canChangeType(rameshC))

        // Linking an existing pair again, and a new party linked as it is added.
        assertNull(repo.linkParties(rameshS, rameshC))
        val gupta = repo.addParty(PartyDraft("Gupta", PartyType.SUPPLIER, RegisterBook.MAIN, null, null))!!
        val guptaC = repo.addParty(PartyDraft("Gupta", PartyType.CUSTOMER, RegisterBook.LOCAL, null, null), linkTo = gupta)!!
        assertEquals(gupta, repo.observeParties().first().single { it.id == guptaC }.linkedPartyId)
        val actions = db.backupDao().audit().filter { it.entityType == "party" }.map { it.action }
        assertEquals(6, actions.count { it == "LINKED" }) // 3 links made, one audit line per side
        assertEquals(2, actions.count { it == "UNLINKED" })
    }

    @Test fun aNewPartyWhoseLinkIsRefusedIsStillAddedAndTheReasonReported() = runBlocking {
        val customer = party("Ramesh")
        repo.addLinkedParty(customer)!!
        var refused: String? = null
        val late = repo.addParty(
            PartyDraft("Ramesh", PartyType.SUPPLIER, RegisterBook.MAIN, null, null),
            linkTo = customer, onLinkRefused = { refused = it }
        )!!
        assertEquals("Ramesh is already linked to someone else", refused)
        assertNull(repo.observeParties().first().single { it.id == late }.linkedPartyId)

        // A link that is made reports nothing.
        refused = null
        val kiran = party("Kiran")
        val supplier = repo.addParty(
            PartyDraft("Kiran", PartyType.SUPPLIER, RegisterBook.MAIN, null, null),
            linkTo = kiran, onLinkRefused = { refused = it }
        )!!
        assertNull(refused)
        assertEquals(kiran, repo.observeParties().first().single { it.id == supplier }.linkedPartyId)
    }

    @Test fun theScopeSetOffExample() = runBlocking {
        val customer = party("Ramesh")
        val supplier = repo.addLinkedParty(customer)!!
        repo.addEntry(customer, CREDIT_SALE, "2026-12-01", r(5_000), null)
        repo.addEntry(supplier, PURCHASE_ON_CREDIT, "2026-12-02", r(3_000), null)
        assertEquals(r(3_000), LinkRules.suggestedSetOff(balanceOf(customer), balanceOf(supplier)))

        val (a, b) = repo.setOff(customer, r(3_000), today, "settled against goods")!!
        assertEquals(r(2_000), balanceOf(customer))
        assertEquals(0L, balanceOf(supplier))
        assertEquals(r(2_000), LinkRules.net(balanceOf(customer), balanceOf(supplier)))
        assertEquals(DailyTotals(0, 0), dayTotals()) // no cash moved
        val pair = listOf(db.registerDao().getEntry(a)!!, db.registerDao().getEntry(b)!!)
        assertEquals(listOf(b, a), pair.map { it.pairedEntryId })
        assertEquals(listOf(SET_OFF, SET_OFF), pair.map { it.type })

        // A set-off is never edited as an ordinary entry; both halves change together.
        assertNull(repo.updateEntry(b, EntryDraft(supplier, null, PAYMENT_MADE, today, r(1))))
        val old = repo.updateSetOff(b, r(1_000), today, null)
        assertEquals(2, old.size)
        assertEquals(r(4_000), balanceOf(customer))
        assertEquals(r(2_000), balanceOf(supplier))
        repo.revertEntries(old)
        assertEquals(r(2_000), balanceOf(customer))
        assertEquals(0L, balanceOf(supplier))

        // Deleting one half deletes both; Undo brings both back.
        val deleted = repo.deleteEntry(a)
        assertEquals(2, deleted.size)
        assertEquals(r(5_000), balanceOf(customer))
        assertEquals(r(3_000), balanceOf(supplier))
        repo.restoreEntries(deleted)
        assertEquals(r(2_000), balanceOf(customer))
        assertEquals(0L, balanceOf(supplier))

        // Only linked parties can set off, and only valid amounts and dates.
        assertNull(repo.setOff(party("Kiran"), r(10), today, null))
        assertNull(repo.setOff(customer, 0, today, null))
        assertNull(repo.setOff(customer, r(10), "2026-12-06", null))
    }

    @Test fun deletingOneSideRemovesTheLinkAndBothHalvesOfEachSetOff() = runBlocking {
        val customer = party("Ramesh")
        val supplier = repo.addLinkedParty(customer)!!
        repo.addEntry(customer, CREDIT_SALE, "2026-12-01", r(5_000), null)
        repo.addEntry(supplier, PURCHASE_ON_CREDIT, "2026-12-02", r(3_000), null)
        repo.setOff(customer, r(3_000), today, null)

        val preview = repo.deletePreview(supplier)
        assertEquals("Ramesh", preview.linkedName)
        assertEquals(1, preview.setOffs)
        assertEquals(2, preview.entries)

        repo.deleteParty(supplier)
        val left = repo.observeParties().first().single()
        assertEquals(customer, left.id)
        assertNull(left.linkedPartyId)
        assertEquals(r(5_000), left.expectedPaise) // the set-off half on this side went too
        assertEquals(listOf(CREDIT_SALE), repo.observeEntries(customer).first().map { it.type })

        // Undo of a set-off delete after one side is gone does nothing (never half a pair).
        val c2 = party("Anil")
        val s2 = repo.addLinkedParty(c2)!!
        val (x, _) = repo.setOff(c2, r(100), today, null)!!
        val removed = repo.deleteEntry(x)
        repo.deleteParty(s2)
        repo.restoreEntries(removed)
        assertTrue(repo.observeEntries(c2).first().isEmpty())
    }
}
