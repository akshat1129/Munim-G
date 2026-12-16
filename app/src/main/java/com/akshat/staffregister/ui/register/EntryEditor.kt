package com.akshat.staffregister.ui.register

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.core.formatInr
import com.akshat.staffregister.data.local.RegisterEntryEntity
import com.akshat.staffregister.domain.model.RegisterEntryType
import com.akshat.staffregister.ui.ledger.DeleteTransactionDialog
import kotlin.math.abs

/** Where an entry is changed. */
enum class EditPlace { HERE, BILL, ACCOUNT }

/**
 * An entry a bill wrote is changed through the bill, and an opening balance or a set-off from the
 * party's account (they need its balance). Everything else is edited where it is listed.
 */
fun editPlace(type: RegisterEntryType, fromBill: Boolean): EditPlace = when {
    fromBill -> EditPlace.BILL
    type == RegisterEntryType.OPENING_BALANCE || type == RegisterEntryType.SET_OFF -> EditPlace.ACCOUNT
    else -> EditPlace.HERE
}

/**
 * Editing one entry ([EditPlace.HERE]), shared by the Daily Panna and the carry-over list: the entry
 * form (or, for a discount, its own dialog), Delete with its question, and anything that was refused.
 * Nothing is open while [entry] is null.
 */
@Composable
fun EntryEditor(vm: DailyPageViewModel, entry: RegisterEntryEntity?, onClose: () -> Unit, showUndo: (String, () -> Unit) -> Unit) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf<RegisterEntryEntity?>(null) }

    if (entry != null && entry.type == RegisterEntryType.DISCOUNT) {
        DiscountDialog(
            amountPaise = abs(entry.signedAmountPaise),
            note = entry.note,
            paymentDate = entry.entryDate.takeIf { entry.pairedEntryId != null },
            onDismiss = onClose,
            onDelete = { onClose(); confirmDelete = entry },
            onSubmit = { amount, note ->
                vm.updateDiscount(entry, amount, note) { previous -> if (previous != null) showUndo("Discount updated") { vm.revert(previous) } }
                onClose()
            }
        )
    } else if (entry != null) {
        RegisterEntryForm(
            title = "Edit entry",
            parties = state.parties,
            recentIds = state.recentIds,
            initialDate = entry.entryDate,
            rememberedMoney = vm.lastChoiceMoney,
            origin = null,
            editing = entry,
            allowAddAnother = false,
            onRememberChoice = { vm.lastChoiceMoney = it },
            onCreateParty = { draft, opening, linkTo, onAdded -> vm.addParty(draft, opening, linkTo, onAdded) },
            onDelete = { onClose(); confirmDelete = entry },
            onDismiss = onClose,
            loadLines = { vm.clearingLines(it) },
            onSubmit = { draft, _, _ ->
                vm.update(entry.id, draft) { previous -> if (previous != null) showUndo("Entry updated") { vm.revert(previous) } }
                onClose()
            }
        )
    }

    confirmDelete?.let { e ->
        val name = state.parties.firstOrNull { it.id == e.partyId }?.name ?: e.oneOffName ?: ""
        DeleteTransactionDialog(
            text = "Delete the ${e.type.label().lowercase()} of ${formatInr(abs(e.signedAmountPaise))} for $name " +
                "dated ${Dates.shortDisplay(e.entryDate)}?",
            onDismiss = { confirmDelete = null },
            onConfirm = {
                vm.delete(e.id, settled = e.settledToday) { removed -> if (removed.isNotEmpty()) showUndo("Entry deleted") { vm.restore(removed) } }
                confirmDelete = null
            }
        )
    }

    val notice by vm.notice.collectAsStateWithLifecycle()
    notice?.let { NoticeDialog(it, onDismiss = vm::clearNotice) }
}
