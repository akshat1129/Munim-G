package com.akshat.staffregister.data.repository

import androidx.room.withTransaction
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.core.formatInr
import com.akshat.staffregister.data.local.AuditLogEntity
import com.akshat.staffregister.data.local.LatestEntryRow
import com.akshat.staffregister.data.local.PartyEntity
import com.akshat.staffregister.data.local.RegisterEntryEntity
import com.akshat.staffregister.data.local.StaffDatabase
import com.akshat.staffregister.domain.ClearingLine
import com.akshat.staffregister.domain.LinkRules
import com.akshat.staffregister.domain.PartySummary
import com.akshat.staffregister.domain.RegisterRules
import com.akshat.staffregister.domain.model.PartyType
import com.akshat.staffregister.domain.model.RegisterBook
import com.akshat.staffregister.domain.model.RegisterEntryType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.util.UUID
import com.akshat.staffregister.domain.CarryOverRules
import com.akshat.staffregister.domain.SettleItem
import com.akshat.staffregister.domain.SettlePlan

/** The editable details of a party (the form's fields). */
data class PartyDraft(
    val name: String,
    val type: PartyType,
    val book: RegisterBook,
    val phone: String?,
    val note: String?
)

/**
 * What deleting a party would remove, shown before the owner confirms. [linkedName] is the linked
 * party, if any; [setOffs] is how many set-offs will also disappear from that party's history.
 * [creditBills] is how many bills have entries in the account: while there are any, the party
 * cannot be deleted (scope 14), only archived.
 */
data class PartyDeletePreview(
    val entries: Int,
    val balancePaise: Long,
    val linkedName: String? = null,
    val setOffs: Int = 0,
    val creditBills: Int = 0
)

/**
 * One entry as the forms make it: a saved party, or a one-off name for a deal settled the same
 * day. The amount is positive; the sign comes from the type ([outstanding] only matters for an
 * opening balance: true = money is owed, false = paid in advance).
 */
data class EntryDraft(
    val partyId: String?,
    val oneOffName: String?,
    val type: RegisterEntryType,
    val date: String,
    val amountPaise: Long,
    val settledToday: Boolean = false,
    val note: String? = null,
    val outstanding: Boolean = true
)

/** The entry as the clearing rules see it. */
fun RegisterEntryEntity.toClearingLine() = ClearingLine(id, entryDate, type, signedAmountPaise, settledToday, pairedEntryId)

/** One line of the daily page: the entry with its party's name and book (null for a one-off name). */
data class DailyEntry(val entry: RegisterEntryEntity, val name: String, val book: RegisterBook?, val partyType: PartyType?)

/**
 * Customers, suppliers and their register entries. Every change is written to the audit log
 * (entity types "party" and "register_entry"), and entry changes return what an Undo needs.
 * Business rules come from [RegisterRules] and [LinkRules]; nothing is ever blocked because of a balance.
 */
class RegisterRepository(private val db: StaffDatabase, private val today: () -> String = { Dates.today() }) {
    private val dao get() = db.registerDao()

    /** Every party with its derived balance, archived ones included. */
    fun observeParties(): Flow<List<PartySummary>> =
        combine(dao.observeAllParties(), dao.observePartyBalances(), dao.observePartyWaiting()) { parties, balances, waiting ->
            val byParty = balances.associate { it.partyId to it.balancePaise }
            val waitingByParty = waiting.associate { it.partyId to it.balancePaise }
            parties.map { it.toSummary(byParty[it.id] ?: 0L, waitingByParty[it.id] ?: 0L) }
        }

    fun observeParty(id: String): Flow<PartyEntity?> = dao.observeParty(id)

    /** All of a party's entries in date order, whether in the register, waiting or settled. */
    fun observeEntries(partyId: String): Flow<List<RegisterEntryEntity>> = dao.observeEntriesFor(partyId)

    /** A party's entries as the clearing rules see them, waiting ones counted (for the payment preview). */
    suspend fun clearingLines(partyId: String): List<ClearingLine> = dao.entriesFor(partyId).map { it.toClearingLine() }

    /** Every entry in the register of a book's active parties, in order. */
    fun observeEntriesInBook(book: RegisterBook): Flow<List<RegisterEntryEntity>> = dao.observeEntriesInBook(book)

