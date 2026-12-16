package com.akshat.staffregister.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.akshat.staffregister.data.local.RegisterEntryEntity
import com.akshat.staffregister.data.local.StaffDatabase
import com.akshat.staffregister.data.repository.PartyDraft
import com.akshat.staffregister.data.repository.RegisterRepository
import com.akshat.staffregister.domain.RegisterBalances
import com.akshat.staffregister.domain.RegisterTotals
import com.akshat.staffregister.domain.model.PartyType
import com.akshat.staffregister.domain.model.RegisterBook
import com.akshat.staffregister.domain.model.RegisterEntryType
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

/** The register repository against a real Room database, using the R1 hand-worked example. */
@RunWith(AndroidJUnit4::class)
class RegisterRepositoryTest {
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

    @Test fun handWorkedExampleBalancesAndTotals() = runBlocking {
        val sharma = repo.addParty(
            PartyDraft("Sharma Stores", PartyType.CUSTOMER, RegisterBook.MAIN, "98450 12345", null),
            openingPaise = r(10_000), openingDate = "2026-11-01"
        )!!
        assertNotNull(repo.addEntry(sharma, RegisterEntryType.CREDIT_SALE, "2026-11-03", r(27_000), null))
        assertNotNull(repo.addEntry(sharma, RegisterEntryType.PAYMENT_RECEIVED, "2026-11-05", r(15_000), "cash"))
        // A sale settled the same day (made directly, as the R2 daily page will) never counts.
        db.registerDao().insertEntry(
            RegisterEntryEntity("settled", sharma, null, "2026-11-04", RegisterEntryType.CREDIT_SALE, r(1_200), true, null, 1, 1)
        )

        val gupta = repo.addParty(
            PartyDraft("Gupta Oils", PartyType.SUPPLIER, RegisterBook.MAIN, null, null),
            openingPaise = r(500), openingOutstanding = false, openingDate = "2026-11-01"
        )!!
        repo.addEntry(gupta, RegisterEntryType.PURCHASE_ON_CREDIT, "2026-11-02", r(8_000), null)
        repo.addEntry(gupta, RegisterEntryType.PAYMENT_MADE, "2026-11-06", r(3_000), null)

        val ravi = repo.addParty(PartyDraft("Ravi", PartyType.CUSTOMER, RegisterBook.LOCAL, null, null))!!
        repo.addEntry(ravi, RegisterEntryType.PAYMENT_RECEIVED, "2026-11-07", r(2_000), null)

        repo.carryOver(listOf(sharma, gupta, ravi).flatMap { repo.observeEntries(it).first() }.map { it.id })
        assertEquals(r(22_000), balanceOf(sharma))
        assertEquals(r(4_500), balanceOf(gupta))
        assertEquals(-r(2_000), balanceOf(ravi))
        assertEquals(RegisterTotals(r(22_000), r(4_500)), RegisterBalances.totals(repo.observeParties().first()))

        // The entries in date order, with the signs the convention says.
        val entries = repo.observeEntries(sharma).first()
        assertEquals(listOf(r(10_000), r(27_000), r(1_200), -r(15_000)), entries.map { it.signedAmountPaise })
        assertEquals("cash", entries.last().note)
    }

    @Test fun invalidInputIsRefused() = runBlocking {
        assertNull(repo.addParty(PartyDraft("   ", PartyType.CUSTOMER, RegisterBook.MAIN, null, null)))
        val id = repo.addParty(PartyDraft("  Sharma   Stores ", PartyType.CUSTOMER, RegisterBook.MAIN, " ", " "))!!
        val party = db.registerDao().getParty(id)!!
        assertEquals("Sharma Stores", party.name)
        assertNull(party.phone)
        assertNull(party.note)

        assertNull(repo.addEntry(id, RegisterEntryType.CREDIT_SALE, "2026-12-06", r(1), null))   // future date
        assertNull(repo.addEntry(id, RegisterEntryType.CREDIT_SALE, today, 0, null))             // zero
        assertNull(repo.addEntry(id, RegisterEntryType.PAYMENT_MADE, today, r(1), null))        // supplier type
        assertNull(repo.addEntry("missing", RegisterEntryType.CREDIT_SALE, today, r(1), null))
        assertTrue(repo.observeEntries(id).first().isEmpty())
    }

