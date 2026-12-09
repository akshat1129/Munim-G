package com.akshat.staffregister.ui.billing

import com.akshat.staffregister.ui.common.MoneyText
import com.akshat.staffregister.ui.common.FitText
import com.akshat.staffregister.ui.common.maxWidthFraction
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextFieldDefaults
import com.akshat.staffregister.ui.common.LedgerAlertDialog
import androidx.compose.ui.text.style.TextOverflow
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import com.akshat.staffregister.ui.common.ExtendedFloatingActionButton
import com.akshat.staffregister.ui.common.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import com.akshat.staffregister.ui.common.IconButton
import androidx.compose.material3.MaterialTheme
import com.akshat.staffregister.ui.common.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.akshat.staffregister.ui.common.TextButton
import com.akshat.staffregister.ui.common.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.akshat.staffregister.core.formatInr
import com.akshat.staffregister.domain.CatalogueCategory
import com.akshat.staffregister.domain.CatalogueItem
import com.akshat.staffregister.domain.CatalogueRules
import com.akshat.staffregister.domain.CategoryFilter
import com.akshat.staffregister.ui.common.GrowInDialog
import com.akshat.staffregister.ui.common.SimpleFactory
import com.akshat.staffregister.ui.common.rememberContainer
import com.akshat.staffregister.ui.common.rememberOriginTracker
import kotlinx.coroutines.launch

/** Which item form is open: a new item, or an existing one. */
private sealed interface ItemForm {
    val origin: Offset?
    data class Add(override val origin: Offset?) : ItemForm
    data class Edit(val item: CatalogueItem, override val origin: Offset?) : ItemForm
}