    /** Each active party's latest entry in one book, keyed by party. */
    fun observeLatestEntries(book: RegisterBook): Flow<Map<String, LatestEntryRow>> =
        dao.observeLatestEntries(book).map { rows -> rows.associateBy { it.partyId } }

    /** Parties most recently written to, newest first. */
    fun observeRecentPartyIds(): Flow<List<String>> = dao.observeRecentPartyIds()

    /** A day of the daily page, in the order the entries were written (paper order). */
    fun observeDay(date: String): Flow<List<DailyEntry>> = named(dao.observeEntriesOn(date))

    /** The carry-over list: all of [today], and what still waits from other days (with what was settled then). */
    fun observeCarryOverList(today: String): Flow<List<DailyEntry>> = named(dao.observeCarryOverList(today))

    /** How many entries wait on the Daily Panna, on any day. */
    fun observeWaitingCount(): Flow<Int> = dao.observeWaitingCount()

    private fun named(source: Flow<List<RegisterEntryEntity>>): Flow<List<DailyEntry>> =
        combine(source, dao.observeAllParties()) { entries, parties ->
            val byId = parties.associateBy { it.id }
            entries.map { e ->
                val p = e.partyId?.let { byId[it] }
                DailyEntry(e, p?.name ?: e.oneOffName ?: "", p?.book, p?.type)
            }
        }

    // ----- parties -----

    /**
     * Adds a party, and its opening balance as an entry when [openingPaise] is above zero.
     * [openingOutstanding] = true means money is owed (to or by the shop); false = paid in advance.
     * [linkTo] links the new party to that party of the other type (same person), when allowed. When
     * the link is refused the party is still added, and [onLinkRefused] gets the reason.
     * Returns the new party's id, or null if the details are not valid.
     */
    suspend fun addParty(
        draft: PartyDraft,
        openingPaise: Long? = null,
        openingOutstanding: Boolean = true,
        openingDate: String = today(),
        linkTo: String? = null,
        onLinkRefused: (reason: String) -> Unit = {}
    ): String? {
        val clean = draft.cleaned() ?: return null
        if (openingPaise != null && RegisterRules.entryError(
                clean.type, RegisterEntryType.OPENING_BALANCE, openingPaise, openingDate, today()
            ) != null
        ) return null
        val id = UUID.randomUUID().toString()
        val refused = db.withTransaction {
            val now = System.currentTimeMillis()
            dao.insertParty(
                PartyEntity(id, clean.name, clean.type, clean.book, clean.phone, clean.note, createdAt = now, updatedAt = now)
            )
            audit("party", id, "ADDED", null, describe(clean), now)
            if (openingPaise != null) {
                val entry = RegisterEntryEntity(
                    id = UUID.randomUUID().toString(), partyId = id, entryDate = openingDate,
                    type = RegisterEntryType.OPENING_BALANCE,
                    signedAmountPaise = RegisterRules.signedAmount(RegisterEntryType.OPENING_BALANCE, openingPaise, openingOutstanding),
                    createdAt = now, updatedAt = now
                )
                dao.insertEntry(entry)
                audit("register_entry", entry.id, "ADDED", null, describe(entry, clean.name), now)
            }
            linkTo?.let { linkInside(id, it, now) }
        }
        if (refused != null) onLinkRefused(refused)
        return id
    }

    /**
     * Saves edited details. Changing the book moves the party with its whole history. The type can
     * only change while the party has nothing but an opening balance and is not linked. Returns false if refused.
     */
    suspend fun updateParty(id: String, draft: PartyDraft): Boolean {
        val clean = draft.cleaned() ?: return false
        return db.withTransaction {
            val current = dao.getParty(id) ?: return@withTransaction false
            if (clean.type != current.type &&
                !RegisterRules.canChangeType(dao.entryTypesFor(id), linked = current.linkedPartyId != null)
            ) {
                return@withTransaction false
            }
            val now = System.currentTimeMillis()
            val updated = current.copy(
                name = clean.name, type = clean.type, book = clean.book,
                phone = clean.phone, note = clean.note, updatedAt = now
            )
            if (updated != current.copy(updatedAt = now)) {
                dao.updateParty(updated)
                audit("party", id, "EDITED", describe(current.toDraft()), describe(clean), now)
            }
            true
        }
    }

