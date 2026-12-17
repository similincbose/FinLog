package dev.similin.finlog.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.similin.finlog.data.models.CurrencyInfo
import dev.similin.finlog.data.models.Money
import dev.similin.finlog.data.models.SplitDraft
import dev.similin.finlog.ui.theme.MoneyRowStyle
import dev.similin.finlog.ui.theme.Spacing
import dev.similin.finlog.utils.money.MoneyFormatter

/** The "Split this expense" part of an expense form. Off, it is a single row. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SplitSection(
    draft: SplitDraft,
    amountText: String,
    currencyCode: String,
    error: String?,
    onChange: (SplitDraft) -> Unit,
    /** Returns why the name can't be used, or null once the person is added. */
    onAddPerson: (String) -> String?,
    modifier: Modifier = Modifier
) {
    var isAddingPerson by remember { mutableStateOf(false) }
    val amount = Money.fromInput(amountText, currencyCode)?.takeUnless { it.isZero }
    val choices: List<Pair<Long?, String>> = listOf(null to "You") + draft.onBill.map { it.id to it.name }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(value = draft.isOn, role = Role.Switch) { on ->
                    onChange(draft.turnedOn(on))
                    if (on && draft.people.isEmpty()) isAddingPerson = true
                }
                .padding(vertical = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Split this expense",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f)
            )
            Switch(checked = draft.isOn, onCheckedChange = null)
        }

        if (draft.isOn) {
            Text(text = "Paid by", style = MaterialTheme.typography.bodyMedium)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                choices.forEach { (id, name) ->
                    FilterChip(label = name, isSelected = draft.paidBy == id, onClick = { onChange(draft.copy(paidBy = id)) })
                }
            }

            Text(text = "Shared by", style = MaterialTheme.typography.bodyMedium)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                choices.forEach { (id, name) ->
                    FilterChip(label = name, isSelected = id in draft.sharers, onClick = { onChange(draft.toggled(id)) })
                }
                FilterChip(label = "+ Add person", isSelected = false, onClick = { isAddingPerson = true })
            }

            if (draft.suggestions.isNotEmpty()) {
                Text(text = "Add someone from before", style = MaterialTheme.typography.bodyMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs)
                ) {
                    draft.suggestions.forEach { person ->
                        FilterChip(label = "+ ${person.name}", isSelected = false, onClick = { onChange(draft.toggled(person.id)) })
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                FilterChip(
                    label = "Equally",
                    isSelected = !draft.isCustom,
                    onClick = { onChange(draft.customised(false, amount)) }
                )
                FilterChip(
                    label = "Custom amounts",
                    isSelected = draft.isCustom,
                    onClick = { if (!draft.isCustom) onChange(draft.customised(true, amount)) }
                )
            }

            val equalShares = amount?.let(draft::equalShares).orEmpty()
            choices.filter { it.first in draft.sharers }.forEach { (id, name) ->
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(text = name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    if (draft.isCustom) {
                        OutlinedTextField(
                            value = draft.customTexts[id].orEmpty(),
                            onValueChange = {
                                val text = sanitizeMoney(it, CurrencyInfo.decimalDigits(currencyCode))
                                onChange(draft.copy(customTexts = draft.customTexts + (id to text)))
                            },
                            prefix = { Text(CurrencyInfo.symbolFor(currencyCode)) },
                            placeholder = { Text("0") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.width(150.dp)
                        )
                    } else {
                        Text(
                            text = equalShares[id]?.let { MoneyFormatter.format(it) } ?: "—",
                            style = MoneyRowStyle
                        )
                    }
                }
            }

            if (draft.isCustom && amount != null && error == null) {
                val left = draft.unassigned(amount)
                if (!left.isZero) {
                    Text(
                        text = if (left.isNegative) {
                            "${MoneyFormatter.format(left.absolute())} too much"
                        } else {
                            "${MoneyFormatter.format(left)} still to assign"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (error != null) {
                Text(text = error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
        }
    }

    if (isAddingPerson) {
        PersonNameDialog(
            title = "Add person",
            initialName = "",
            onSave = onAddPerson,
            onDismiss = {
                isAddingPerson = false
                // Backing out with nobody to split with leaves nothing to switch on
                if (draft.people.isEmpty()) onChange(draft.turnedOn(false))
            },
            onSaved = { isAddingPerson = false }
        )
    }
}
