package com.akshat.staffregister.ui.billing

import com.akshat.staffregister.ui.common.LedgerAlertDialog
import com.akshat.staffregister.ui.common.DialogButtons
import androidx.compose.ui.text.style.TextOverflow
import com.akshat.staffregister.ui.common.awaitDialogsOpen
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AssistChip
import com.akshat.staffregister.ui.common.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.akshat.staffregister.ui.common.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.akshat.staffregister.core.paiseToInput
import com.akshat.staffregister.core.parseRupeesToPaise
import com.akshat.staffregister.domain.CatalogueCategory
import com.akshat.staffregister.domain.CatalogueItem
import com.akshat.staffregister.domain.CatalogueRules
import com.akshat.staffregister.domain.CategoryNameError
import com.akshat.staffregister.domain.ItemDraft
import com.akshat.staffregister.domain.ItemDraftError
import com.akshat.staffregister.domain.model.PricingUnit
import com.akshat.staffregister.ui.common.GrowInDialog

/** The words for each way of pricing, in the order the chips show them. */
fun PricingUnit.chipLabel(): String = when (this) {
    PricingUnit.KG -> "kg"
    PricingUnit.HUNDRED_GRAM -> "100 g"
    PricingUnit.LITRE -> "litre"
    PricingUnit.PIECE -> "piece"
    PricingUnit.PACK -> "pack"
}

