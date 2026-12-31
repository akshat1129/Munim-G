package com.akshat.staffregister.data.repository

import androidx.room.withTransaction
import com.akshat.staffregister.core.formatInr
import com.akshat.staffregister.data.local.AuditLogEntity
import com.akshat.staffregister.data.local.ItemCategoryEntity
import com.akshat.staffregister.data.local.ItemEntity
import com.akshat.staffregister.data.local.StaffDatabase
import com.akshat.staffregister.domain.CatalogueCategory
import com.akshat.staffregister.domain.CatalogueItem
import com.akshat.staffregister.domain.CatalogueRules
import com.akshat.staffregister.domain.ItemDraft
import com.akshat.staffregister.domain.RecentItems
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

fun ItemEntity.toCatalogueItem() = CatalogueItem(id, name, categoryId, pricingUnit, packLabel, pricePaise, isArchived)
fun ItemCategoryEntity.toCatalogueCategory() = CatalogueCategory(id, name, sortOrder)

/**
 * The Billing lateral's price list: items and their categories (scope Section 8). Every change is
 * one transaction with an audit line (entity types "item" and "item_category"). Rules come from
 * [CatalogueRules]; a change that breaks them is refused (the method returns null or false).
 */
class CatalogueRepository(private val db: StaffDatabase) {
    private val dao get() = db.catalogueDao()

    /** Fallback when the owner has not picked five items at the counter yet. */
    fun observeRecentItemIds(): Flow<List<String>> = dao.observeRecentItemIds(RecentItems.LIMIT)

    /** Every item, archived included, alphabetical. */
    fun observeItems(): Flow<List<CatalogueItem>> = dao.observeItems().map { list -> list.map { it.toCatalogueItem() } }

    /** Categories in chip order. */
    fun observeCategories(): Flow<List<CatalogueCategory>> =
        dao.observeCategories().map { list -> list.map { it.toCatalogueCategory() } }

    suspend fun getItem(id: String): ItemEntity? = dao.getItem(id)

    // ----- items -----

    /** Adds an item. Returns its id, or null when the draft is not valid or its category is gone. */
    suspend fun addItem(draft: ItemDraft): String? {
        val clean = CatalogueRules.cleaned(draft) ?: return null
        val id = UUID.randomUUID().toString()
        val ok = db.withTransaction {
            if (clean.categoryId != null && dao.getCategory(clean.categoryId) == null) return@withTransaction false
            val now = System.currentTimeMillis()
            val item = ItemEntity(
                id = id, name = clean.name, categoryId = clean.categoryId, pricingUnit = clean.pricingUnit,
                packLabel = clean.packLabel, pricePaise = clean.pricePaise!!, createdAt = now, updatedAt = now
            )
            dao.insertItem(item)
            audit("item", id, "ADDED", null, describe(item), now)
            true
        }
        return id.takeIf { ok }
    }

    /** Saves edited details. Old bills keep their own copy, so a new price only affects new bills. */
    suspend fun updateItem(id: String, draft: ItemDraft): Boolean {
        val clean = CatalogueRules.cleaned(draft) ?: return false
        return db.withTransaction {
            val old = dao.getItem(id) ?: return@withTransaction false
            if (clean.categoryId != null && dao.getCategory(clean.categoryId) == null) return@withTransaction false
            val now = System.currentTimeMillis()
            val new = old.copy(
                name = clean.name, categoryId = clean.categoryId, pricingUnit = clean.pricingUnit,
                packLabel = clean.packLabel, pricePaise = clean.pricePaise!!, updatedAt = now
            )
            if (new.copy(updatedAt = old.updatedAt) == old) return@withTransaction true
            dao.updateItem(new)
            audit("item", id, "EDITED", describe(old), describe(new), now)
            true
        }
    }

    /** Hides an item that is no longer sold (or brings it back). */
    suspend fun setArchived(id: String, archived: Boolean): Boolean = db.withTransaction {
        val old = dao.getItem(id) ?: return@withTransaction false
        if (old.isArchived == archived) return@withTransaction true
        val now = System.currentTimeMillis()
        dao.updateItem(old.copy(isArchived = archived, updatedAt = now))
        audit("item", id, if (archived) "ARCHIVED" else "UNARCHIVED", null, old.name, now)
        true
    }

