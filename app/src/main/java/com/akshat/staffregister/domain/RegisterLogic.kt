package com.akshat.staffregister.domain

import com.akshat.staffregister.domain.model.PartyType
import com.akshat.staffregister.domain.model.RegisterBook
import com.akshat.staffregister.domain.model.RegisterEntryType
import kotlin.math.abs

/** What a party's balance means to the owner. */
enum class PartyBalanceMeaning { TO_RECEIVE, TO_PAY, ADVANCE, SETTLED }

/** Minimal view of a register entry used by the pure balance logic. Date is YYYY-MM-DD. */
data class RegisterLine(
    val date: String,
    val type: RegisterEntryType,
    val signedAmountPaise: Long,
    val settledToday: Boolean = false,
    /** Whose entry it is: goods and money settled together are counted once. Null for a one-off name. */
    val partyId: String? = null,
    val paidAtCheckout: Long = 0
)

/** One row of the Register or Local list. */
data class PartySummary(
    val id: String,
    val name: String,
    val type: PartyType,
    val book: RegisterBook,
    val phone: String?,
    val note: String?,
    val isArchived: Boolean,
    val balancePaise: Long,
    /** The same person's party of the other type, if linked (owner decision 20). */
    val linkedPartyId: String? = null,
    /** What entries waiting on the Daily Panna will add to the balance once carried over. */
    val waitingPaise: Long = 0L
) {
    /** The balance with the waiting entries counted: what the register will say after carrying over. */
    val expectedPaise: Long get() = balancePaise + waitingPaise
}

/** Shop-wide totals shown above a party list. */
data class RegisterTotals(val toReceivePaise: Long, val toPayPaise: Long)

enum class PartyFilter { ALL, CUSTOMERS, SUPPLIERS }
enum class PartySort { NAME, BALANCE }

/**
 * Balances in the register. Positive means money is outstanding (the customer owes the shop, or
 * the shop owes the supplier); negative means the party paid in advance. Only entries carried over
 * from the Daily Panna count; settled ones never do. Always derived, never stored.
 */
object RegisterBalances {

    fun balance(lines: List<RegisterLine>): Long = lines.filter { !it.settledToday }.sumOf { it.signedAmountPaise }

    fun meaning(type: PartyType, balancePaise: Long): PartyBalanceMeaning = when {
        balancePaise == 0L -> PartyBalanceMeaning.SETTLED
        balancePaise < 0L -> PartyBalanceMeaning.ADVANCE
        type == PartyType.CUSTOMER -> PartyBalanceMeaning.TO_RECEIVE
        else -> PartyBalanceMeaning.TO_PAY
    }

    /** Balance after each line; lines must already be in date order. Settled-today lines leave it unchanged. */
    fun runningBalances(lines: List<RegisterLine>): List<Long> {
        var running = 0L
        return lines.map { if (!it.settledToday) running += it.signedAmountPaise; running }
    }

    /**
     * To receive = what customers owe the shop; To pay = what the shop owes suppliers. Advances are
     * not counted in either, so the totals are the real money still to come in or go out.
     */
    fun totals(rows: List<PartySummary>): RegisterTotals = RegisterTotals(
        toReceivePaise = rows.filter { it.type == PartyType.CUSTOMER && it.balancePaise > 0 }.sumOf { it.balancePaise },
        toPayPaise = rows.filter { it.type == PartyType.SUPPLIER && it.balancePaise > 0 }.sumOf { it.balancePaise }
    )

    /**
     * The balance after a payment or sale of [amountPaise] of [type] (sign from the type).
     * Used to warn, never to block: "the party will have an advance of ₹X".
     */
    fun projected(currentPaise: Long, type: RegisterEntryType, amountPaise: Long): Long =
        currentPaise + type.sign * amountPaise
}

/** Search, filter and sort for the Register and Local lists. */
object PartyListLogic {

    fun apply(rows: List<PartySummary>, query: String, filter: PartyFilter, sort: PartySort): List<PartySummary> {
        val q = query.trim()
        val digits = q.filter { it.isDigit() }
        val filtered = rows.filter { row ->
            val typeOk = when (filter) {
                PartyFilter.ALL -> true
                PartyFilter.CUSTOMERS -> row.type == PartyType.CUSTOMER
                PartyFilter.SUPPLIERS -> row.type == PartyType.SUPPLIER
            }
            typeOk && (q.isEmpty() || matches(row, q, digits))
        }
        val byName = compareBy<PartySummary, String>(String.CASE_INSENSITIVE_ORDER) { it.name }.thenBy { it.id }
        return when (sort) {
            PartySort.NAME -> filtered.sortedWith(byName)
            // Largest amount outstanding first; advances and settled parties at the end.
            PartySort.BALANCE -> filtered.sortedWith(compareByDescending<PartySummary> { it.balancePaise }.then(byName))
        }
    }

    /** What the Customers and suppliers screen shows (Phase S3): everyone in use, one type, or the archived. */
    enum class Show { ALL, CUSTOMERS, SUPPLIERS, ARCHIVED }