    /** True when the party's type may still be changed (only an opening balance, or nothing, recorded; not linked). */
    suspend fun canChangeType(id: String): Boolean =
        RegisterRules.canChangeType(dao.entryTypesFor(id), linked = dao.getParty(id)?.linkedPartyId != null)

    suspend fun setArchived(id: String, archived: Boolean) {
        db.withTransaction {
            val current = dao.getParty(id) ?: return@withTransaction
            if (current.isArchived == archived) return@withTransaction
            val now = System.currentTimeMillis()
            dao.updateParty(current.copy(isArchived = archived, updatedAt = now))
            audit("party", id, if (archived) "ARCHIVED" else "UNARCHIVED", null, current.name, now)
        }
    }

    suspend fun deletePreview(id: String): PartyDeletePreview {
        val party = dao.getParty(id)
        val linked = party?.linkedPartyId?.let { dao.getParty(it) }
        return PartyDeletePreview(
            entries = dao.entryTypesFor(id).size,
            balancePaise = dao.partyBalance(id) + dao.partyWaiting(id),
            linkedName = linked?.name,
            setOffs = dao.setOffPartnersOf(id).size,
            creditBills = dao.creditBillCount(id)
        )
    }

    /**
     * Permanently removes a party and all its entries (the foreign key cascades). A link to the
     * other side is removed, and the other halves of its set-offs are deleted too, so the other
     * side's balance never keeps half a set-off. One audit line records who was deleted and their
     * final balance. The caller saves a safety copy first. Refused (false) while any bill has
     * entries in the account: those bills must be cancelled first, or the party archived.
     */
    suspend fun deleteParty(id: String): Boolean =
        db.withTransaction {
            val party = dao.getParty(id) ?: return@withTransaction false
            if (dao.creditBillCount(id) > 0) return@withTransaction false
            val now = System.currentTimeMillis()
            val balance = dao.partyBalance(id) + dao.partyWaiting(id)
            val entries = dao.entryTypesFor(id).size
            dao.setOffPartnersOf(id).forEach { other ->
                dao.deleteEntry(other.id)
                audit("register_entry", other.id, "DELETED", describe(other, null), "set-off partner of a deleted party", now)
            }
            if (party.linkedPartyId != null) {
                dao.clearLinksTo(id, now)
                audit("party", party.linkedPartyId, "UNLINKED", party.name, "linked party deleted", now)
            }
            audit("party", id, "DELETED", describe(party.toDraft()), "final balance ${formatInr(balance)}, $entries entries", now)
            dao.deleteParty(id)
            true
        }

    // ----- linked parties (owner decision 20) -----

    /** Links a customer and a supplier as the same person. Returns null when done, otherwise the reason. */
    suspend fun linkParties(aId: String, bId: String): String? = db.withTransaction {
        linkInside(aId, bId, System.currentTimeMillis())
    }

    /**
     * Adds the other side for [partyId] (a supplier for a customer, or the other way round) with the
     * same name, book and phone, and links the two. Returns the new party's id.
     */
    suspend fun addLinkedParty(partyId: String): String? {
        val party = dao.getParty(partyId) ?: return null
        if (party.linkedPartyId != null) return null
        val otherType = if (party.type == PartyType.CUSTOMER) PartyType.SUPPLIER else PartyType.CUSTOMER
        return addParty(PartyDraft(party.name, otherType, party.book, party.phone, null), linkTo = partyId)
    }

    /** Removes the link on both sides. Earlier set-offs stay in both histories, still paired. */
    suspend fun unlinkParty(id: String) {
        db.withTransaction {
            val party = dao.getParty(id) ?: return@withTransaction
            val otherId = party.linkedPartyId ?: return@withTransaction
            val now = System.currentTimeMillis()
            dao.updateParty(party.copy(linkedPartyId = null, updatedAt = now))
            dao.getParty(otherId)?.let { dao.updateParty(it.copy(linkedPartyId = null, updatedAt = now)) }
            audit("party", id, "UNLINKED", otherId, null, now)
            audit("party", otherId, "UNLINKED", id, null, now)
        }
    }

