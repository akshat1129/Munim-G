package com.akshat.staffregister.data.repository

import androidx.room.withTransaction
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.core.formatInr
import com.akshat.staffregister.data.local.AuditLogEntity
import com.akshat.staffregister.data.local.BillEntity
import com.akshat.staffregister.data.local.BillLineEntity
import com.akshat.staffregister.data.local.BillRow
import com.akshat.staffregister.data.local.PartyEntity
import com.akshat.staffregister.data.local.RegisterEntryEntity
import com.akshat.staffregister.data.local.StaffDatabase
import com.akshat.staffregister.domain.BillCustomer
import com.akshat.staffregister.domain.BillEditRules
import com.akshat.staffregister.domain.EditBlock
import com.akshat.staffregister.domain.BillDoc
import com.akshat.staffregister.domain.BillLabels
import com.akshat.staffregister.domain.BillMath
import com.akshat.staffregister.domain.BillPayment
import com.akshat.staffregister.domain.BillTotals
import com.akshat.staffregister.domain.Cart
import com.akshat.staffregister.domain.CartLine
import com.akshat.staffregister.domain.RegisterRules
import com.akshat.staffregister.domain.model.BillStatus
import com.akshat.staffregister.domain.model.PartyType
import com.akshat.staffregister.domain.model.PaymentMode
import com.akshat.staffregister.domain.model.RegisterEntryType
import kotlinx.coroutines.flow.Flow
import java.util.UUID
import com.akshat.staffregister.domain.CarryOverRules

/** A generated bill: its number and id, to show "Bill #12 saved" and open it. */
data class SavedBill(val id: String, val number: Int)

/** What happened to an edit (scope 9.5). Nothing is saved unless the result is [Saved]. */
sealed interface EditResult {
    data class Saved(val bill: SavedBill) : EditResult
    /** Missing, cancelled, or older than the edit window. */
    data object NotEditable : EditResult
    /** The cart or the payment cannot make a bill (the same checks as Generate bill). */
    data object Invalid : EditResult
    /** Credit needs a saved customer, and the one chosen has been deleted, archived or is a supplier. */
    data object CustomerGone : EditResult
    /** Something has been paid towards the bill and the edit would undercut it. */
    data class Blocked(val block: EditBlock, val customerName: String) : EditResult
}

fun BillLineEntity.toCartLine() = CartLine(itemId, itemName, pricingUnit, packLabel, ratePaise, quantityMilli, amountPaise)

/** A saved bill as it is shown, saved as an image and printed. */
fun BillEntity.toDoc(lines: List<BillLineEntity>) = BillDoc(
    number = billNumber,
    date = billDate,
    time = Dates.timeOfDay(createdAt),
    customerName = customerName,
    lines = lines.map { it.toCartLine() },
    totals = BillTotals(subtotalPaise, discountPaise, roundOffPaise, totalPaise),
    paidMode = paidMode,
    paidPaise = paidPaise,
    cancelled = status == BillStatus.CANCELLED,
    creditPaise = creditPaise,
    edited = editedAt?.let(BillEditRules::editedLabel)
)

/** A saved bill back in cart form, to edit it (scope 9.5). The customer is the saved party if still linked. */
fun BillEntity.toCart(lines: List<BillLineEntity>) = Cart(
    customer = when {
        partyId != null -> BillCustomer.Party(partyId, customerName ?: "")
        customerName != null -> BillCustomer.OneOff(customerName)
        else -> BillCustomer.WalkIn
    },
    lines = lines.map { it.toCartLine() },
    discountPaise = discountPaise
)

/** How a saved bill was settled, as a [BillPayment] (to start the payment step of an edit from it). */
fun BillEntity.payment(): BillPayment = when {
    creditPaise <= 0 -> BillPayment.Full(paidMode ?: PaymentMode.CASH)
    paidPaise > 0 && paidMode != null -> BillPayment.PartPaid(paidPaise, paidMode)
    else -> BillPayment.Credit
}

/**
 * Bills (scope Section 9). A bill is made from the cart; from Phase B5 a bill from the last 7 days can
 * be edited in place (scope 9.5), and any bill can be cancelled and kept. Each change is one
 * transaction with an audit line (entity type "bill").
 */
