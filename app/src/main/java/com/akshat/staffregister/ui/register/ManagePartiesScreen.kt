package com.akshat.staffregister.ui.register

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.akshat.staffregister.AppContainer
import com.akshat.staffregister.data.repository.PartyDraft
import com.akshat.staffregister.domain.PartyListLogic
import com.akshat.staffregister.domain.PartySummary
import com.akshat.staffregister.ui.common.FilterChip
import com.akshat.staffregister.ui.common.IconButton
import com.akshat.staffregister.ui.common.LedgerAlertDialog
import com.akshat.staffregister.ui.common.SimpleFactory
import com.akshat.staffregister.ui.common.TextButton
import com.akshat.staffregister.ui.common.TopAppBar
import com.akshat.staffregister.ui.common.rememberContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.akshat.staffregister.ui.common.SearchField
import com.akshat.staffregister.domain.model.PartyType
import com.akshat.staffregister.domain.model.RegisterBook
import com.akshat.staffregister.ui.common.rememberRetained

data class ManagePartiesUiState(
    val isLoading: Boolean = true,
    val query: String = "",
    val show: PartyListLogic.Show = PartyListLogic.Show.ALL,
    val rows: List<PartySummary> = emptyList(),
    /** Every party, for the same-name warning in the edit form. */
    val all: List<PartySummary> = emptyList(),
    val archivedCount: Int = 0
)

/** Every customer and supplier of both books in one place, to edit, archive or unarchive (Phase S3). */
class ManagePartiesViewModel(container: AppContainer, startArchived: Boolean) : ViewModel() {
    private val repo = container.registerRepository
    private val query = MutableStateFlow("")
    private val show = MutableStateFlow(if (startArchived) PartyListLogic.Show.ARCHIVED else PartyListLogic.Show.ALL)

