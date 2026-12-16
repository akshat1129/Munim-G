package com.akshat.staffregister.domain

import com.akshat.staffregister.domain.model.RegisterEntryType

/** Where an entry stands: still on the Daily Panna, in the register, or settled the same day. */
enum class EntryPlace { WAITING, REGISTER, SETTLED }

/**
 * An entry as one sum: a bill's sale with the part paid on it, or a payment with the discount let go
 * with it. [netPaise] is signed as in the register: goods above zero, money below.
 */
data class SettleItem(val id: String, val type: RegisterEntryType, val netPaise: Long, val date: String, val note: String? = null)

/**
 * What settling [item] (or taking its mark off, when [settle] is false) involves. [partners] are the
 * same party's entries of that day on the other side (the payments for goods, or the goods for a
 * payment) that can change with it. [settledNetPaise] is what the party's settled entries of that
 * day already come to.
 */
data class SettlePlan(
    val item: SettleItem,
    val name: String,
    val settle: Boolean,
    val partners: List<SettleItem>,
    val settledNetPaise: Long
) {
    /** The partners ticked to begin with: one for exactly this amount, or all when together they match. */
    val suggested: Set<String>
        get() = partners.firstOrNull { it.netPaise == -item.netPaise }?.let { setOf(it.id) }
            ?: partners.takeIf { p -> p.isNotEmpty() && p.sumOf { it.netPaise } == -item.netPaise }?.map { it.id }?.toSet()
            ?: emptySet()

    /** The party's settled goods less its settled money for the day, if [ticked] change with the entry. */
    fun netAfter(ticked: Set<String>): Long {
        val change = item.netPaise + partners.filter { it.id in ticked }.sumOf { it.netPaise }
        return settledNetPaise + if (settle) change else -change
    }

    /** See [CarryOverRules.netAllowed]. */
    fun allowed(ticked: Set<String>): Boolean = CarryOverRules.netAllowed(netAfter(ticked))
}

/** Settling entries on the Daily Panna, and carrying the rest over to the register. */
object CarryOverRules {

    /** Written in the register itself, about what is already there, so they never wait on the Daily Panna. */
    fun startsInRegister(type: RegisterEntryType): Boolean =
        type == RegisterEntryType.OPENING_BALANCE || type == RegisterEntryType.SET_OFF

    fun place(settledToday: Boolean, carriedOver: Boolean): EntryPlace = when {
        settledToday -> EntryPlace.SETTLED
        carriedOver -> EntryPlace.REGISTER
        else -> EntryPlace.WAITING
    }

    /**
     * Which entries can be settled from their menu: a credit sale, or anything a credit or part paid
     * bill wrote (it settles as a whole). What the shop owes is never settled later: a purchase paid on
     * the spot is marked so while it is written, and the rest is carried over. A payment on its own is
     * carried over too; it can only be ticked along with the sale it was for.
     */
    fun canSettleLater(type: RegisterEntryType, fromBill: Boolean): Boolean =
        type == RegisterEntryType.CREDIT_SALE || fromBill

    fun isGoods(type: RegisterEntryType): Boolean = type.canBeSettledToday

    /**
     * Money may be settled only against goods settled the same day. Otherwise a payment for older
     * goods could be struck off here and never come off what the party owes.
     */
    fun netAllowed(settledNetPaise: Long): Boolean = settledNetPaise >= 0

    /** The carry-over list: everything as written, with the settled entries moved to the end. */
    fun <T> arrange(written: List<T>, place: (T) -> EntryPlace): Pair<List<T>, List<T>> =
        written.partition { place(it) != EntryPlace.SETTLED }
}