    /** Deletes an item for good. Returns it, so Undo can put it back with [restoreItem]. */
    suspend fun deleteItem(id: String): ItemEntity? = db.withTransaction {
        val old = dao.getItem(id) ?: return@withTransaction null
        dao.deleteItem(id)
        audit("item", id, "DELETED", describe(old), null, System.currentTimeMillis())
        old
    }

    /** Undo of [deleteItem]. If its category was deleted meanwhile, the item comes back without one. */
    suspend fun restoreItem(item: ItemEntity) {
        db.withTransaction {
            if (dao.getItem(item.id) != null) return@withTransaction
            val categoryOk = item.categoryId == null || dao.getCategory(item.categoryId) != null
            val back = if (categoryOk) item else item.copy(categoryId = null)
            dao.insertItem(back)
            audit("item", item.id, "RESTORED", null, describe(back), System.currentTimeMillis())
        }
    }

    // ----- categories -----

    /** Adds a category at the end of the chips. Returns its id, or null if the name is blank or taken. */
    suspend fun addCategory(name: String): String? {
        val id = UUID.randomUUID().toString()
        val ok = db.withTransaction {
            val all = dao.categories().map { it.toCatalogueCategory() }
            if (CatalogueRules.categoryNameError(name, all) != null) return@withTransaction false
            val category = ItemCategoryEntity(id, tidy(name), CatalogueRules.nextSortOrder(all))
            dao.insertCategory(category)
            audit("item_category", id, "ADDED", null, category.name, System.currentTimeMillis())
            true
        }
        return id.takeIf { ok }
    }

    suspend fun renameCategory(id: String, name: String): Boolean = db.withTransaction {
        val all = dao.categories()
        val old = all.firstOrNull { it.id == id } ?: return@withTransaction false
        if (CatalogueRules.categoryNameError(name, all.map { it.toCatalogueCategory() }, excludeId = id) != null) {
            return@withTransaction false
        }
        val newName = tidy(name)
        if (newName == old.name) return@withTransaction true
        dao.updateCategory(old.copy(name = newName))
        audit("item_category", id, "RENAMED", old.name, newName, System.currentTimeMillis())
        true
    }

    /** Moves a category one place left ([delta] = -1) or right (+1) in the chips. */
    suspend fun moveCategory(id: String, delta: Int) {
        db.withTransaction {
            val ordered = CatalogueRules.ordered(dao.categories().map { it.toCatalogueCategory() })
            val ids = CatalogueRules.move(ordered.map { it.id }, id, delta)
            if (ids == ordered.map { it.id }) return@withTransaction
            val byId = ordered.associateBy { it.id }
            dao.updateCategories(ids.mapIndexed { index, cid -> byId.getValue(cid).let { ItemCategoryEntity(it.id, it.name, index) } })
            audit("item_category", id, "MOVED", null, ids.joinToString(",") { byId.getValue(it).name }, System.currentTimeMillis())
        }
    }

    /** How many items (archived included) a category holds; shown before deleting it. */
    suspend fun itemCount(categoryId: String): Int = dao.itemsIn(categoryId).size

    /** Deletes a category. Its items stay, without a category. Returns false if it was already gone. */
    suspend fun deleteCategory(id: String): Boolean = db.withTransaction {
        val old = dao.getCategory(id) ?: return@withTransaction false
        val now = System.currentTimeMillis()
        val items = dao.itemsIn(id)
        items.forEach { dao.updateItem(it.copy(categoryId = null, updatedAt = now)) }
        dao.deleteCategory(id)
        audit("item_category", id, "DELETED", old.name, "${items.size} items left without a category", now)
        true
    }

    private fun tidy(s: String) = s.trim().replace(Regex("""\s+"""), " ")

    private fun describe(i: ItemEntity): String =
        "${i.name} ${formatInr(i.pricePaise)} ${CatalogueRules.perLabel(i.pricingUnit, i.packLabel)}" +
            (i.categoryId?.let { " category=$it" } ?: "") + (if (i.isArchived) " archived" else "")

    private suspend fun audit(type: String, id: String, action: String, before: String?, after: String?, now: Long) {
        db.auditDao().insert(
            AuditLogEntity(entityType = type, entityId = id, action = action, beforeValue = before, afterValue = after, changedAt = now)
        )
    }
}
