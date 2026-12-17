package dev.similin.finlog.ui.expensedetail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.similin.finlog.data.models.BillDebt
import dev.similin.finlog.data.models.Money
import dev.similin.finlog.data.models.formatQuantity
import dev.similin.finlog.ui.components.CategoryIcon
import dev.similin.finlog.ui.components.OneLineText
import dev.similin.finlog.ui.components.SectionHeader
import dev.similin.finlog.ui.components.formContent
import dev.similin.finlog.ui.theme.MoneyDisplayStyle
import dev.similin.finlog.ui.theme.Spacing
import dev.similin.finlog.utils.date.asDayMonthYear
import dev.similin.finlog.utils.date.asRelativeLabel
import dev.similin.finlog.utils.money.MoneyFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpenseDetailScreen(
    viewModel: ExpenseDetailViewModel,
    onBackClick: () -> Unit,
    onEditClick: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var settling by remember { mutableStateOf<BillDebt?>(null) }

    LaunchedEffect(state.isDeleted) {
        if (state.isDeleted) onBackClick()
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Expense") },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    state.expense?.let { expense ->
                        IconButton(onClick = { onEditClick(expense.id) }) {
                            Icon(Icons.Filled.Edit, contentDescription = "Edit")
                        }
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete")
                        }
                    }
                }
            )
        }
    ) { padding ->
        val expense = state.expense

        if (state.isLoading || expense == null) {
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier.formContent(padding),
            verticalArrangement = Arrangement.spacedBy(Spacing.lg)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                CategoryIcon(category = expense.category, size = 56.dp)
                Text(
                    text = expense.merchant?.takeIf { it.isNotBlank() } ?: expense.category.name,
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center
                )
                OneLineText(
                    text = MoneyFormatter.format(expense.amount),
                    style = MoneyDisplayStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                    minSize = 24.sp
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                DetailRow(label = "Category", value = expense.category.name)
                DetailRow(label = "Payment method", value = expense.paymentMethod.name)
                DetailRow(label = "Date", value = expense.date.asDayMonthYear())
                if (!expense.notes.isNullOrBlank()) {
                    DetailRow(label = "Notes", value = expense.notes)
                }
                if (expense.subtotal != null) {
                    DetailRow(label = "Subtotal", value = MoneyFormatter.format(expense.subtotal))
                }
                if (expense.tax != null) {
                    DetailRow(label = "Tax", value = MoneyFormatter.format(expense.tax))
                }
                if (expense.discount != null) {
                    DetailRow(label = "Discount", value = MoneyFormatter.format(expense.discount))
                }
                if (expense.receiptNumber != null) {
                    DetailRow(label = "Receipt no.", value = expense.receiptNumber)
                }
            }

            // Payments stay visible even if the split was switched off after them
            if (expense.split != null || state.debts.isNotEmpty()) {
                HorizontalDivider()
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    SectionHeader("Split")
                    expense.split?.let { split ->
                        DetailRow(label = "Paid by", value = split.paidBy?.name ?: "You")
                        DetailRow(label = "Your share", value = MoneyFormatter.format(split.myShare))
                        split.shares.forEach { DetailRow(label = it.person.name, value = MoneyFormatter.format(it.share)) }
                    }
                    state.debts.forEach { debt ->
                        DebtRow(debt, onSettle = { settling = debt }, onUndo = { viewModel.undoSettle(debt) })
                    }
                }
            }

            if (expense.lineItems.isNotEmpty()) {
                HorizontalDivider()
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    SectionHeader("Items")
                    expense.lineItems.forEach { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(text = item.name, style = MaterialTheme.typography.bodyMedium)
                                if (item.quantity != null) {
                                    val quantity = formatQuantity(item.quantity)
                                    Text(
                                        text = item.unitPrice?.let { "$quantity × ${MoneyFormatter.format(it)}" } ?: "Qty $quantity",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (item.total != null) {
                                Text(text = MoneyFormatter.format(item.total), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        }
    }

    settling?.let { debt ->
        SettleBillDialog(
            debt = debt,
            balanceAfter = viewModel.balanceAfter(debt),
            onConfirm = {
                settling = null
                viewModel.settle(debt)
            },
            onDismiss = { settling = null }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete expense?") },
            text = {
                val alsoLost = if (state.debts.any { it.settlements.isNotEmpty() }) " Payments settled on it are removed too." else ""
                Text("This can't be undone.$alsoLost")
            },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    viewModel.delete()
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

/** What is still owed for this bill with a way to settle it, or when it was settled with a way back. */
@Composable
private fun DebtRow(debt: BillDebt, onSettle: () -> Unit, onUndo: () -> Unit) {
    val isSettled = debt.remaining.isZero
    val lastPaid = debt.settlements.firstOrNull()?.date?.asRelativeLabel()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (isSettled) "Settled with ${debt.person.name}" else describeDebt(debt.person.name, debt.remaining),
                style = MaterialTheme.typography.bodyLarge
            )
            if (lastPaid != null) {
                Text(
                    text = if (isSettled) lastPaid else "Partly settled · $lastPaid",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (debt.settlements.isNotEmpty()) TextButton(onClick = onUndo) { Text("Undo") }
        if (!isSettled) OutlinedButton(onClick = onSettle) { Text("Settle") }
    }
}

@Composable
private fun SettleBillDialog(debt: BillDebt, balanceAfter: Money, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val name = debt.person.name
    val amount = MoneyFormatter.format(debt.remaining.absolute())
    // Paying more than is owed overall usually means this was already recorded under Balances
    val turnsAround = !balanceAfter.isZero && balanceAfter.isNegative != debt.remaining.isNegative

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (debt.remaining.isNegative) "You paid $name $amount?" else "$name paid you $amount?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text("This only records the payment. FinLog doesn't move any money, and it won't count as spending.")
                if (turnsAround) {
                    Text("Overall, this will leave: ${describeDebt(name, balanceAfter)}. Cancel if you already recorded this payment under Balances.")
                }
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Record") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

private fun describeDebt(name: String, amount: Money): String {
    val formatted = MoneyFormatter.format(amount.absolute())
    return if (amount.isNegative) "You owe $name $formatted" else "$name owes you $formatted"
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
    }
}
