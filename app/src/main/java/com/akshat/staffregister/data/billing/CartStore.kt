package com.akshat.staffregister.data.billing

import android.content.Context
import androidx.core.content.edit
import com.akshat.staffregister.domain.Cart
import com.akshat.staffregister.domain.RecentItems
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Keeps the cart in progress in app preferences, never in the database (scope 13.1). */
class CartStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("billing", Context.MODE_PRIVATE)

    // Item ids are UUIDs. Save their order independently of the cart: a repeat may merge
    // into an earlier line, and generating the bill clears the cart.
    private val picks = MutableStateFlow(
        prefs.getString(RECENT, null)?.split(',') ?: RecentItems.fromDraft(load())
    )
    val recentIds = picks.asStateFlow()

    fun recordPick(id: String) {
        val next = RecentItems.promote(picks.value, id)
        if (next == picks.value) return
        picks.value = next
        prefs.edit { putString(RECENT, next.joinToString(",")) }
    }

    fun load(): Cart = CartCodec.decode(prefs.getString(KEY, null)) ?: Cart()

    fun save(cart: Cart) {
        prefs.edit { if (cart.isEmpty) remove(KEY) else putString(KEY, CartCodec.encode(cart)) }
    }

    private companion object {
        const val KEY = "cart"
        const val RECENT = "recent_item_ids"
    }
}
