package com.akshat.staffregister.domain

import com.akshat.staffregister.core.formatInr
import com.akshat.staffregister.domain.model.PricingUnit

/** One item of the price list as the screens and rules see it. */
data class CatalogueItem(
    val id: String,
    val name: String,
    val categoryId: String?,
    val pricingUnit: PricingUnit,
    val packLabel: String?,
    val pricePaise: Long,
    val isArchived: Boolean
)

/** Confirmed picks outrank saved history. An item can occupy only one place, even for loose lines. */
object RecentItems {
    const val LIMIT = 5

    /** Drafts saved before pick tracking only have line order; prefer the last occurrence. */
    fun fromDraft(cart: Cart): List<String> =
        cart.lines.asReversed().mapNotNull { it.itemId }.distinct().take(LIMIT)

    fun promote(previous: List<String>, id: String): List<String> =
        (listOf(id) + previous.filterNot { it == id }).take(LIMIT)

    fun forBill(
        active: Map<String, CatalogueItem>,
        confirmed: List<String>,
        cart: Cart,
        history: List<String>
    ): List<CatalogueItem> {
        // Opening an old bill is not a new use. Drop abandoned picks unless a sale still backs them.
        val inCart = cart.lines.mapNotNull { it.itemId }.toSet()
        val eligible = confirmed.filter { it in inCart || it in history }
        return (eligible + history).distinct().mapNotNull(active::get).take(LIMIT)
    }
}

/** An owner-made category. Lower [sortOrder] comes first in the chips. */
data class CatalogueCategory(val id: String, val name: String, val sortOrder: Int)

/** The editable details of an item (the form's fields). The price is in paise. */
data class ItemDraft(
    val name: String,
    val categoryId: String?,
    val pricingUnit: PricingUnit,
    val packLabel: String?,
    val pricePaise: Long?
)

enum class ItemDraftError { NAME_MISSING, PRICE_MISSING, PACK_LABEL_MISSING }

enum class CategoryNameError { BLANK, DUPLICATE }

/** Which items the category chips show. */
sealed interface CategoryFilter {
    data object All : CategoryFilter
    /** Items with no category. */
    data object None : CategoryFilter
    data class Only(val categoryId: String) : CategoryFilter
}

/** Business rules of the item catalogue (scope Section 8). Plain Kotlin, unit tested. */
object CatalogueRules {
    /** Pack labels offered as one-tap choices; any other word can be typed. */
    val PACK_LABEL_SUGGESTIONS = listOf("bag", "packet", "box", "tin", "bottle")

    /** The first problem with a draft, or null when it can be saved. */
    fun draftError(d: ItemDraft): ItemDraftError? = when {
        d.name.isBlank() -> ItemDraftError.NAME_MISSING
        d.pricePaise == null || d.pricePaise <= 0 -> ItemDraftError.PRICE_MISSING
        d.pricingUnit.needsPackLabel && d.packLabel.isNullOrBlank() -> ItemDraftError.PACK_LABEL_MISSING
        else -> null
    }

    /**
     * The draft as it is saved: names trimmed with inner spaces collapsed, the pack label kept only
     * for packs (lower case, as it reads after "per"). Null when the draft is not valid.
     */
    fun cleaned(d: ItemDraft): ItemDraft? {
        if (draftError(d) != null) return null
        return d.copy(
            name = tidy(d.name),
            packLabel = if (d.pricingUnit.needsPackLabel) tidy(d.packLabel.orEmpty()).lowercase() else null
        )
    }

    /** Letters and digits only, lower case: "Rice (Loose)" and "rice loose" are the same name. */
    fun normalizeName(name: String): String = name.lowercase().filter { it.isLetterOrDigit() }

    /** Other items with the same name, archived ones included (a warning, never a block). */
    fun sameName(name: String, items: List<CatalogueItem>, excludeId: String? = null): List<CatalogueItem> {
        val key = normalizeName(name)
        if (key.isEmpty()) return emptyList()
        return items.filter { it.id != excludeId && normalizeName(it.name) == key }
    }