    private suspend fun linkInside(aId: String, bId: String, now: Long): String? {
        val a = dao.getParty(aId) ?: return "Party not found"
        val b = dao.getParty(bId) ?: return "Party not found"
        LinkRules.linkError(a.toSummary(0), b.toSummary(0))?.let { return it }
        if (a.linkedPartyId == b.id && b.linkedPartyId == a.id) return null
        dao.updateParty(a.copy(linkedPartyId = b.id, updatedAt = now))
        dao.updateParty(b.copy(linkedPartyId = a.id, updatedAt = now))
        audit("party", a.id, "LINKED", null, "${b.name} (${b.type.name})", now)
        audit("party", b.id, "LINKED", null, "${a.name} (${a.type.name})", now)
        return null
    }

    // ----- set-off: one amount off both linked sides, as a pair of entries -----

    /** Returns the two new entry ids (this side first), or null if not linked or not valid. */
    suspend fun setOff(partyId: String, amountPaise: Long, date: String, note: String?): Pair<String, String>? =
        db.withTransaction {
            val party = dao.getParty(partyId) ?: return@withTransaction null
            val other = party.linkedPartyId?.let { dao.getParty(it) } ?: return@withTransaction null
            if (RegisterRules.basicError(amountPaise, date, today()) != null) return@withTransaction null
            val now = System.currentTimeMillis()
            val idA = UUID.randomUUID().toString()
            val idB = UUID.randomUUID().toString()
            val clean = note?.trim()?.ifEmpty { null }
            val signed = RegisterRules.signedAmount(RegisterEntryType.SET_OFF, amountPaise)
            val a = RegisterEntryEntity(idA, party.id, null, date, RegisterEntryType.SET_OFF, signed, false, clean, now, now, pairedEntryId = idB)
            val b = RegisterEntryEntity(idB, other.id, null, date, RegisterEntryType.SET_OFF, signed, false, clean, now, now, pairedEntryId = idA)
            dao.insertEntry(a)
            dao.insertEntry(b)
            audit("register_entry", idA, "ADDED", null, describe(a, party.name), now)
            audit("register_entry", idB, "ADDED", null, describe(b, other.name), now)
            idA to idB
        }

    /** Changes both halves of a set-off together. Returns both as they were (for Undo), or empty if refused. */
    suspend fun updateSetOff(entryId: String, amountPaise: Long, date: String, note: String?): List<RegisterEntryEntity> =
        db.withTransaction {
            val first = dao.getEntry(entryId) ?: return@withTransaction emptyList()
            if (first.type != RegisterEntryType.SET_OFF) return@withTransaction emptyList()
            if (RegisterRules.basicError(amountPaise, date, today()) != null) return@withTransaction emptyList()
            val pair = listOfNotNull(first, first.pairedEntryId?.let { dao.getEntry(it) })
            val now = System.currentTimeMillis()
            val signed = RegisterRules.signedAmount(RegisterEntryType.SET_OFF, amountPaise)
            pair.forEach { old ->
                val updated = old.copy(entryDate = date, signedAmountPaise = signed, note = note?.trim()?.ifEmpty { null }, updatedAt = now)
                dao.updateEntry(updated)
                audit("register_entry", old.id, "EDITED", describe(old, null), describe(updated, null), now)
            }
            pair
        }

    // ----- entries -----

    /**
     * Returns the new entry's id (so it can be undone), or null if the entry is not valid. It waits
     * on the Daily Panna until it is settled or carried over (an opening balance is in the register at once).
     */
    suspend fun addEntry(draft: EntryDraft): String? = db.withTransaction {
        val clean = draftChecked(draft) ?: return@withTransaction null
        val now = System.currentTimeMillis()
        val entry = RegisterEntryEntity(
            id = UUID.randomUUID().toString(), partyId = clean.partyId, oneOffName = clean.oneOffName,
            entryDate = clean.date, type = clean.type,
            signedAmountPaise = RegisterRules.signedAmount(clean.type, clean.amountPaise, clean.outstanding),
            settledToday = clean.settledToday, note = clean.note, createdAt = now, updatedAt = now,
            carriedOver = CarryOverRules.startsInRegister(clean.type)
        )
        dao.insertEntry(entry)
        audit("register_entry", entry.id, "ADDED", null, describe(entry, partyName(entry)), now)
        entry.id
    }