    @Test fun typeChangesOnlyWhileJustAnOpeningBalanceExists() = runBlocking {
        val id = repo.addParty(PartyDraft("A", PartyType.CUSTOMER, RegisterBook.MAIN, null, null), openingPaise = r(100))!!
        assertTrue(repo.updateParty(id, PartyDraft("A", PartyType.SUPPLIER, RegisterBook.MAIN, null, null)))
        repo.addEntry(id, RegisterEntryType.PURCHASE_ON_CREDIT, today, r(50), null)
        assertFalse(repo.canChangeType(id))
        assertFalse(repo.updateParty(id, PartyDraft("A", PartyType.CUSTOMER, RegisterBook.MAIN, null, null)))
        assertEquals(PartyType.SUPPLIER, db.registerDao().getParty(id)!!.type)
    }

    @Test fun movingBookKeepsHistoryAndBalance() = runBlocking {
        val id = repo.addParty(PartyDraft("A", PartyType.CUSTOMER, RegisterBook.LOCAL, null, null))!!
        repo.addEntry(id, RegisterEntryType.CREDIT_SALE, today, r(700), null)
        assertTrue(repo.updateParty(id, PartyDraft("A", PartyType.CUSTOMER, RegisterBook.MAIN, null, "moved")))
        val row = repo.observeParties().first().single()
        assertEquals(RegisterBook.MAIN, row.book)
        assertEquals(r(700), row.expectedPaise)
    }

    @Test fun editDeleteAndUndoAreAudited() = runBlocking {
        val id = repo.addParty(PartyDraft("A", PartyType.CUSTOMER, RegisterBook.MAIN, null, null))!!
        val entryId = repo.addEntry(id, RegisterEntryType.CREDIT_SALE, today, r(1_000), null)!!

        val before = repo.updateEntry(entryId, RegisterEntryType.CREDIT_SALE, today, r(1_500), "corrected")!!
        assertEquals(r(1_500), balanceOf(id))
        repo.revertEntry(before)
        assertEquals(r(1_000), balanceOf(id))

        val deleted = repo.deleteEntry(entryId).single()
        assertEquals(0L, balanceOf(id))
        repo.restoreEntries(listOf(deleted))
        assertEquals(r(1_000), balanceOf(id))
        repo.restoreEntries(listOf(deleted)) // a second undo does nothing
        assertEquals(1, repo.observeEntries(id).first().size)

        val actions = db.backupDao().audit().filter { it.entityType == "register_entry" }.map { it.action }
        assertEquals(listOf("ADDED", "EDITED", "REVERTED", "DELETED", "RESTORED"), actions)
    }

    @Test fun archiveAndDelete() = runBlocking {
        val id = repo.addParty(PartyDraft("A", PartyType.CUSTOMER, RegisterBook.MAIN, null, null), openingPaise = r(300))!!
        repo.addEntry(id, RegisterEntryType.CREDIT_SALE, today, r(200), null)
        repo.setArchived(id, true)
        assertTrue(repo.observeParties().first().single().isArchived)

        val preview = repo.deletePreview(id)
        assertEquals(2, preview.entries)
        assertEquals(r(500), preview.balancePaise)

        repo.deleteParty(id)
        assertTrue(repo.observeParties().first().isEmpty())
        assertTrue(db.backupDao().registerEntries().isEmpty()) // cascaded
        val deleted = db.backupDao().audit().last()
        assertEquals("DELETED", deleted.action)
        assertTrue(deleted.afterValue!!.contains("₹500"))
    }
}