class BillRepository(private val db: StaffDatabase) {
    private val dao get() = db.billDao()

    fun observeBillsOn(date: String): Flow<List<BillRow>> = dao.observeBillsOn(date)

    fun observeAllBills(): Flow<List<BillRow>> = dao.observeAllBills()

    fun observeBill(id: String): Flow<BillEntity?> = dao.observeBill(id)

    fun observeLines(billId: String): Flow<List<BillLineEntity>> = dao.observeLines(billId)

    suspend fun getBill(id: String): BillEntity? = dao.getBill(id)

    suspend fun lines(billId: String): List<BillLineEntity> = dao.lines(billId)

    suspend fun setImagePath(id: String, path: String?) = dao.setImagePath(id, path)

    /** Paid in full by [mode] (Cash or UPI). */
    suspend fun generate(cart: Cart, mode: PaymentMode, billDate: String, now: Long = System.currentTimeMillis()): SavedBill? =
        generate(cart, BillPayment.Full(mode), billDate, now)

    /**
     * Saves the cart as the next bill, dated [billDate] and settled by [payment]. A Credit or Part
     * paid bill also writes, in the same transaction, a Credit sale for the total in the customer's
     * register and, when part paid, a Payment received for the part paid (scope 11). Both carry the
     * bill's id and the note "Bill #N", so a credit bill never exists without its entries.
     *
     * Returns null when the cart cannot be billed ([BillMath.cartError]), the payment does not fit
     * ([BillMath.paymentError]), or the saved customer has been deleted, archived or is a supplier.
     */
    suspend fun generate(cart: Cart, payment: BillPayment, billDate: String, now: Long = System.currentTimeMillis()): SavedBill? {
        if (BillMath.cartError(cart) != null) return null
        val totals = BillMath.totals(cart.lines, cart.discountPaise)
        if (BillMath.paymentError(cart.customer, payment, totals.totalPaise) != null) return null
        val (paidPaise, creditPaise) = BillMath.split(payment, totals.totalPaise)
        val paidMode = when (payment) {
            is BillPayment.Full -> payment.mode
            is BillPayment.PartPaid -> payment.mode
            BillPayment.Credit -> null
        }
        val id = UUID.randomUUID().toString()
        return db.withTransaction {
            val customer = cart.customer
            var party: PartyEntity? = null
            var name = BillLabels.customerName(customer)
            if (customer is BillCustomer.Party) {
                party = db.registerDao().getParty(customer.partyId) ?: return@withTransaction null
                name = party.name
            }
            val creditParty = party
            if (creditPaise > 0 && (creditParty == null || creditParty.isArchived || creditParty.type != PartyType.CUSTOMER)) {
                return@withTransaction null
            }
            val number = (dao.maxBillNumber() ?: 0) + 1
            val bill = BillEntity(
                id = id, billNumber = number, billDate = billDate, createdAt = now, updatedAt = now,
                partyId = party?.id, customerName = name?.trim()?.replace(Regex("""\s+"""), " "),
                subtotalPaise = totals.subtotalPaise, discountPaise = totals.discountPaise,
                roundOffPaise = totals.roundOffPaise, totalPaise = totals.totalPaise,
                paidPaise = paidPaise, paidMode = paidMode,
                creditPaise = creditPaise, creditBook = if (creditPaise > 0) party?.book else null
            )
            dao.insertBill(bill)
            // An item deleted while the cart waited keeps its copy on the line, without the link.
            dao.insertLines(lineEntities(id, cart.lines))
            audit(id, "GENERATED", null, describe(bill, cart.lines.size), now)
            if (creditPaise > 0 && creditParty != null) {
                val note = BillLabels.registerNote(number)
                fun entry(type: RegisterEntryType, amount: Long, at: Long) = RegisterEntryEntity(
                    id = UUID.randomUUID().toString(), partyId = creditParty.id, entryDate = billDate, type = type,
                    signedAmountPaise = RegisterRules.signedAmount(type, amount), note = note,
                    createdAt = at, updatedAt = at, billId = id,
                    carriedOver = false // it waits on the Daily Panna, like any other entry
                )
                // The sale first, then the payment, so the account reads in that order.
                val entries = listOfNotNull(
                    entry(RegisterEntryType.CREDIT_SALE, totals.totalPaise, now),
                    if (paidPaise > 0) entry(RegisterEntryType.PAYMENT_RECEIVED, paidPaise, now + 1) else null
                )
                entries.forEach { e ->
                    db.registerDao().insertEntry(e)
                    db.auditDao().insert(
                        AuditLogEntity(
                            entityType = "register_entry", entityId = e.id, action = "ADDED", beforeValue = null,
                            afterValue = describeEntry(e, creditParty.name), changedAt = now
                        )
                    )
                }
            }
            SavedBill(id, number)
        }
    }