    /** Category names must be filled in and different from every other category. */
    fun categoryNameError(name: String, categories: List<CatalogueCategory>, excludeId: String? = null): CategoryNameError? {
        val key = normalizeName(name)
        return when {
            name.isBlank() || key.isEmpty() -> CategoryNameError.BLANK
            categories.any { it.id != excludeId && normalizeName(it.name) == key } -> CategoryNameError.DUPLICATE
            else -> null
        }
    }

    /** "per kg", "per 100 g", "per litre", "per piece" or "per bag". */
    fun perLabel(unit: PricingUnit, packLabel: String?): String = "per " + unitLabel(unit, packLabel)

    /** The unit on its own: "kg", "100 g", "litre", "piece", or the pack's label. */
    fun unitLabel(unit: PricingUnit, packLabel: String?): String = when (unit) {
        PricingUnit.KG -> "kg"
        PricingUnit.HUNDRED_GRAM -> "100 g"
        PricingUnit.LITRE -> "litre"
        PricingUnit.PIECE -> "piece"
        PricingUnit.PACK -> packLabel?.takeIf { it.isNotBlank() } ?: "pack"
    }

    /** "₹48 per kg", "₹1,150 per bag". */
    fun priceLabel(item: CatalogueItem): String = formatInr(item.pricePaise) + " " + perLabel(item.pricingUnit, item.packLabel)

    /** Categories in chip order: by sort order, then name. */
    fun ordered(categories: List<CatalogueCategory>): List<CatalogueCategory> =
        categories.sortedWith(compareBy<CatalogueCategory> { it.sortOrder }.thenBy { it.name.lowercase() })

    /**
     * The category ids after moving [id] one place up ([delta] = -1) or down (+1). Unchanged when it
     * is already at that end. The repository saves each id's index as its new sort order.
     */
    fun move(orderedIds: List<String>, id: String, delta: Int): List<String> {
        val from = orderedIds.indexOf(id)
        val to = from + delta
        if (from < 0 || to !in orderedIds.indices) return orderedIds
        return orderedIds.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** The sort order a new category gets: after every existing one. */
    fun nextSortOrder(categories: List<CatalogueCategory>): Int = (categories.maxOfOrNull { it.sortOrder } ?: -1) + 1

    private fun tidy(s: String): String = s.trim().replace(Regex("""\s+"""), " ")
}

/** Search and category chips over the price list (scope 8: "search, category chips"). */
object CatalogueSearch {

    /**
     * Items that match [query] (every word of it appears in the name, in any order) and [filter].
     * Ordered best match first: names that start with the query, then names with a word that
     * starts with the query's first word, then the rest; alphabetical within each group.
     * An empty query lists everything alphabetically.
     */
    fun apply(items: List<CatalogueItem>, query: String, filter: CategoryFilter): List<CatalogueItem> {
        val words = words(query)
        val matching = items.filter { item ->
            val inCategory = when (filter) {
                CategoryFilter.All -> true
                CategoryFilter.None -> item.categoryId == null
                is CategoryFilter.Only -> item.categoryId == filter.categoryId
            }
            inCategory && matches(item.name, words)
        }
        val byName = compareBy<CatalogueItem> { it.name.lowercase() }
        if (words.isEmpty()) return matching.sortedWith(byName)
        val whole = words.joinToString("")
        return matching.sortedWith(compareBy<CatalogueItem> { rank(it.name, whole, words.first()) }.then(byName))
    }

    /** Every word of the query appears somewhere in the name (ignoring case, spaces and punctuation). */
    fun matches(name: String, queryWords: List<String>): Boolean {
        if (queryWords.isEmpty()) return true
        val key = CatalogueRules.normalizeName(name)
        return queryWords.all { key.contains(it) }
    }

    /** The query's words, normalised like names: "Rice  (loose)" -> ["rice", "loose"]. */
    fun words(query: String): List<String> =
        query.trim().split(Regex("""\s+""")).map { CatalogueRules.normalizeName(it) }.filter { it.isNotEmpty() }

    private fun rank(name: String, whole: String, first: String): Int {
        val key = CatalogueRules.normalizeName(name)
        val nameWords = words(name)
        return when {
            key.startsWith(whole) -> 0
            nameWords.any { it.startsWith(first) } -> 1
            else -> 2
        }
    }
}
