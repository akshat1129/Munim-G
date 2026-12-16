package com.akshat.staffregister.ui.billing

import com.akshat.staffregister.ui.common.LedgerAlertDialog
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import com.akshat.staffregister.ui.common.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.akshat.staffregister.AppContainer
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.data.repository.toDoc
import com.akshat.staffregister.domain.BillDoc
import com.akshat.staffregister.domain.BillEditRules
import com.akshat.staffregister.domain.model.BillStatus
import com.akshat.staffregister.domain.BillOutputText
import com.akshat.staffregister.domain.OutputAction
import com.akshat.staffregister.domain.OutputMessage
import com.akshat.staffregister.ui.common.SimpleFactory
import com.akshat.staffregister.ui.common.rememberContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import com.akshat.staffregister.ui.security.expectReturn

data class BillUiState(
    val isLoading: Boolean = true,
    val doc: BillDoc? = null,
    /** The bill drawn exactly as it is saved in the gallery and (at printer size) printed. */
    val picture: Bitmap? = null,
    val missing: Boolean = false,
    val busy: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class BillViewModel(container: AppContainer, private val billId: String) : ViewModel() {
    private val repo = container.billRepository
    private val output = container.billOutput
    private val busy = MutableStateFlow(false)

    private val drawn = combine(repo.observeBill(billId), repo.observeLines(billId), container.billingSettings.state) { bill, lines, _ ->
        bill?.toDoc(lines)
    }.mapLatest { doc -> doc to doc?.let { output.picture(it) } }.flowOn(Dispatchers.Default)

    val uiState: StateFlow<BillUiState> = combine(drawn, busy) { (doc, picture), working ->
        if (doc == null) BillUiState(isLoading = false, missing = true)
        else BillUiState(isLoading = false, doc = doc, picture = picture, busy = working)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BillUiState())

    private fun work(block: suspend () -> Unit) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch { try { block() } finally { busy.value = false } }
    }

    fun cancel(onDone: (Boolean) -> Unit) = work {
        val ok = repo.cancel(billId)
        onDone(ok)
        if (ok) output.afterCancel(billId)
    }

    fun reprint(number: Int, onDone: (OutputMessage) -> Unit) = work {
        onDone(BillOutputText.afterPrint(number, output.print(billId)))
    }

    fun saveImage(doc: BillDoc, onDone: (String) -> Unit) = work {
        val result = output.saveImage(billId)
        onDone(BillOutputText.afterSave(doc.number, result, output.placeLabel(doc.date)))
    }

    fun shareFile(onDone: (File?) -> Unit) = work { onDone(output.shareFile(billId)) }

    /** After an edit is saved: the gallery image is drawn again (scope 9.5); nothing is printed. */
    fun afterEdit(number: Int, onDone: (String) -> Unit) = work {
        onDone(BillOutputText.afterEdit(number, output.afterEdit(billId)))
    }
}