    /**
     * A payment and the small remainder let go as a discount (scope 7.3), saved together in one
     * transaction. The discount is joined to the payment, so it moves and is deleted with it.
     * Returns the payment's id, or null if either is not valid.
     */
    suspend fun addPaymentWithDiscount(draft: EntryDraft, discountPaise: Long): String? = db.withTransaction {
        if (draft.type != RegisterEntryType.PAYMENT_RECEIVED && draft.type != RegisterEntryType.PAYMENT_MADE) return@withTransaction null
        if (discountPaise <= 0 || draft.partyId == null) return@withTransaction null
        val paymentId = addEntry(draft) ?: return@withTransaction null
        val now = System.currentTimeMillis()
        val discount = RegisterEntryEntity(
            id = UUID.randomUUID().toString(), partyId = draft.partyId, entryDate = draft.date,
            type = RegisterEntryType.DISCOUNT, signedAmountPaise = -discountPaise,
            note = "Let go with the payment", createdAt = now, updatedAt = now, pairedEntryId = paymentId,
            carriedOver = false
        )
        dao.insertEntry(discount)
        audit("register_entry", discount.id, "ADDED", null, describe(discount, partyName(discount)), now)
        paymentId
    }

    /** Changes a discount's amount and note (its date and party follow its payment). Returns it as it was. */
    suspend fun updateDiscount(id: String, amountPaise: Long, note: String?): RegisterEntryEntity? = db.withTransaction {
        val old = dao.getEntry(id) ?: return@withTransaction null
        if (old.type != RegisterEntryType.DISCOUNT || old.billId != null || amountPaise <= 0) return@withTransaction null
        val now = System.currentTimeMillis()
        val updated = old.copy(signedAmountPaise = -amountPaise, note = note?.trim()?.ifEmpty { null }, updatedAt = now)
        if (!settledStaysPaired(listOf(old), listOf(updated))) return@withTransaction null
        dao.updateEntry(updated)
        audit("register_entry", id, "EDITED", describe(old, partyName(old)), describe(updated, partyName(updated)), now)
        old
    }

    /** For a known party (party account): an everyday entry, not settled today. */
    suspend fun addEntry(
        partyId: String,
        type: RegisterEntryType,
        date: String,
        amountPaise: Long,
        note: String?,
        outstanding: Boolean = true
    ): String? = addEntry(EntryDraft(partyId, null, type, date, amountPaise, false, note, outstanding))

    /**
     * Saves an edited entry: party (or one-off name), type, amount, date, "settled today" and note
     * may all change. Set-offs are edited with [updateSetOff]. Entries made by a bill cannot be
     * edited, and neither can goods settled together with a payment in a way that leaves the payment
     * settled for nothing. An entry in the register stays there unless it becomes settled.
     * Returns the entry as it was before (so it can be undone), or null if refused.
     */
    suspend fun updateEntry(id: String, draft: EntryDraft): RegisterEntryEntity? = db.withTransaction {
        val old = dao.getEntry(id) ?: return@withTransaction null
        if (old.type == RegisterEntryType.SET_OFF || old.billId != null) return@withTransaction null
        val clean = draftChecked(draft, alreadySettled = old.settledToday) ?: return@withTransaction null
        val now = System.currentTimeMillis()
        val updated = old.copy(
            partyId = clean.partyId, oneOffName = clean.oneOffName, type = clean.type, entryDate = clean.date,
            signedAmountPaise = RegisterRules.signedAmount(clean.type, clean.amountPaise, clean.outstanding),
            settledToday = clean.settledToday, note = clean.note, updatedAt = now,
            carriedOver = !clean.settledToday && (old.carriedOver || CarryOverRules.startsInRegister(clean.type))
        )
        if (!settledStaysPaired(listOf(old), listOf(updated))) return@withTransaction null
        dao.updateEntry(updated)
        audit("register_entry", id, "EDITED", describe(old, partyName(old)), describe(updated, partyName(updated)), now)
        discountsFollow(updated, now)
        old
    }

    /**
     * A discount let go with a payment follows the payment's date and party, and is settled or
     * carried over with it. If the entry is no longer a payment, the discount stands alone (still counted, no longer joined).
     */
    private suspend fun discountsFollow(payment: RegisterEntryEntity, now: Long) {
        val stillPayment = payment.type == RegisterEntryType.PAYMENT_RECEIVED || payment.type == RegisterEntryType.PAYMENT_MADE
        dao.entriesPairedTo(payment.id).filter { it.type == RegisterEntryType.DISCOUNT }.forEach { d ->
            val moved = if (stillPayment && payment.partyId != null) {
                d.copy(
                    entryDate = payment.entryDate, partyId = payment.partyId,
                    settledToday = payment.settledToday, carriedOver = payment.carriedOver
                )
            } else {
                d.copy(pairedEntryId = null)
            }
            if (moved != d) {
                dao.updateEntry(moved.copy(updatedAt = now))
                audit("register_entry", d.id, "EDITED", describe(d, null), describe(moved, null), now)
            }
        }
    }

