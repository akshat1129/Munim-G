package com.akshat.staffregister.ui.billing

import com.akshat.staffregister.ui.common.LedgerAlertDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import com.akshat.staffregister.ui.common.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import com.akshat.staffregister.ui.common.TextButton
import com.akshat.staffregister.ui.common.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.akshat.staffregister.data.repository.SavedBill
import com.akshat.staffregister.ui.common.SimpleFactory
import com.akshat.staffregister.ui.common.rememberContainer
import kotlinx.coroutines.launch

/**
 * Editing a saved bill (decision 21, scope 9.5): the New bill editor, loaded with the bill, headed
 * "Editing Bill #N". The New bill tab's cart is not touched. Leaving with unsaved changes asks first.
 * [session] makes each edit start afresh from the saved bill.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditBillPage(
    billId: String,
    session: Int,
    onOpenItems: () -> Unit,
    onClose: (saved: SavedBill?) -> Unit
) {
    val container = rememberContainer()
    val vm: NewBillViewModel = viewModel(
        key = "edit-$billId-$session",
        factory = SimpleFactory { NewBillViewModel(container, editBillId = billId) }
    )
    val state by vm.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var confirmLeave by remember { mutableStateOf(false) }
    val editing = state.editing

    fun leave() { if (vm.hasChanges) confirmLeave = true else onClose(null) }
    BackHandler { leave() }

    fun say(text: String, action: String?, onAction: (() -> Unit)?) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                text, actionLabel = action, withDismissAction = true,
                duration = if (action != null || text.length > 80) SnackbarDuration.Long else SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) onAction?.invoke()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(editing?.let { "Editing Bill #${it.number}" } ?: "Editing bill") },
                navigationIcon = {
                    IconButton(onClick = { leave() }) { Icon(Icons.Default.Close, contentDescription = "Leave without saving") }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            if (editing == null) {
                CircularProgressIndicator(Modifier.align(Alignment.Center))
            } else {
                NewBillTab(
                    vm = vm,
                    showMessage = ::say,
                    onOpenBill = {},
                    onOpenItems = onOpenItems,
                    onEdited = { saved -> onClose(saved) }
                )
            }
        }
    }

    if (confirmLeave) {
        LedgerAlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Leave without saving?") },
            text = { Text("Your changes to Bill #${editing?.number ?: ""} are not saved. The bill stays as it was.") },
            confirmButton = { TextButton(onClick = { confirmLeave = false; onClose(null) }) { Text("Leave") } },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Keep editing") } }
        )
    }
}