    val uiState: StateFlow<ManagePartiesUiState> = combine(repo.observeParties(), query, show) { all, q, s ->
        ManagePartiesUiState(
            isLoading = false,
            query = q,
            show = s,
            rows = PartyListLogic.manage(all, q, s),
            all = all,
            archivedCount = all.count { it.isArchived }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ManagePartiesUiState())

    fun setQuery(value: String) { query.value = value }
    fun setShow(value: PartyListLogic.Show) { show.value = value }

    suspend fun canChangeType(id: String): Boolean = repo.canChangeType(id)

    /** Saves edited details; false when refused (the type cannot change once entries are recorded). */
    suspend fun save(id: String, draft: PartyDraft): Boolean = repo.updateParty(id, draft)

    fun setArchived(id: String, archived: Boolean) {
        viewModelScope.launch { repo.setArchived(id, archived) }
    }
}

private sealed interface ManageDialog {
    data class Choose(val party: PartySummary) : ManageDialog
    data class Edit(val party: PartySummary, val canChangeType: Boolean) : ManageDialog
    data class Archive(val party: PartySummary) : ManageDialog
    data class Message(val text: String) : ManageDialog
}

/**
 * Customers and suppliers (Phase S3), opened from the Register's top bar: both books in one list,
 * searchable, with the archived ones under their own filter. Tapping a name offers Edit details,
 * Archive or Unarchive, and Open account.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManagePartiesScreen(startArchived: Boolean, onOpenParty: (String) -> Unit, onBack: () -> Unit) {
    val container = rememberContainer()
    val vm: ManagePartiesViewModel = viewModel(factory = SimpleFactory { ManagePartiesViewModel(container, startArchived) })
    val state by vm.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var dialog by rememberRetained<ManageDialog?>("manage-dialog") { null } // survives a rebuild
    val cs = MaterialTheme.colorScheme

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Customers and suppliers") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                }
            )
        }
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                SearchField(state.query, vm::setQuery, "Search name, phone or note")
            }
            item {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val show = state.show
                    FilterChip(show == PartyListLogic.Show.ALL, { vm.setShow(PartyListLogic.Show.ALL) }, { Text("All") })
                    FilterChip(show == PartyListLogic.Show.CUSTOMERS, { vm.setShow(PartyListLogic.Show.CUSTOMERS) }, { Text("Customers") })
                    FilterChip(show == PartyListLogic.Show.SUPPLIERS, { vm.setShow(PartyListLogic.Show.SUPPLIERS) }, { Text("Suppliers") })
                    FilterChip(
                        show == PartyListLogic.Show.ARCHIVED, { vm.setShow(PartyListLogic.Show.ARCHIVED) },
                        { Text("Archived (${state.archivedCount})") }
                    )
                }
            }
            if (!state.isLoading && state.rows.isEmpty()) {
                item {
                    Text(
                        when {
                            state.query.isNotBlank() -> "No one matches."
                            state.show == PartyListLogic.Show.ARCHIVED -> "No archived customers or suppliers."
                            else -> "No customers or suppliers yet. Add them from the Register or Local tab."
                        },
                        color = cs.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(24.dp)
                    )
                }
            }
            items(state.rows, key = { it.id }) { row ->
                PartyRow(row, onClick = { dialog = ManageDialog.Choose(row) }, modifier = Modifier.animateItem(), showBook = true)
            }
        }
    }

    when (val d = dialog) {
        is ManageDialog.Choose -> {
            val p = d.party
            LedgerAlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text(p.name) },
                text = {
                    Text(
                        (if (p.expectedPaise != 0L) balanceSentence(p.name, p.type, p.expectedPaise) + "." else "Settled.") +
                            if (p.isArchived) " Archived." else ""
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        scope.launch { dialog = ManageDialog.Edit(p, vm.canChangeType(p.id)) }
                    }) { Text("Edit details") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        if (p.isArchived) { vm.setArchived(p.id, false); dialog = null }
                        else dialog = ManageDialog.Archive(p)
                    }) { Text(if (p.isArchived) "Unarchive" else "Archive") }
                    TextButton(onClick = { dialog = null; onOpenParty(p.id) }) { Text("Open account") }
                }
            )
        }
        is ManageDialog.Edit -> {
            val p = d.party
            PartyFormDialog(
                title = "Edit details",
                confirmLabel = "Save",
                existing = state.all,
                editingId = p.id,
                initial = PartyDraft(p.name, p.type, p.book, p.phone, p.note),
                canChangeType = d.canChangeType,
                askOpeningBalance = false,
                onDismiss = { dialog = null },
                onConfirm = { draft, _, _ ->
                    dialog = null
                    scope.launch {
                        if (!vm.save(p.id, draft)) {
                            dialog = ManageDialog.Message("The type cannot change once entries are recorded, so nothing was changed.")
                        }
                    }
                }
            )
        }
        is ManageDialog.Archive -> {
            val p = d.party
            ArchivePartyDialog(
                p.name, p.type, p.book, p.expectedPaise,
                whereToUndo = "here under Archived",
                onDismiss = { dialog = null },
                onArchive = { vm.setArchived(p.id, true); dialog = null }
            )
        }
        is ManageDialog.Message -> NoticeDialog(d.text, onDismiss = { dialog = null })
        null -> Unit
    }
}

/** A plain message with an OK button. */
@Composable
fun NoticeDialog(text: String, onDismiss: () -> Unit) {
    LedgerAlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } }
    )
}

/**
 * "Archive Sharma Stores?" Says what they still owe or are owed, and where to unarchive them
 * ([whereToUndo]). Used by the party's account and by Customers and suppliers.
 */
@Composable
fun ArchivePartyDialog(
    name: String,
    type: PartyType,
    book: RegisterBook,
    balancePaise: Long,
    whereToUndo: String,
    onDismiss: () -> Unit,
    onArchive: () -> Unit
) {
    LedgerAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Archive $name?") },
        text = {
            Column {
                if (balancePaise != 0L) {
                    Text(
                        balanceSentence(name, type, balancePaise) + ".",
                        color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(8.dp))
                }
                Text("They will be hidden from the ${book.label()} and its totals. Their history is kept, and you can unarchive them $whereToUndo.")
            }
        },
        confirmButton = { TextButton(onClick = onArchive) { Text(if (balancePaise != 0L) "Archive anyway" else "Archive") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