    /** Edit keeping the entry's party and its "settled today" mark (when the new type allows it). */
    suspend fun updateEntry(
        id: String,
        type: RegisterEntryType,
        date: String,
        amountPaise: Long,
        note: String?,
        outstanding: Boolean = true
    ): RegisterEntryEntity? {
        val old = dao.getEntry(id) ?: return null
        return updateEntry(
            id, EntryDraft(old.partyId, old.oneOffName, type, date, amountPaise, old.settledToday && type.canSettle, note, outstanding)
        )
    }

    /** Undo of an edit: puts the entry back exactly as it was. */
    suspend fun revertEntry(previous: RegisterEntryEntity) = revertEntries(listOf(previous))

    /** Undo of an edit (both halves for a set-off). */
    suspend fun revertEntries(previous: List<RegisterEntryEntity>) {
        db.withTransaction {
            val now = System.currentTimeMillis()
            previous.forEach { before ->
                val current = dao.getEntry(before.id) ?: return@forEach
                // If it was carried over meanwhile it stays in the register.
                val p = before.copy(carriedOver = before.carriedOver || (current.carriedOver && !before.settledToday))
                dao.updateEntry(p.copy(updatedAt = now))
                audit("register_entry", p.id, "REVERTED", describe(current, null), describe(p, null), now)
                discountsFollow(p, now)
            }
        }
    }

    /**
     * Deletes an entry; for a set-off, both halves; for a payment, the discount let go with it.
     * Returns what was deleted (so it can be restored), or an empty list if nothing was deleted.
     * Entries made by a bill are never deleted here: cancelling the bill removes them. Goods settled
     * together with a payment are refused too, while the payment is still settled for them.
     */
    suspend fun deleteEntry(id: String): List<RegisterEntryEntity> = db.withTransaction {
        val old = dao.getEntry(id) ?: return@withTransaction emptyList()
        // A bill's entries go only when the bill is cancelled.
        if (old.billId != null) return@withTransaction emptyList()
        val partner = if (old.type == RegisterEntryType.SET_OFF) old.pairedEntryId?.let { dao.getEntry(it) } else null
        val discounts = dao.entriesPairedTo(id).filter { it.type == RegisterEntryType.DISCOUNT }
        val all = listOfNotNull(old, partner) + discounts
        if (!settledStaysPaired(all, emptyList())) return@withTransaction emptyList()
        val now = System.currentTimeMillis()
        all.forEach { e ->
            val name = partyName(e)
            dao.deleteEntry(e.id)
            audit("register_entry", e.id, "DELETED", describe(e, name), null, now)
        }
        all
    }

    /**
     * Undo of a delete: puts the exact entries back. Nothing is restored if any of them exists
     * already or any party is gone, so a set-off never comes back as half a pair.
     */
    suspend fun restoreEntries(entries: List<RegisterEntryEntity>) {
        if (entries.isEmpty()) return
        db.withTransaction {
            if (entries.any { dao.getEntry(it.id) != null }) return@withTransaction
            if (entries.any { e -> e.partyId != null && dao.getParty(e.partyId) == null }) return@withTransaction
            val now = System.currentTimeMillis()
            entries.forEach { e ->
                dao.insertEntry(e.copy(updatedAt = now))
                audit("register_entry", e.id, "RESTORED", null, describe(e, null), now)
            }
        }
    }

    // ----- settling on the Daily Panna, and carrying over to the register -----

