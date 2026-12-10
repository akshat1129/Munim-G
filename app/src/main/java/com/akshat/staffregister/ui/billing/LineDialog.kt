package com.akshat.staffregister.ui.billing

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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import com.akshat.staffregister.ui.common.Button
import androidx.compose.material3.FilledTonalIconButton
import com.akshat.staffregister.ui.common.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import com.akshat.staffregister.ui.common.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.akshat.staffregister.core.formatInr
import com.akshat.staffregister.core.formatInrExact
import com.akshat.staffregister.core.paiseToInput
import com.akshat.staffregister.core.parseRupeesToPaise
import com.akshat.staffregister.domain.BillLabels
import com.akshat.staffregister.domain.BillMath
import com.akshat.staffregister.domain.CartLine
import com.akshat.staffregister.domain.CatalogueRules
import com.akshat.staffregister.domain.LineError
import com.akshat.staffregister.domain.LineInput
import com.akshat.staffregister.domain.model.PricingUnit
import com.akshat.staffregister.ui.common.GrowInDialog
import androidx.compose.runtime.saveable.rememberSaveable

/** What the line dialog is for: an item from the list, or a line already in the cart. */
data class LineTarget(
    val itemId: String?,
    val name: String,
    val unit: PricingUnit,
    val packLabel: String?,
    val listPricePaise: Long,
    /** Set when changing a cart line. */
    val existing: CartLine? = null,
    val index: Int = -1
)

private fun PricingUnit.smallUnit() = if (this == PricingUnit.LITRE) "ml" else "g"
private fun PricingUnit.bigUnit() = if (this == PricingUnit.LITRE) "litre" else "kg"

private fun LineError.message(): String = when (this) {
    LineError.RATE_MISSING -> "Enter the rate"
    LineError.QUANTITY_MISSING -> "Enter the quantity"
    LineError.AMOUNT_MISSING -> "Enter the amount"
    LineError.TOO_SMALL -> "Too small to weigh"
    LineError.TOO_LARGE -> "That is too large"
    LineError.WHOLE_COUNT -> "Whole numbers only"
}

/** Selects the whole text, so typing replaces it. */
private fun selected(text: String) = TextFieldValue(text, TextRange(0, text.length))