    /**
     * Edits a bill in place (decision 21, scope 9.5): the lines, totals, customer and payment are
     * replaced and editedAt is stamped, keeping the number, date and first time. The bill's register
     * entries follow its new payment as if it had been made that way: kept entries are updated, missing
     * ones added, unwanted ones removed. Once something has been paid towards a credit bill, an edit
     * that would undercut it is refused ([BillEditRules.check]). All in one transaction, with audit lines.
     */
    suspend fun edit(
        billId: String,
        cart: Cart,
        payment: BillPayment,
        today: String,
        now: Long = System.currentTimeMillis()
    ): EditResult {
        if (BillMath.cartError(cart) != null) return EditResult.Invalid
        val totals = BillMath.totals(cart.lines, cart.discountPaise)
        if (BillMath.paymentError(cart.customer, payment, totals.totalPaise) != null) return EditResult.Invalid
        val (paidPaise, creditPaise) = BillMath.split(payment, totals.totalPaise)
        val paidMode = when (payment) {
            is BillPayment.Full -> payment.mode
            is BillPayment.PartPaid -> payment.mode
            BillPayment.Credit -> null
        }
        return db.withTransaction {
            val old = dao.getBill(billId) ?: return@withTransaction EditResult.NotEditable
            if (!BillEditRules.canEdit(old.status, old.billDate, today)) return@withTransaction EditResult.NotEditable
            val register = db.registerDao()

            val customer = cart.customer
            var party: PartyEntity? = null
            var name = BillLabels.customerName(customer)
            if (customer is BillCustomer.Party) {
                party = register.getParty(customer.partyId) ?: return@withTransaction EditResult.CustomerGone
                name = party.name
            }
            val creditParty = party
            // An archived customer keeps a credit bill it already has, but takes no new one.
            val keepsArchived = creditParty != null && creditParty.id == old.partyId && old.creditPaise > 0
            if (creditPaise > 0 && (creditParty == null || creditParty.type != PartyType.CUSTOMER ||
                    (creditParty.isArchived && !keepsArchived))
            ) {
                return@withTransaction EditResult.CustomerGone
            }

            val existing = register.entriesForBill(billId)
            val oldSale = existing.firstOrNull { it.type == RegisterEntryType.CREDIT_SALE }
            val oldPayment = existing.firstOrNull { it.type == RegisterEntryType.PAYMENT_RECEIVED }
            val salePartyId = oldSale?.partyId
            if (oldSale != null && salePartyId != null) {
                val lines = register.entriesFor(salePartyId).map { it.toClearingLine() }
                val paid = BillEditRules.paidTowards(lines, oldSale.id, oldPayment?.id)
                val newPartyId = if (creditPaise > 0) creditParty?.id else null
                BillEditRules.check(paid, salePartyId, newPartyId, creditPaise)?.let { block ->
                    val who = register.getParty(salePartyId)?.name ?: old.customerName ?: "The customer"
                    return@withTransaction EditResult.Blocked(block, who)
                }
                if (oldSale.settledToday) {
                    BillEditRules.settledBlock(
                        sameCustomer = creditParty?.id == salePartyId,
                        sameAmounts = totals.totalPaise == old.totalPaise && paidPaise == old.paidPaise,
                        onCredit = creditPaise > 0
                    )?.let { return@withTransaction EditResult.Blocked(it, old.customerName ?: "The customer") }
                }
            }

            val oldLines = dao.lines(billId)
            // Never before the bill itself, even if the phone's clock was set back meanwhile.
            val editedAt = maxOf(now, old.createdAt)
            val bill = old.copy(
                updatedAt = editedAt, editedAt = editedAt,
                partyId = party?.id, customerName = name?.trim()?.replace(Regex("""\s+"""), " "),
                subtotalPaise = totals.subtotalPaise, discountPaise = totals.discountPaise,
                roundOffPaise = totals.roundOffPaise, totalPaise = totals.totalPaise,
                paidPaise = paidPaise, paidMode = paidMode,
                creditPaise = creditPaise, creditBook = if (creditPaise > 0) party?.book else null
            )
            dao.updateBill(bill)
            dao.deleteLines(billId)
            val newLines = lineEntities(billId, cart.lines)
            dao.insertLines(newLines)
            audit(billId, "EDITED", describeFull(old, oldLines), describeFull(bill, newLines), now)

            // The register entries, as a bill made this way would have them (scope 11).
            val note = BillLabels.registerNote(old.billNumber)
            val partyName = creditParty?.name
            suspend fun sync(current: RegisterEntryEntity?, type: RegisterEntryType, amount: Long, at: Long) {
                val target = if (creditPaise > 0 && amount > 0) creditParty else null
                when {
                    target == null && current != null -> {
                        register.deleteEntry(current.id)
                        db.auditDao().insert(
                            AuditLogEntity(
                                entityType = "register_entry", entityId = current.id, action = "DELETED",
                                beforeValue = describeEntry(current, old.customerName),
                                afterValue = "Bill #${old.billNumber} edited", changedAt = now
                            )
                        )
                    }
                    target != null && current == null -> {
                        val e = RegisterEntryEntity(
                            id = UUID.randomUUID().toString(), partyId = target.id, entryDate = old.billDate, type = type,
                            signedAmountPaise = RegisterRules.signedAmount(type, amount), note = note,
                            createdAt = at, updatedAt = at, billId = billId,
                            // Where the bill's sale already is; a bill newly on credit waits on the Daily Panna.
                            carriedOver = oldSale?.carriedOver ?: false
                        )
                        register.insertEntry(e)
                        db.auditDao().insert(
                            AuditLogEntity(
                                entityType = "register_entry", entityId = e.id, action = "ADDED", beforeValue = null,
                                afterValue = describeEntry(e, partyName), changedAt = now
                            )
                        )
                    }
                    target != null && current != null -> {
                        val e = current.copy(
                            partyId = target.id, signedAmountPaise = RegisterRules.signedAmount(type, amount),
                            note = note, updatedAt = now
                        )
                        if (e.copy(updatedAt = current.updatedAt) != current) {
                            register.updateEntry(e)
                            db.auditDao().insert(
                                AuditLogEntity(
                                    entityType = "register_entry", entityId = e.id, action = "EDITED",
                                    beforeValue = describeEntry(current, old.customerName),
                                    afterValue = describeEntry(e, partyName), changedAt = now
                                )
                            )
                        }
                    }
                }
            }
            // The sale first, then the payment, so a new pair reads in that order.
            sync(oldSale, RegisterEntryType.CREDIT_SALE, totals.totalPaise, now)
            sync(oldPayment, RegisterEntryType.PAYMENT_RECEIVED, paidPaise, now + 1)
            oldSale?.let { releaseUncoveredPayments(it, now) }
            EditResult.Saved(SavedBill(billId, old.billNumber))
        }
    }