    /**
     * What settling entry [id] (or, with [settle] false, taking its mark off) would involve: the sum
     * it stands for and the party's entries that can go with it. Null when it is not possible: the
     * entry is gone, already in the register, already so, a one-off name (always settled), or not one
     * that can be settled later ([CarryOverRules.canSettleLater]).
     */
    suspend fun settlePlan(id: String, settle: Boolean): SettlePlan? = db.withTransaction {
        val e = dao.getEntry(id) ?: return@withTransaction null
        val partyId = e.partyId ?: return@withTransaction null
        fun changeable(x: RegisterEntryEntity) = if (settle) x.isWaiting && x.type.canSettle else x.settledToday
        if (!changeable(e)) return@withTransaction null
        suspend fun item(h: RegisterEntryEntity) =
            SettleItem(h.id, h.type, group(h).sumOf { it.signedAmountPaise }, h.entryDate, h.note)
        val head = headOf(e)
        if (settle && !CarryOverRules.canSettleLater(head.type, head.billId != null)) return@withTransaction null
        val others = dao.entriesFor(partyId).filter { it.entryDate == e.entryDate && changeable(it) }
            .map { headOf(it) }.distinctBy { it.id }
            .filter { it.id != head.id && CarryOverRules.isGoods(it.type) != CarryOverRules.isGoods(head.type) }
        SettlePlan(
            item = item(head), name = partyName(head) ?: "", settle = settle,
            partners = others.map { item(it) }, settledNetPaise = dao.settledNet(partyId, e.entryDate)
        )
    }

    /**
     * Marks entries settled (struck off the Daily Panna, never in the register) or takes the mark
     * off, so they wait again. A bill's entries, and a payment with its discount, always change
     * together. All or nothing: returns the ids changed, or an empty list when any of them cannot
     * change or a payment would be settled without goods to cover it. Settling needs a credit sale
     * among them, with at most its payments beside it; [undo] puts back marks that were just taken
     * off, whatever they were on.
     */
    suspend fun setSettled(ids: Collection<String>, settled: Boolean, undo: Boolean = false): List<String> = db.withTransaction {
        val chosen = ids.map { dao.getEntry(it) ?: return@withTransaction emptyList() }
        val heads = chosen.map { headOf(it) }.distinctBy { it.id }
        if (settled && !undo) {
            val (sales, others) = heads.partition { CarryOverRules.canSettleLater(it.type, it.billId != null) }
            if (sales.isEmpty() || others.any { it.type != RegisterEntryType.PAYMENT_RECEIVED }) return@withTransaction emptyList()
        }
        val all = heads.flatMap { group(it) }.distinctBy { it.id }
        val ok = all.all { it.partyId != null && if (settled) it.isWaiting && it.type.canSettle else it.settledToday }
        if (!ok) return@withTransaction emptyList()
        val now = System.currentTimeMillis()
        val changed = all.map { it.copy(settledToday = settled, carriedOver = false, updatedAt = now) }
        if (!settledStaysPaired(all, changed)) return@withTransaction emptyList()
        changed.forEachIndexed { i, e ->
            dao.updateEntry(e)
            val name = partyName(e)
            audit("register_entry", e.id, if (settled) "SETTLED" else "UNSETTLED", describe(all[i], name), describe(e, name), now)
        }
        changed.map { it.id }
    }

    /**
     * Carries waiting entries over to the register, all in one transaction: from then on they count
     * in the party's balance and history. Anything settled, already carried over or gone meanwhile
     * is left out, so pressing twice does nothing more. Returns the ids carried over (for Undo).
     */
    suspend fun carryOver(ids: Collection<String>): List<String> = db.withTransaction {
        val all = ids.mapNotNull { dao.getEntry(it) }.flatMap { group(headOf(it)) }.distinctBy { it.id }
            .filter { it.isWaiting && it.partyId != null }
        moveAll(all, carriedOver = true, action = "CARRIED_OVER")
    }

    /** Undo of a carry over: the entries wait on the Daily Panna again. Returns the ids put back. */
    suspend fun undoCarryOver(ids: Collection<String>): List<String> = db.withTransaction {
        val all = ids.mapNotNull { dao.getEntry(it) }
            .filter { it.carriedOver && !it.settledToday && !CarryOverRules.startsInRegister(it.type) }
        moveAll(all, carriedOver = false, action = "CARRY_OVER_UNDONE")
    }

    private suspend fun moveAll(entries: List<RegisterEntryEntity>, carriedOver: Boolean, action: String): List<String> {
        val now = System.currentTimeMillis()
        entries.forEach { e ->
            val moved = e.copy(carriedOver = carriedOver, updatedAt = now)
            dao.updateEntry(moved)
            val name = partyName(e)
            audit("register_entry", e.id, action, describe(e, name), describe(moved, name), now)
        }
        return entries.map { it.id }
    }

