package com.akshat.staffregister.ui.register

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.akshat.staffregister.core.formatInr
import com.akshat.staffregister.data.repository.RegisterRepository
import com.akshat.staffregister.domain.CarryOverRules
import com.akshat.staffregister.domain.SettlePlan
import com.akshat.staffregister.ui.common.LedgerAlertDialog
import com.akshat.staffregister.ui.common.TextButton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Shown when goods that were settled together with a payment cannot be changed on their own. */
const val SETTLED_TOGETHER_NOTICE =
    "Not changed: a payment is settled together with these goods. Tap Settled on the entry to take the mark off first."

/** Entries whose settled mark was just changed, for the Undo message. */
data class SettleDone(val ids: List<String>, val settled: Boolean, val name: String, val amountPaise: Long)

/**
 * Settling entries, shared by the Daily Panna and the carry-over list. An entry with nothing to
 * decide is settled at once (with Undo). When the party also has a payment (or goods) that day, or
 * the entry cannot be settled on its own, [plan] opens the question first.
 */
class SettleController(private val repo: RegisterRepository, private val scope: CoroutineScope) {
    private val _plan = MutableStateFlow<SettlePlan?>(null)
    val plan: StateFlow<SettlePlan?> = _plan

    private val _done = MutableStateFlow<SettleDone?>(null)
    val done: StateFlow<SettleDone?> = _done

    fun ask(id: String, settle: Boolean) {
        scope.launch {
            val p = repo.settlePlan(id, settle) ?: return@launch
            if (p.partners.isEmpty() && p.allowed(emptySet())) apply(p, emptySet()) else _plan.value = p
        }
    }

    fun confirm(plan: SettlePlan, ticked: Set<String>) {
        _plan.value = null
        scope.launch { apply(plan, ticked) }
    }

    fun cancel() { _plan.value = null }

    fun undo(d: SettleDone) {
        scope.launch { repo.setSettled(d.ids, !d.settled) }
    }

    fun clearDone() { _done.value = null }

    private suspend fun apply(plan: SettlePlan, ticked: Set<String>) {
        val ids = repo.setSettled(ticked + plan.item.id, plan.settle)
        if (ids.isNotEmpty()) _done.value = SettleDone(ids, plan.settle, plan.name, abs(plan.item.netPaise))
    }
}

/** The dialog and the Undo message for a [SettleController]. */
@Composable
fun SettleHost(controller: SettleController, showUndo: (String, () -> Unit) -> Unit) {
    val plan by controller.plan.collectAsStateWithLifecycle()
    val done by controller.done.collectAsStateWithLifecycle()
    LaunchedEffect(done) {
        val d = done ?: return@LaunchedEffect
        controller.clearDone()
        val what = "${d.name} · ${formatInr(d.amountPaise)}"
        showUndo(if (d.settled) "$what settled" else "$what is not settled any more") { controller.undo(d) }
    }
    plan?.let { SettleDialog(it, onDismiss = controller::cancel, onConfirm = { ticked -> controller.confirm(it, ticked) }) }
}

@Composable
private fun SettleDialog(plan: SettlePlan, onDismiss: () -> Unit, onConfirm: (Set<String>) -> Unit) {
    val cs = MaterialTheme.colorScheme
    var ticked by remember(plan) {
        mutableStateOf(
            // Taking the mark off goods takes it off their payment too, when one was settled with them.
            if (plan.settle || plan.allowed(plan.suggested)) plan.suggested else plan.partners.map { it.id }.toSet()
        )
    }
    val goods = CarryOverRules.isGoods(plan.item.type)
    val allowed = plan.allowed(ticked)
    val possible = plan.partners.isNotEmpty() || allowed
    val amount = formatInr(abs(plan.item.netPaise))
    LedgerAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (plan.settle) "Settle $amount?" else "Not settled after all?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "${plan.name} · ${plan.item.type.label()} of $amount. " + when {
                        !possible -> ""
                        plan.settle -> "It is struck off here and never goes to the register."
                        else -> "It waits on the Daily Panna again, to be carried over."
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
                if (plan.partners.isNotEmpty()) {
                    Text(
                        when {
                            !plan.settle -> "Take the mark off these too:"
                            goods -> "Was this payment for it? Tick it to settle both:"
                            else -> "What was it for? Tick it to settle both:"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                    plan.partners.forEach { p ->
                        val on = p.id in ticked
                        val toggle = { ticked = if (on) ticked - p.id else ticked + p.id }
                        Row(
                            Modifier.fillMaxWidth().clickable(onClick = toggle),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = on, onCheckedChange = { toggle() })
                            Text(
                                "${p.type.label()} · ${formatInr(abs(p.netPaise))}" + (p.note?.let { " · $it" } ?: ""),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
                settleHint(plan, ticked)?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (allowed) cs.onSurfaceVariant else cs.error,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }
            }
        },
        confirmButton = {
            if (possible) {
                TextButton(onClick = { onConfirm(ticked) }, enabled = allowed) { Text(if (plan.settle) "Settle" else "Not settled") }
            } else {
                TextButton(onClick = onDismiss) { Text("OK") }
            }
        },
        dismissButton = if (possible) { { TextButton(onClick = onDismiss) { Text("Cancel") } } } else null
    )
}

/** What the ticked choice means, or why it cannot be done; null when there is nothing to add. */
internal fun settleHint(plan: SettlePlan, ticked: Set<String>): String? {
    val net = plan.netAfter(ticked)
    val goods = CarryOverRules.isGoods(plan.item.type)
    return when {
        !CarryOverRules.netAllowed(net) && !plan.settle ->
            "The payment settled with it must come off too, or that money would be in neither place."
        !CarryOverRules.netAllowed(net) && ticked.isEmpty() && !goods ->
            "A payment can be settled only together with goods of the same day. For older goods, carry it over, " +
                "so it comes off the balance in the register."
        !CarryOverRules.netAllowed(net) ->
            "The payment is ${formatInr(-net)} more than the goods. That part must reach the register, so carry both over instead."
        plan.settle && goods && ticked.isEmpty() -> "Counted as paid in full today. An unticked payment is carried over on its own."
        plan.settle && net > 0 && plan.settledNetPaise == 0L -> "The other ${formatInr(net)} is counted as paid today too."
        else -> null
    }
}
