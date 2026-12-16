package com.akshat.staffregister.domain.model

/**
 * What an item's price is for (scope 8.1). Loose items are weighed or measured, so a bill may sell
 * a fraction of the unit; packed items are counted in whole pieces or packs.
 */
enum class PricingUnit {
    KG,
    HUNDRED_GRAM,
    LITRE,
    PIECE,
    PACK;

    /** Weighed or measured (kg, 100 g, litre), so quantities may be fractional. */
    val isLoose: Boolean get() = this == KG || this == HUNDRED_GRAM || this == LITRE

    /** Only a pack needs a label (bag, tin, box, packet …). */
    val needsPackLabel: Boolean get() = this == PACK
}

/** How money paid at the counter was paid (scope 9.3). A credit bill's unpaid part has no mode. */
enum class PaymentMode { CASH, UPI }

/** An active bill can be edited (Phase B5); a cancelled one is kept, struck through (scope 9.4). */
enum class BillStatus { ACTIVE, CANCELLED }