/**
 * The price list (scope 8): search, category chips, and add / edit / archive. Opened from the
 * Billing top bar. Archived items are listed separately and can be restored or deleted there.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemsScreen(onBack: () -> Unit) {
    val container = rememberContainer()
    val vm: ItemsViewModel = viewModel(key = "items", factory = SimpleFactory { ItemsViewModel(container) })
    val state by vm.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val addTracker = rememberOriginTracker()
    val cs = MaterialTheme.colorScheme

    var form by remember { mutableStateOf<ItemForm?>(null) }
    var confirmDelete by remember { mutableStateOf<CatalogueItem?>(null) }
    var showCategories by remember { mutableStateOf(false) }

    fun showMessage(message: String, onUndo: (() -> Unit)? = null) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = if (onUndo != null) "Undo" else null,
                withDismissAction = true,
                duration = if (onUndo != null) SnackbarDuration.Long else SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) onUndo?.invoke()
        }
    }

    // Back from the archived list returns to the items on sale, and so does restoring the last one.
    BackHandler(enabled = state.showArchived) { vm.setShowArchived(false) }
    LaunchedEffect(state.showArchived, state.archivedCount, state.isLoading) {
        if (state.showArchived && !state.isLoading && state.archivedCount == 0) vm.setShowArchived(false)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (state.showArchived) "Archived items" else "Items") },
                navigationIcon = {
                    IconButton(onClick = { if (state.showArchived) vm.setShowArchived(false) else onBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (!state.showArchived) {
                        IconButton(onClick = { showCategories = true }) {
                            Icon(Icons.Default.Category, contentDescription = "Categories")
                        }
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            if (!state.showArchived) {
                ExtendedFloatingActionButton(
                    onClick = { addTracker.mark(); form = ItemForm.Add(addTracker.screenCenter) },
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text("Add item") },
                    modifier = addTracker.modifier
                )
            }
        }
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 96.dp)) {
            item {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = vm::setQuery,
                    placeholder = { Text("Search items", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (state.query.isNotEmpty()) {
                            IconButton(onClick = { vm.setQuery("") }) { Icon(Icons.Default.Clear, contentDescription = "Clear search") }
                        }
                    },
                    singleLine = true,
                    // The same search box as Bills and the Register lists (Phase U2).
                    shape = RoundedCornerShape(24.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = cs.surfaceContainer,
                        focusedContainerColor = cs.surfaceContainer,
                        unfocusedBorderColor = cs.outlineVariant
                    ),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
            if (state.categories.isNotEmpty()) {
                item {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(state.filter == CategoryFilter.All, { vm.setFilter(CategoryFilter.All) }, { Text("All") })
                        state.categories.forEach { c ->
                            val chip = CategoryFilter.Only(c.id)
                            FilterChip(state.filter == chip, { vm.setFilter(chip) }, { Text(c.name) })
                        }
                        if (state.hasUncategorised) {
                            FilterChip(state.filter == CategoryFilter.None, { vm.setFilter(CategoryFilter.None) }, { Text("No category") })
                        }
                    }
                }
            }
            if (!state.isLoading && state.rows.isEmpty()) {
                item {
                    Text(
                        when {
                            state.showArchived && state.archivedCount == 0 -> "No archived items."
                            !state.showArchived && state.activeCount == 0 ->
                                "No items yet.\nTap Add item to start the price list: name, unit and price."
                            else -> "No items match."
                        },
                        color = cs.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(24.dp)
                    )
                }
            }
            items(state.rows, key = { it.id }) { item ->
                ItemRow(
                    item = item,
                    categoryName = item.categoryId?.let { state.categoryNames[it] },
                    onClick = { origin -> form = ItemForm.Edit(item, origin) },
                    modifier = Modifier.animateItem()
                )
            }
            if (!state.showArchived && state.archivedCount > 0) {
                item {
                    TextButton(onClick = { vm.setShowArchived(true) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        Text("Archived items (${state.archivedCount})")
                    }
                }
            }
        }
    }

    when (val f = form) {
        null -> Unit
        else -> {
            val editing = (f as? ItemForm.Edit)?.item
            ItemFormDialog(
                editing = editing,
                existing = state.allItems,
                categories = state.categories,
                initialCategoryId = (state.filter as? CategoryFilter.Only)?.categoryId,
                origin = f.origin,
                onDismiss = { form = null },
                onAdd = { draft, keepOpen ->
                    vm.addItem(draft) { id ->
                        if (id != null && !keepOpen) {
                            showMessage("${draft.name.trim()} added") { vm.delete(id) {} }
                        }
                    }
                    if (!keepOpen) form = null
                },
                onSave = { draft ->
                    form = null
                    vm.updateItem(editing!!.id, draft) { before ->
                        if (before != null) showMessage("${before.name} updated") { vm.revert(before) }
                    }
                },
                onArchiveToggle = {
                    form = null
                    val item = editing!!
                    vm.setArchived(item.id, !item.isArchived)
                    if (item.isArchived) {
                        showMessage("${item.name} is back on the list")
                    } else {
                        showMessage("${item.name} archived. Old bills keep it.") { vm.setArchived(item.id, false) }
                    }
                },
                onDelete = { form = null; confirmDelete = editing },
                onAddCategory = { name, onAdded -> vm.addCategory(name, onAdded) }
            )
        }
    }

    confirmDelete?.let { item ->
        LedgerAlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete ${item.name}?") },
            text = {
                Text(
                    "It is removed from the item list. Bills already made keep their own copy." +
                        if (!item.isArchived) " To only hide an item that is no longer sold, archive it instead." else ""
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null
                    vm.delete(item.id) { deleted -> showMessage("${deleted.name} deleted") { vm.restore(deleted) } }
                }) { Text("Delete", color = cs.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } }
        )
    }

    if (showCategories) {
        CategoriesDialog(
            categories = state.categories,
            onDismiss = { showCategories = false },
            onAdd = { vm.addCategory(it) },
            onRename = vm::renameCategory,
            onMove = vm::moveCategory,
            countItems = vm::countItems,
            onDelete = vm::deleteCategory
        )
    }
}

/** One item as a card: name, category and loose/packed on the left, the price on the right. */
@Composable
private fun ItemRow(item: CatalogueItem, categoryName: String?, onClick: (Offset?) -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val tracker = rememberOriginTracker()
    Surface(
        onClick = { tracker.mark(); onClick(tracker.screenCenter) },
        shape = MaterialTheme.shapes.large,
        color = cs.surfaceContainer,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = modifier.then(tracker.modifier).fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(item.name, style = MaterialTheme.typography.titleMedium)
                val details = listOfNotNull(categoryName, if (item.pricingUnit.isLoose) "Loose" else "Packed").joinToString(" · ")
                Text(details, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
            Column(Modifier.padding(start = 12.dp).maxWidthFraction(0.45f), horizontalAlignment = Alignment.End) {
                MoneyText(formatInr(item.pricePaise), style = MaterialTheme.typography.titleLarge)
                FitText(
                    CatalogueRules.perLabel(item.pricingUnit, item.packLabel),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * The owner's categories: add, rename (tap the name), move left or right in the chips, delete.
 * Deleting a category keeps its items, without a category.
 */
@Composable
private fun CategoriesDialog(
    categories: List<CatalogueCategory>,
    onDismiss: () -> Unit,
    onAdd: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onMove: (String, Int) -> Unit,
    countItems: (String, (Int) -> Unit) -> Unit,
    onDelete: (String) -> Unit
) {
    var adding by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<CatalogueCategory?>(null) }
    var deleting by remember { mutableStateOf<Pair<CatalogueCategory, Int>?>(null) }
    val cs = MaterialTheme.colorScheme

    GrowInDialog(origin = null, onDismiss = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = cs.surfaceContainerHigh,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp)
        ) {
            Column(Modifier.padding(24.dp)) {
                Text("Categories", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Shown as chips above the item list, in this order. Tap a name to rename it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
                )
                if (categories.isEmpty()) {
                    Text("No categories yet.", color = cs.onSurfaceVariant, modifier = Modifier.padding(vertical = 12.dp))
                }
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(categories, key = { it.id }) { c ->
                        val index = categories.indexOf(c)
                        Row(Modifier.animateItem(), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { renaming = c }, modifier = Modifier.weight(1f)) {
                                Text(c.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.fillMaxWidth())
                            }
                            IconButton(onClick = { onMove(c.id, -1) }, enabled = index > 0) {
                                Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Move ${c.name} up")
                            }
                            IconButton(onClick = { onMove(c.id, +1) }, enabled = index < categories.lastIndex) {
                                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Move ${c.name} down")
                            }
                            IconButton(onClick = { countItems(c.id) { n -> deleting = c to n } }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete ${c.name}", tint = cs.error)
                            }
                        }
                        HorizontalDivider(color = cs.outlineVariant)
                    }
                }
                OutlinedButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Text("Add category", modifier = Modifier.padding(start = 8.dp))
                }
                Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.CenterEnd) {
                    TextButton(onClick = onDismiss) { Text("Done") }
                }
            }
        }
    }

    if (adding) {
        CategoryNameDialog(
            title = "New category", initial = "", categories = categories, excludeId = null, confirmLabel = "Add",
            onDismiss = { adding = false },
            onConfirm = { onAdd(it); adding = false }
        )
    }
    renaming?.let { c ->
        CategoryNameDialog(
            title = "Rename category", initial = c.name, categories = categories, excludeId = c.id, confirmLabel = "Save",
            onDismiss = { renaming = null },
            onConfirm = { onRename(c.id, it); renaming = null }
        )
    }
    deleting?.let { (c, count) ->
        LedgerAlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${c.name}?") },
            text = {
                Text(
                    when (count) {
                        0 -> "No items are in this category."
                        1 -> "Its 1 item stays in the list, without a category."
                        else -> "Its $count items stay in the list, without a category."
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = { onDelete(c.id); deleting = null }) { Text("Delete", color = cs.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } }
        )
    }
}