    /** The entry that stands for [e]: the payment for a discount let go with it, the sale for a bill's payment. */
    private suspend fun headOf(e: RegisterEntryEntity): RegisterEntryEntity = when {
        e.billId != null -> dao.entriesForBill(e.billId).firstOrNull { it.type == RegisterEntryType.CREDIT_SALE } ?: e
        e.type == RegisterEntryType.DISCOUNT -> e.pairedEntryId?.let { dao.getEntry(it) } ?: e
        else -> e
    }

    /** [head] with the entries that always go with it. */
    private suspend fun group(head: RegisterEntryEntity): List<RegisterEntryEntity> =
        if (head.billId != null) dao.entriesForBill(head.billId)
        else listOf(head) + dao.entriesPairedTo(head.id).filter { it.type == RegisterEntryType.DISCOUNT }

    /**
     * Whether, once [before] become [after], every party's settled money of a day is still covered by
     * goods settled that day. Only a change that makes it worse is refused.
     */
    private suspend fun settledStaysPaired(before: List<RegisterEntryEntity>, after: List<RegisterEntryEntity>): Boolean {
        val change = HashMap<Pair<String, String>, Long>()
        fun add(e: RegisterEntryEntity, sign: Int) {
            if (e.settledToday && e.partyId != null) change.merge(e.partyId to e.entryDate, sign * e.signedAmountPaise, Long::plus)
        }
        before.forEach { add(it, -1) }
        after.forEach { add(it, 1) }
        return change.all { (key, delta) ->
            delta >= 0 || CarryOverRules.netAllowed(dao.settledNet(key.first, key.second) + delta)
        }
    }

    // ----- helpers -----

    /** The draft with a cleaned name and note, or null if it breaks a rule or its party is missing. */
    private suspend fun draftChecked(d: EntryDraft, alreadySettled: Boolean = false): EntryDraft? {
        val party = d.partyId?.let { dao.getParty(it) ?: return null }
        val oneOff = if (party != null) null else d.oneOffName?.trim()?.replace(Regex("\\s+"), " ")?.ifEmpty { null }
        val error = RegisterRules.draftError(party?.type, oneOff, d.type, d.amountPaise, d.date, today(), d.settledToday, alreadySettled)
        if (error != null) return null
        return d.copy(oneOffName = oneOff, note = d.note?.trim()?.ifEmpty { null })
    }

    private suspend fun partyName(e: RegisterEntryEntity): String? = e.partyId?.let { dao.getParty(it)?.name } ?: e.oneOffName

    private fun PartyDraft.cleaned(): PartyDraft? {
        val n = name.trim().replace(Regex("\\s+"), " ")
        if (n.isEmpty()) return null
        return copy(name = n, phone = phone?.trim()?.ifEmpty { null }, note = note?.trim()?.ifEmpty { null })
    }

    private fun PartyEntity.toDraft() = PartyDraft(name, type, book, phone, note)

    private fun PartyEntity.toSummary(balance: Long, waiting: Long = 0L) =
        PartySummary(id, name, type, book, phone, note, isArchived, balance, linkedPartyId, waiting)

    private fun describe(d: PartyDraft): String =
        "${d.name} ${d.type.name} ${d.book.name}" + (d.phone?.let { " phone=$it" } ?: "") + (d.note?.let { " note=$it" } ?: "")

    private fun describe(e: RegisterEntryEntity, partyName: String?): String =
        "${e.type.name} ${e.entryDate} ${formatInr(e.signedAmountPaise)}" +
            (if (e.settledToday) " settled-today" else if (e.isWaiting) " waiting" else "") +
            (e.note?.let { " note=$it" } ?: "") +
            " party=${partyName ?: e.oneOffName ?: e.partyId}" +
            (e.pairedEntryId?.let { " pair=$it" } ?: "") +
            (e.billId?.let { " bill=$it" } ?: "")

    private suspend fun audit(type: String, id: String, action: String, before: String?, after: String?, now: Long) {
        db.auditDao().insert(
            AuditLogEntity(entityType = type, entityId = id, action = action, beforeValue = before, afterValue = after, changedAt = now)
        )
    }
}