    /**
     * Cancels a bill. It stays in the history, struck through. A credit bill's register entries are
     * removed with it, so the customer's balance is as it was before the bill. False if the bill is
     * missing or already cancelled.
     */
    suspend fun cancel(id: String, now: Long = System.currentTimeMillis()): Boolean = db.withTransaction {
        val bill = dao.getBill(id) ?: return@withTransaction false
        if (bill.status == BillStatus.CANCELLED) return@withTransaction false
        dao.updateBill(bill.copy(status = BillStatus.CANCELLED, updatedAt = now))
        audit(id, "CANCELLED", describe(bill, dao.lines(id).size), null, now)
        val register = db.registerDao()
        val entries = register.entriesForBill(id)
        entries.forEach { e ->
            register.deleteEntry(e.id)
            db.auditDao().insert(
                AuditLogEntity(
                    entityType = "register_entry", entityId = e.id, action = "DELETED",
                    beforeValue = describeEntry(e, bill.customerName), afterValue = "Bill #${bill.billNumber} cancelled",
                    changedAt = now
                )
            )
        }
        entries.firstOrNull { it.type == RegisterEntryType.CREDIT_SALE }?.let { releaseUncoveredPayments(it, now) }
        true
    }

    /**
     * After a settled bill's [sale] is removed, payments that had been settled for it wait on the
     * Daily Panna again, so that money is never lost from the customer's account.
     */
    private suspend fun releaseUncoveredPayments(sale: RegisterEntryEntity, now: Long) {
        val partyId = sale.partyId ?: return
        if (!sale.settledToday) return
        val register = db.registerDao()
        val settled = register.entriesFor(partyId).filter { it.entryDate == sale.entryDate && it.settledToday }
        settled.filter { it.type == RegisterEntryType.PAYMENT_RECEIVED && it.billId == null }.asReversed().forEach { payment ->
            if (CarryOverRules.netAllowed(register.settledNet(partyId, sale.entryDate))) return
            (listOf(payment) + settled.filter { it.pairedEntryId == payment.id }).forEach { e ->
                register.updateEntry(e.copy(settledToday = false, carriedOver = false, updatedAt = now))
                db.auditDao().insert(
                    AuditLogEntity(
                        entityType = "register_entry", entityId = e.id, action = "UNSETTLED",
                        beforeValue = describeEntry(e, null), afterValue = "the bill it paid for was removed", changedAt = now
                    )
                )
            }
        }
    }

