package com.akshat.staffregister.domain.model

/** Who a party is to the shop. Decides which entry types are offered for them. */
enum class PartyType { CUSTOMER, SUPPLIER }

/** Which book a party is kept in: the main register or the local register. */
enum class RegisterBook { MAIN, LOCAL }

/**
 * Kinds of register entry. A party's balance is the sum of its signed amounts (entries marked
 * "settled today" excluded). Positive means money is outstanding: the customer owes the shop, or
 * the shop owes the supplier. Negative means the party has paid in advance.
 */
enum class RegisterEntryType {
    CREDIT_SALE,          // customer, + amount
    PAYMENT_RECEIVED,     // customer, - amount
    PURCHASE_ON_CREDIT,   // supplier, + amount
    PAYMENT_MADE,         // supplier, - amount
    DISCOUNT,             // either,   - amount (a small remainder let go at settlement)
    OPENING_BALANCE,      // either,   + or - (carried over from the paper register)
    SET_OFF;              // either,   - amount, always in pairs across two linked parties

    /** +1 or -1 for types with a fixed sign; 0 for the opening balance, which may be either. */
    val sign: Int
        get() = when (this) {
            CREDIT_SALE, PURCHASE_ON_CREDIT -> 1
            PAYMENT_RECEIVED, PAYMENT_MADE, DISCOUNT, SET_OFF -> -1
            OPENING_BALANCE -> 0
        }

    /** Only goods given or received on credit can be written as "settled today" from the start. */
    val canBeSettledToday: Boolean
        get() = this == CREDIT_SALE || this == PURCHASE_ON_CREDIT

    /** Goods, and the money or discount that paid for them the same day, can carry the settled mark. */
    val canSettle: Boolean
        get() = this != OPENING_BALANCE && this != SET_OFF
}