/**
 * One bill, drawn as it is printed (scope 9.4 and 10.2), with Reprint, Share and Save image again.
 * A bill from the last 7 days can be edited from the menu (scope 9.5); any bill can be cancelled
 * there, and then stays in the list, struck through. [startEditing] opens it straight in the editor
 * (Edit bill on the Daily Panna).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BillScreen(billId: String, onBack: () -> Unit, onOpenItems: () -> Unit = {}, startEditing: Boolean = false) {
    val context = LocalContext.current
    val container = rememberContainer()
    val vm: BillViewModel = viewModel(key = "bill-$billId", factory = SimpleFactory { BillViewModel(container, billId) })
    val state by vm.uiState.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var menu by remember { mutableStateOf(false) }
    var confirmCancel by remember { mutableStateOf(false) }
    /** Counts edits, so each one starts afresh; null while not editing. */
    var editSession by remember { mutableStateOf<Int?>(null) }
    var edits by remember { mutableStateOf(0) }
    val doc = state.doc
    val canEdit = doc != null &&
        BillEditRules.canEdit(if (doc.cancelled) BillStatus.CANCELLED else BillStatus.ACTIVE, doc.date, Dates.today())

    fun say(text: String, action: String? = null, onAction: (() -> Unit)? = null) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                text, actionLabel = action, withDismissAction = true,
                duration = if (action != null) SnackbarDuration.Long else SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) onAction?.invoke()
        }
    }

    fun reprint(d: BillDoc) {
        say("Printing bill #${d.number}…")
        vm.reprint(d.number) { m: OutputMessage ->
            if (m.action == OutputAction.RETRY_PRINT) say(m.text, "Retry") { reprint(d) } else say(m.text)
        }
    }

    var opened by rememberSaveable { mutableStateOf(!startEditing) }
    LaunchedEffect(doc != null) {
        if (doc == null || opened) return@LaunchedEffect
        opened = true
        if (canEdit) {
            edits += 1
            editSession = edits
        } else if (!doc.cancelled) {
            say("A bill more than 7 days old can't be edited.")
        }
    }

    editSession?.let { session ->
        EditBillPage(billId, session, onOpenItems) { saved ->
            editSession = null
            if (saved != null) {
                say("Bill #${saved.number} changed. Saving its image…")
                vm.afterEdit(saved.number) { message ->
                    state.doc?.let { d -> say(message, "Reprint") { reprint(d) } } ?: say(message)
                }
            }
        }
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(doc?.let { "Bill #${it.number}" } ?: "Bill") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    if (doc != null) {
                        IconButton(onClick = { reprint(doc) }, enabled = !state.busy) {
                            Icon(Icons.Default.Print, contentDescription = "Reprint")
                        }
                        IconButton(onClick = {
                            vm.shareFile { file ->
                                if (file == null) say("The bill could not be shared.") else shareImage(context, file, doc.number)
                            }
                        }, enabled = !state.busy) {
                            Icon(Icons.Default.Share, contentDescription = "Share")
                        }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = "More") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Save image again") },
                                    enabled = !state.busy,
                                    onClick = { menu = false; vm.saveImage(doc) { say(it) } }
                                )
                                if (canEdit) {
                                    DropdownMenuItem(
                                        text = { Text("Edit bill") },
                                        enabled = !state.busy,
                                        onClick = { menu = false; edits += 1; editSession = edits }
                                    )
                                }
                                if (!doc.cancelled) {
                                    DropdownMenuItem(
                                        text = { Text("Cancel bill", color = cs.error) },
                                        onClick = { menu = false; confirmCancel = true }
                                    )
                                }
                            }
                        }
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when {
                    state.missing -> Text("This bill no longer exists.", color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
                    doc != null -> {
                        state.picture?.let { picture ->
                            // The receipt as printed: white paper whatever the theme.
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(1.dp, cs.outlineVariant),
                                modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth()
                            ) {
                                Image(
                                    bitmap = picture.asImageBitmap(),
                                    contentDescription = "Bill #${doc.number}",
                                    contentScale = ContentScale.FillWidth,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                        if (doc.cancelled) {
                            Text(
                                "This bill was cancelled. It is kept here for the record.",
                                color = cs.error,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmCancel && doc != null) {
        LedgerAlertDialog(
            onDismissRequest = { confirmCancel = false },
            title = { Text("Cancel bill #${doc.number}?") },
            text = {
                Text(
                    "The bill stays in the list, struck through, and is no longer counted in the day's total. " +
                        (if (doc.creditPaise > 0) "Its entries in ${doc.customerName ?: "the customer"}'s register account are removed. " else "") +
                        (if (canEdit) "To correct it instead, use Edit bill." else "A bill more than 7 days old can't be edited: to correct it, cancel it and make a new bill.")
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmCancel = false
                    vm.cancel { ok -> say(if (ok) "Bill #${doc.number} cancelled" else "The bill could not be cancelled") }
                }) { Text("Cancel bill", color = cs.error) }
            },
            dismissButton = { TextButton(onClick = { confirmCancel = false }) { Text("Keep") } }
        )
    }
}

/** Opens the share sheet with the bill's picture (WhatsApp or anywhere else, scope 10.3). */
internal fun shareImage(context: android.content.Context, file: File, number: Int) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_SUBJECT, "Bill #$number")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.expectReturn() // the app lock lets the owner come back from the share (Phase S3)
    runCatching { context.startActivity(Intent.createChooser(send, "Share bill #$number")) }
}