    /** Both books together, by name. Archived parties appear only under [Show.ARCHIVED]. */
    fun manage(rows: List<PartySummary>, query: String, show: Show): List<PartySummary> = when (show) {
        Show.ARCHIVED -> apply(rows.filter { it.isArchived }, query, PartyFilter.ALL, PartySort.NAME)
        else -> apply(
            rows.filter { !it.isArchived }, query,
            when (show) {
                Show.CUSTOMERS -> PartyFilter.CUSTOMERS
                Show.SUPPLIERS -> PartyFilter.SUPPLIERS
                else -> PartyFilter.ALL
            },
            PartySort.NAME
        )
    }

    private fun matches(row: PartySummary, q: String, digits: String): Boolean =
        row.name.contains(q, ignoreCase = true) ||
            (row.note?.contains(q, ignoreCase = true) == true) ||
            (digits.length >= 3 && row.phone?.filter { it.isDigit() }?.contains(digits) == true)
}

/** Rules for parties and their entries. Pure, so they are unit tested. */
object RegisterRules {

    /** The two everyday entry types offered for a party: goods on credit, and money for them. */
    fun entryTypesFor(type: PartyType): List<RegisterEntryType> = when (type) {
        PartyType.CUSTOMER -> listOf(RegisterEntryType.CREDIT_SALE, RegisterEntryType.PAYMENT_RECEIVED)
        PartyType.SUPPLIER -> listOf(RegisterEntryType.PURCHASE_ON_CREDIT, RegisterEntryType.PAYMENT_MADE)
    }

    /** Whether an entry of [entryType] may be recorded for a party of [partyType]. */
    fun allowed(partyType: PartyType, entryType: RegisterEntryType): Boolean =
        entryType == RegisterEntryType.OPENING_BALANCE || entryType == RegisterEntryType.DISCOUNT ||
            entryType in entryTypesFor(partyType)

    /**
     * The stored, signed amount. The owner always types a positive amount. For an opening balance
     * [outstanding] says which way it goes: true = money is owed (to or by the shop), false = the
     * party has paid in advance. Fixed-sign types ignore it.
     */
    fun signedAmount(type: RegisterEntryType, amountPaise: Long, outstanding: Boolean = true): Long = when (type.sign) {
        0 -> if (outstanding) amountPaise else -amountPaise
        else -> type.sign * amountPaise
    }

    /**
     * Checks one entry as the daily page form makes it: a saved party ([partyType] set) or a
     * one-off name ([partyType] null). Null when fine, otherwise a message for the owner.
     * Set-offs are never made here; they come in pairs from a linked party's account.
     */
    fun draftError(
        partyType: PartyType?,
        oneOffName: String?,
        entryType: RegisterEntryType,
        amountPaise: Long,
        date: String,
        today: String,
        settledToday: Boolean,
        /** Editing an entry that already carries the settled mark: a payment may keep it. */
        alreadySettled: Boolean = false
    ): String? = when {
        entryType == RegisterEntryType.SET_OFF -> "A set-off is made from a linked party's account"
        partyType == null && oneOffName.isNullOrBlank() -> "Choose a party, or type a name for a deal settled today"
        partyType == null && !(settledToday && entryType.canBeSettledToday) ->
            "A name that is not saved can only be used for a sale or purchase settled today"
        settledToday && !entryType.canBeSettledToday && !(alreadySettled && entryType.canSettle) -> "Only a sale or purchase can be settled today"
        partyType != null -> entryError(partyType, entryType, amountPaise, date, today)
        else -> basicError(amountPaise, date, today)
    }

    /** Null when the entry is fine, otherwise a message for the owner. */
    fun entryError(
        partyType: PartyType,
        entryType: RegisterEntryType,
        amountPaise: Long,
        date: String,
        today: String
    ): String? = basicError(amountPaise, date, today)
        ?: if (!allowed(partyType, entryType)) "This kind of entry does not fit this party" else null

    /** Amount above zero and a valid date that is not in the future. */
    fun basicError(amountPaise: Long, date: String, today: String): String? = when {
        amountPaise <= 0 -> "Enter an amount above 0"
        !DATE.matches(date) -> "Choose a valid date"
        date > today -> "Future dates are not allowed"
        else -> null
    }

    /** "Goods" (sale / purchase on credit) or "money" (payment): the form remembers the last one. */
    fun typeFor(partyType: PartyType, money: Boolean): RegisterEntryType = entryTypesFor(partyType)[if (money) 1 else 0]

    /** For a one-off name (no saved party) only goods settled the same day are possible. */
    val oneOffTypes: List<RegisterEntryType> = listOf(RegisterEntryType.CREDIT_SALE, RegisterEntryType.PURCHASE_ON_CREDIT)

    /**
     * A party's type decides its entry types, so it can only change while the party has nothing
     * but an opening balance (whose meaning, "money is outstanding", fits either type). A linked
     * party keeps its type, because a link is always one customer and one supplier.
     */
    fun canChangeType(entryTypes: List<RegisterEntryType>, linked: Boolean = false): Boolean =
        !linked && entryTypes.all { it == RegisterEntryType.OPENING_BALANCE }