    /** The cart's lines as rows of bill [billId]. An item deleted meanwhile keeps its copy, without the link. */
    private suspend fun lineEntities(billId: String, lines: List<CartLine>): List<BillLineEntity> {
        val catalogue = db.catalogueDao()
        val liveItems = lines.mapNotNull { it.itemId }.distinct().filter { catalogue.getItem(it) != null }.toSet()
        return lines.mapIndexed { i, l ->
            BillLineEntity(
                id = UUID.randomUUID().toString(), billId = billId, lineNo = i + 1,
                itemId = l.itemId?.takeIf { it in liveItems },
                itemName = l.itemName, pricingUnit = l.pricingUnit, packLabel = l.packLabel,
                quantityMilli = l.quantityMilli, ratePaise = l.ratePaise, amountPaise = l.amountPaise
            )
        }
    }

    /** The whole bill for the audit log of an edit: the summary, then each line. */
    private fun describeFull(b: BillEntity, lines: List<BillLineEntity>): String =
        describe(b, lines.size) + (if (b.discountPaise > 0) " discount ${formatInr(b.discountPaise)}" else "") +
            lines.joinToString("") { l ->
                " | ${l.itemName} " + BillLabels.lineDetail(l.toCartLine()) + " = " + formatInr(l.amountPaise)
            }

    private fun describe(b: BillEntity, lineCount: Int): String =
        "Bill #${b.billNumber} ${b.billDate} ${b.customerName ?: "Walk-in"} $lineCount lines " +
            "total ${formatInr(b.totalPaise)}" +
            (b.paidMode?.let { " " + BillLabels.paymentLabel(it) + " " + formatInr(b.paidPaise) } ?: "") +
            (if (b.creditPaise > 0) " credit ${formatInr(b.creditPaise)} ${b.creditBook?.name ?: ""}".trimEnd() else "")

    /** Written like the register's own audit lines. */
    private fun describeEntry(e: RegisterEntryEntity, partyName: String?): String =
        "${e.type.name} ${e.entryDate} ${formatInr(e.signedAmountPaise)}" +
            (e.note?.let { " note=$it" } ?: "") + " party=${partyName ?: e.partyId} bill=${e.billId}"

    private suspend fun audit(id: String, action: String, before: String?, after: String?, now: Long) {
        db.auditDao().insert(
            AuditLogEntity(entityType = "bill", entityId = id, action = action, beforeValue = before, afterValue = after, changedAt = now)
        )
    }
}