/**
 * Add or edit an item of the price list (scope 8.1). When adding, "Add & next" saves and clears
 * the name and price but keeps the unit and category, so a shelf of similar items goes in quickly.
 * When editing, the item can also be archived (or brought back) and deleted.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ItemFormDialog(
    editing: CatalogueItem?,
    existing: List<CatalogueItem>,
    categories: List<CatalogueCategory>,
    initialCategoryId: String?,
    origin: Offset?,
    onDismiss: () -> Unit,
    /** Adding: save the draft; [keepOpen] = "Add & next". */
    onAdd: (draft: ItemDraft, keepOpen: Boolean) -> Unit,
    onSave: (ItemDraft) -> Unit,
    onArchiveToggle: () -> Unit,
    onDelete: () -> Unit,
    onAddCategory: (name: String, onAdded: (String?) -> Unit) -> Unit,
    initialName: String = "",
    fromBill: Boolean = false,
    saving: Boolean = false,
    saveError: String? = null
) {
    var name by rememberSaveable { mutableStateOf(editing?.name ?: initialName) }
    var unit by rememberSaveable { mutableStateOf(editing?.pricingUnit ?: PricingUnit.KG) }
    var packLabel by rememberSaveable { mutableStateOf(editing?.packLabel ?: "") }
    var price by rememberSaveable { mutableStateOf(editing?.pricePaise?.let(::paiseToInput) ?: "") }
    var categoryId by rememberSaveable { mutableStateOf(editing?.categoryId ?: initialCategoryId) }
    var error by remember { mutableStateOf<ItemDraftError?>(null) }
    var added by rememberSaveable { mutableIntStateOf(0) }
    var showNewCategory by rememberSaveable { mutableStateOf(false) }
    val nameFocus = remember { FocusRequester() }
    val cs = MaterialTheme.colorScheme

    LaunchedEffect(Unit) { if (editing == null) { awaitDialogsOpen(); nameFocus.requestFocus() } }

    val sameName = CatalogueRules.sameName(name, existing, excludeId = editing?.id)

    fun draft() = ItemDraft(name, categoryId, unit, packLabel.ifBlank { null }, parseRupeesToPaise(price))

    /** Validates; returns the draft when it can be saved. */
    fun checked(): ItemDraft? {
        val d = draft()
        error = CatalogueRules.draftError(d)
        return d.takeIf { error == null }
    }

    GrowInDialog(origin = origin, onDismiss = { if (!saving) onDismiss() }) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = cs.surfaceContainerHigh,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp)
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp)) {
                Text(if (editing == null) "Add item" else "Edit item", style = MaterialTheme.typography.headlineSmall)
                if (fromBill) {
                    Text("Save to Items, then choose the quantity for this bill.", style = MaterialTheme.typography.bodySmall)
                }
                if (added > 0) {
                    Text(
                        if (added == 1) "1 item added" else "$added items added",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.height(16.dp))

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; if (error == ItemDraftError.NAME_MISSING) error = null },
                    label = { Text("Name") },
                    placeholder = { Text("e.g. Sugar (loose), Rice 25 kg bag", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    isError = error == ItemDraftError.NAME_MISSING,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                    supportingText = {
                        when {
                            error == ItemDraftError.NAME_MISSING -> Text("Name is required")
                            sameName.isNotEmpty() -> {
                                val other = sameName.first()
                                Text(
                                    if (other.isArchived) {
                                        "An archived item has this name. You can still save, or restore that one instead."
                                    } else {
                                        "An item with this name is already in the list (${CatalogueRules.priceLabel(other)}). You can still save."
                                    },
                                    color = cs.tertiary
                                )
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().focusRequester(nameFocus)
                )

                Text("Priced per", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PricingUnit.entries.forEach { u ->
                        FilterChip(
                            selected = unit == u,
                            onClick = { unit = u; if (error == ItemDraftError.PACK_LABEL_MISSING) error = null },
                            label = { Text(u.chipLabel()) }
                        )
                    }
                }
                Text(
                    if (unit.isLoose) "Loose: any amount can be sold, e.g. 250 g or ₹50 worth."
                    else "Packed: sold in whole ${if (unit == PricingUnit.PIECE) "pieces" else "packs"}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )

                if (unit.needsPackLabel) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = packLabel,
                        onValueChange = { packLabel = it; if (error == ItemDraftError.PACK_LABEL_MISSING) error = null },
                        label = { Text("Pack is a") },
                        placeholder = { Text("bag, tin, box …", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        isError = error == ItemDraftError.PACK_LABEL_MISSING,
                        supportingText = { if (error == ItemDraftError.PACK_LABEL_MISSING) Text("Say what the pack is, e.g. bag") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CatalogueRules.PACK_LABEL_SUGGESTIONS.forEach { label ->
                            FilterChip(
                                selected = packLabel.trim().equals(label, ignoreCase = true),
                                onClick = { packLabel = label; if (error == ItemDraftError.PACK_LABEL_MISSING) error = null },
                                label = { Text(label) }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = price,
                    onValueChange = { price = it; if (error == ItemDraftError.PRICE_MISSING) error = null },
                    label = { Text("Price (₹)") },
                    suffix = { Text(CatalogueRules.perLabel(unit, packLabel.trim().lowercase().ifBlank { null })) },
                    singleLine = true,
                    isError = error == ItemDraftError.PRICE_MISSING,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    supportingText = {
                        if (error == ItemDraftError.PRICE_MISSING) Text("Enter a price above 0")
                        else Text("Can be changed on any bill.")
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Category (optional)", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = categoryId == null, onClick = { categoryId = null }, label = { Text("None") })
                    categories.forEach { c ->
                        FilterChip(selected = categoryId == c.id, onClick = { categoryId = c.id }, label = { Text(c.name) })
                    }
                    AssistChip(
                        onClick = { showNewCategory = true },
                        label = { Text("New category") },
                        leadingIcon = { Icon(Icons.Default.Add, contentDescription = null) }
                    )
                }

                if (editing != null) {
                    Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.Start) {
                        TextButton(onClick = onArchiveToggle) { Text(if (editing.isArchived) "Restore" else "Archive") }
                        TextButton(onClick = onDelete) { Text("Delete", color = cs.error) }
                    }
                }

                if (saveError != null) Text(saveError, color = cs.error)
                DialogButtons(Modifier.fillMaxWidth().padding(top = if (editing == null) 16.dp else 0.dp)) {
                    TextButton(onClick = onDismiss, enabled = !saving) { Text(if (added > 0) "Done" else "Cancel") }
                    if (fromBill) {
                        TextButton(enabled = !saving, onClick = { checked()?.let { onAdd(it, false) } }) {
                            Text(if (saving) "Saving…" else "Save item")
                        }
                    } else if (editing == null) {
                        TextButton(onClick = {
                            checked()?.let { d ->
                                onAdd(d, true)
                                added++
                                name = ""
                                price = ""
                                error = null
                                nameFocus.requestFocus()
                            }
                        }) { Text("Add & next") }
                        TextButton(onClick = { checked()?.let { onAdd(it, false) } }) { Text("Add") }
                    } else {
                        TextButton(onClick = { checked()?.let(onSave) }) { Text("Save") }
                    }
                }
            }
        }
    }

    if (showNewCategory) {
        CategoryNameDialog(
            title = "New category",
            initial = "",
            categories = categories,
            excludeId = null,
            confirmLabel = "Add",
            onDismiss = { showNewCategory = false },
            onConfirm = { newName ->
                showNewCategory = false
                onAddCategory(newName) { id -> if (id != null) categoryId = id }
            }
        )
    }
}

/** Asks for a category name, refusing a blank or already used one. */
@Composable
fun CategoryNameDialog(
    title: String,
    initial: String,
    categories: List<CatalogueCategory>,
    excludeId: String?,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by rememberSaveable { mutableStateOf(initial) }
    var tried by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val problem = CatalogueRules.categoryNameError(name, categories, excludeId)
    LaunchedEffect(Unit) { focus.requestFocus() }
    LedgerAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Category name") },
                placeholder = { Text("e.g. Grains, Oil, Spices", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                singleLine = true,
                isError = (tried && problem != null) || problem == CategoryNameError.DUPLICATE,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                supportingText = {
                    when {
                        problem == CategoryNameError.DUPLICATE -> Text("There is already a category with this name")
                        tried && problem == CategoryNameError.BLANK -> Text("Name is required")
                    }
                },
                modifier = Modifier.fillMaxWidth().focusRequester(focus)
            )
        },
        confirmButton = {
            TextButton(onClick = { tried = true; if (problem == null) onConfirm(name) }) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