/**
 * Quantity (or "₹50 worth") and rate for one cart line (scope 9.1). Loose items take grams/kg or
 * ml/litre with quick buttons, or an amount; packed items take a count. The rate starts at the
 * list price and can be changed for this bill only.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LineDialog(
    target: LineTarget,
    origin: Offset?,
    onDismiss: () -> Unit,
    onDone: (CartLine) -> Unit,
    onRemove: (() -> Unit)?
) {
    val cs = MaterialTheme.colorScheme
    val unit = target.unit
    val existing = target.existing
    // Saveable, so typed text survives the screen being rebuilt (Phase S2).
    var rateText by rememberSaveable { mutableStateOf(paiseToInput(existing?.ratePaise ?: target.listPricePaise)) }
    var byAmount by rememberSaveable { mutableStateOf(existing?.byAmount == true) }
    // Loose quantities are typed in the big unit (kg, litre) unless small (g, ml) is chosen;
    // items priced per 100 g start in grams.
    var bigUnit by rememberSaveable {
        mutableStateOf(
            when {
                existing != null && !existing.byAmount -> existing.quantityMilli >= 1000
                else -> unit != PricingUnit.HUNDRED_GRAM
            }
        )
    }
    var quantity by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(
            selected(
                when {
                    existing == null -> if (unit.isLoose) "" else "1"
                    !unit.isLoose -> BillLabels.decimal(existing.quantityMilli)
                    existing.byAmount -> ""
                    bigUnit -> BillLabels.decimal(existing.quantityMilli)
                    else -> existing.quantityMilli.toString()
                }
            )
        )
    }
    var amount by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(selected(if (existing?.byAmount == true) paiseToInput(existing.amountPaise) else ""))
    }
    var showError by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(byAmount) { awaitDialogsOpen(); runCatching { focus.requestFocus() } }

    val milliPerTyped = if (!unit.isLoose || bigUnit) 1000L else 1L
    val (line, error) = BillMath.buildLine(
        LineInput(
            itemId = target.itemId,
            itemName = target.name,
            pricingUnit = unit,
            packLabel = target.packLabel,
            ratePaise = parseRupeesToPaise(rateText),
            byAmount = byAmount,
            quantityMilli = BillMath.parseQuantity(quantity.text, milliPerTyped),
            amountPaise = parseRupeesToPaise(amount.text)
        )
    )
    fun submit() {
        if (line != null) onDone(line) else showError = true
    }
    fun setQuantityMilli(milli: Long) {
        byAmount = false
        bigUnit = milli >= 1000
        quantity = selected(if (bigUnit) BillLabels.decimal(milli) else milli.toString())
        showError = false
    }
    fun switchUnit(big: Boolean) {
        if (big == bigUnit) return
        val milli = BillMath.parseQuantity(quantity.text, milliPerTyped)
        bigUnit = big
        if (milli != null) quantity = selected(if (big) BillLabels.decimal(milli) else milli.toString())
    }

    GrowInDialog(origin = origin, onDismiss = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = cs.surfaceContainerHigh,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp)
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp)) {
                Text(target.name, style = MaterialTheme.typography.headlineSmall)
                Text(
                    formatInr(target.listPricePaise) + " " + CatalogueRules.perLabel(unit, target.packLabel),
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))

                if (unit.isLoose) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = !byAmount,
                            onClick = { byAmount = false; showError = false },
                            shape = SegmentedButtonDefaults.itemShape(0, 2)
                        ) { Text(if (unit == PricingUnit.LITRE) "Volume" else "Weight") }
                        SegmentedButton(
                            selected = byAmount,
                            onClick = { byAmount = true; showError = false },
                            shape = SegmentedButtonDefaults.itemShape(1, 2)
                        ) { Text("Amount (₹)") }
                    }
                    Spacer(Modifier.height(12.dp))
                }

                if (unit.isLoose && byAmount) {
                    OutlinedTextField(
                        value = amount,
                        onValueChange = { amount = it; showError = false },
                        label = { Text("Amount (₹)") },
                        placeholder = { Text("e.g. 50", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        isError = showError && error == LineError.AMOUNT_MISSING,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus)
                    )
                } else if (unit.isLoose) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = quantity,
                            onValueChange = { quantity = it; showError = false },
                            label = { Text("Quantity") },
                            suffix = { Text(if (bigUnit) unit.bigUnit() else unit.smallUnit()) },
                            singleLine = true,
                            isError = showError && error != null && error != LineError.RATE_MISSING,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = if (bigUnit) KeyboardType.Decimal else KeyboardType.Number,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(onDone = { submit() }),
                            modifier = Modifier.weight(1f).focusRequester(focus)
                        )
                        Spacer(Modifier.padding(start = 8.dp))
                        FilterChip(!bigUnit, { switchUnit(false) }, { Text(unit.smallUnit()) })
                        Spacer(Modifier.padding(start = 4.dp))
                        FilterChip(bigUnit, { switchUnit(true) }, { Text(unit.bigUnit()) })
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BillMath.QUICK_QUANTITIES.forEach { q ->
                            SuggestionChip(onClick = { setQuantityMilli(q) }, label = { Text(BillLabels.quick(q, unit)) })
                        }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalIconButton(onClick = {
                            val n = BillMath.parseQuantity(quantity.text, 1000) ?: 1000
                            if (n > 1000) quantity = selected(BillLabels.decimal(n - 1000))
                            showError = false
                        }) { Icon(Icons.Default.Remove, contentDescription = "One less") }
                        OutlinedTextField(
                            value = quantity,
                            onValueChange = { quantity = it; showError = false },
                            label = { Text("How many") },
                            suffix = { Text(BillLabels.quantity(1000, unit, target.packLabel).removePrefix("1 ")) },
                            singleLine = true,
                            isError = showError && error != null && error != LineError.RATE_MISSING,
                            textStyle = MaterialTheme.typography.titleMedium.copy(textAlign = TextAlign.Center),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { submit() }),
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp).focusRequester(focus)
                        )
                        FilledTonalIconButton(onClick = {
                            val n = BillMath.parseQuantity(quantity.text, 1000) ?: 0
                            quantity = selected(BillLabels.decimal(n - n % 1000 + 1000))
                            showError = false
                        }) { Icon(Icons.Default.Add, contentDescription = "One more") }
                    }
                }

                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = rateText,
                    onValueChange = { rateText = it; showError = false },
                    label = { Text("Rate (₹ " + CatalogueRules.perLabel(unit, target.packLabel) + ")") },
                    singleLine = true,
                    isError = showError && error == LineError.RATE_MISSING,
                    supportingText = {
                        val rate = parseRupeesToPaise(rateText)
                        if (rate != null && rate != target.listPricePaise) Text("For this bill only. The list price stays ${formatInr(target.listPricePaise)}.")
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.fillMaxWidth()
                )

                // What the line comes to, or why it cannot be added yet.
                Text(
                    when {
                        line != null && line.byAmount ->
                            BillLabels.quantity(line.quantityMilli, unit, target.packLabel) + " for " + formatInrExact(line.amountPaise)
                        line != null -> "Amount " + formatInrExact(line.amountPaise)
                        showError && error != null -> error.message()
                        else -> " "
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (line == null && showError) cs.error else cs.primary,
                    modifier = Modifier.padding(top = 4.dp)
                )

                Spacer(Modifier.height(16.dp))
                DialogButtons(
                    Modifier.fillMaxWidth(),
                    leading = { if (onRemove != null) TextButton(onClick = onRemove) { Text("Remove", color = cs.error) } }
                ) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Button(onClick = { submit() }) { Text(if (existing == null) "Add" else "Save") }
                }
            }
        }
    }
}