    /** Lower case with spaces and punctuation removed, so "Sharma  Stores." and "sharma stores" match. */
    fun normalizeName(name: String): String = name.lowercase().filter { it.isLetterOrDigit() }

    /** Other parties with the same name (a warning, never a block). */
    fun sameName(name: String, parties: List<PartySummary>, excludeId: String? = null): List<PartySummary> {
        val key = normalizeName(name)
        if (key.isEmpty()) return emptyList()
        return parties.filter { it.id != excludeId && normalizeName(it.name) == key }
    }

    /** A settled party is deleted after one confirmation; any balance needs a second, explicit one. */
    fun deleteConfirmations(balancePaise: Long): Int = if (balancePaise == 0L) 1 else 2

    private val DATE = Regex("""\d{4}-\d{2}-\d{2}""")
}

/** Money in and Money out for one day of the daily page (scope 5.4). */
data class DailyTotals(val moneyInPaise: Long, val moneyOutPaise: Long)

object DailyPageLogic {
    /**
     * Money in = payments received + sales settled the same day. Money out = payments made +
     * purchases settled the same day. Unsettled sales and purchases move no cash, and neither do
     * discounts, opening balances or set-offs, so none of those count.
     *
     * Goods and the payment for them can both be settled: that is one sum of money, so for each
     * party the settled goods (less any discount) count once, never the goods and the payment.
     */
    fun totals(lines: List<RegisterLine>): DailyTotals {
        val (settled, open) = lines.partition { it.settledToday }
        fun cash(goods: RegisterEntryType, money: RegisterEntryType): Long {
            val unsettled = open.filter { it.type == money }.sumOf { abs(it.signedAmountPaise) }
            return unsettled + settled.groupBy { it.partyId }.values.sumOf { own ->
                fun sum(t: RegisterEntryType) = own.filter { it.type == t }.sumOf { abs(it.signedAmountPaise) }
                if (sum(goods) == 0L) sum(money) else maxOf(sum(goods) - sum(RegisterEntryType.DISCOUNT), sum(money))
            }
        }
        return DailyTotals(
            // Settlement covers only the remainder, so the upfront payment always counts once.
            moneyInPaise = lines.sumOf { it.paidAtCheckout } +
                cash(RegisterEntryType.CREDIT_SALE, RegisterEntryType.PAYMENT_RECEIVED),
            moneyOutPaise = cash(RegisterEntryType.PURCHASE_ON_CREDIT, RegisterEntryType.PAYMENT_MADE)
        )
    }
}

/** The party search in the entry form. */
object PartyPickerLogic {
    /**
     * With no query: the recently used parties, most recent first. With a query: parties whose
     * name, note or phone matches, names starting with the query first, recently used next.
     * Archived parties are never offered.
     */
    fun suggestions(parties: List<PartySummary>, recentIds: List<String>, query: String, limit: Int = 8): List<PartySummary> {
        val active = parties.filter { !it.isArchived }
        val rank = recentIds.withIndex().associate { it.value to it.index }
        val q = query.trim()
        if (q.isEmpty()) return recentIds.mapNotNull { id -> active.firstOrNull { it.id == id } }.take(limit)
        val matches = PartyListLogic.apply(active, q, PartyFilter.ALL, PartySort.NAME)
        return matches.sortedWith(
            compareBy<PartySummary> { if (it.name.startsWith(q, ignoreCase = true)) 0 else 1 }
                .thenBy { rank[it.id] ?: Int.MAX_VALUE }
        ).take(limit)
    }
}

/** A person who is both customer and supplier: two parties, linked (scope 5.6). */
object LinkRules {
    /** Null when the two may be linked, otherwise the reason. */
    fun linkError(a: PartySummary, b: PartySummary): String? = when {
        a.id == b.id -> "A party cannot be linked to itself"
        a.type == b.type -> "A link joins one customer and one supplier"
        a.linkedPartyId != null && a.linkedPartyId != b.id -> "${a.name} is already linked to someone else"
        b.linkedPartyId != null && b.linkedPartyId != a.id -> "${b.name} is already linked to someone else"
        else -> null
    }

    /** Parties [party] could be linked to: the other type, not archived, not linked elsewhere. Same name first. */
    fun candidates(party: PartySummary, all: List<PartySummary>): List<PartySummary> {
        val key = RegisterRules.normalizeName(party.name)
        return all.filter { !it.isArchived && linkError(party, it) == null }
            .sortedWith(
                compareBy<PartySummary> { if (RegisterRules.normalizeName(it.name) == key) 0 else 1 }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            )
    }

    /**
     * The overall figure for the person: what they owe the shop on the customer side less what the
     * shop owes them on the supplier side. Positive = overall to receive, negative = overall to pay.
     */
    fun net(customerBalancePaise: Long, supplierBalancePaise: Long): Long = customerBalancePaise - supplierBalancePaise

    /** The set-off offered: the smaller of the two balances when both sides have money outstanding, else 0. */
    fun suggestedSetOff(customerBalancePaise: Long, supplierBalancePaise: Long): Long =
        if (customerBalancePaise > 0 && supplierBalancePaise > 0) minOf(customerBalancePaise, supplierBalancePaise) else 0L
}
