package dev.similin.finlog.ui.people

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import dev.similin.finlog.data.models.Balance
import dev.similin.finlog.data.models.Money
import dev.similin.finlog.data.models.Person
import dev.similin.finlog.data.models.Settlement
import dev.similin.finlog.ui.components.EmptyState
import dev.similin.finlog.ui.components.MoneyInput
import dev.similin.finlog.ui.components.PersonNameDialog
import dev.similin.finlog.ui.components.SectionHeader
import dev.similin.finlog.ui.components.readableWidth
import dev.similin.finlog.ui.theme.Spacing
import dev.similin.finlog.utils.date.asRelativeLabel
import dev.similin.finlog.utils.money.MoneyFormatter

/** Who you split with, who owes whom, and settling up. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeopleScreen(
    viewModel: PeopleViewModel,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState
    val snackbarHostState = remember { SnackbarHostState() }
    var isAdding by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Person?>(null) }
    var settling by remember { mutableStateOf<Balance?>(null) }
    var removing by remember { mutableStateOf<Settlement?>(null) }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("People & splits") },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { isAdding = true }) {
                        Icon(Icons.Filled.Add, contentDescription = "Add person")
                    }
                }
            )
        }
    ) { padding ->
        when {
            state.isLoading -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }

            state.people.isEmpty() -> EmptyState(
                title = "Nobody to split with yet",
                message = "Add someone, then switch on \"Split this expense\" when you log what you shared.",
                modifier = Modifier.padding(padding),
                primaryActionLabel = "Add person",
                onPrimaryAction = { isAdding = true }
            )

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding).readableWidth(),
                contentPadding = PaddingValues(horizontal = Spacing.md, vertical = Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                items(state.people, key = { "person-${it.person.id}" }) { entry ->
                    PersonRow(
                        entry = entry,
                        onRename = { renaming = entry.person },
                        onDelete = { viewModel.delete(entry.person) },
                        onSettle = { settling = it }
                    )
                }
                if (state.settlements.isNotEmpty()) {
                    item(key = "settlements") { SectionHeader(title = "Settled up") }
                    items(state.settlements, key = { "settlement-${it.id}" }) { settlement ->
                        SettlementRow(settlement, onRemove = { removing = settlement })
                    }
                }
            }
        }
    }

    if (isAdding) {
        PersonNameDialog(
            title = "Add person",
            initialName = "",
            onSave = { viewModel.saveName(null, it) },
            onDismiss = { isAdding = false },
            onSaved = { isAdding = false }
        )
    }
    renaming?.let { person ->
        PersonNameDialog(
            title = "Rename ${person.name}",
            initialName = person.name,
            onSave = { viewModel.saveName(person.id, it) },
            onDismiss = { renaming = null },
            onSaved = { renaming = null }
        )
    }
    settling?.let { balance ->
        SettleDialog(
            balance = balance,
            onConfirm = {
                viewModel.settle(balance, it)
                settling = null
            },
            onDismiss = { settling = null }
        )
    }
    removing?.let { settlement ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove this settlement?") },
            text = { Text("${describe(settlement)} will count as not paid again.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.undo(settlement)
                    removing = null
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun PersonRow(
    entry: PeopleViewModel.PersonBalances,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onSettle: (Balance) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = entry.person.name,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onRename) {
                Icon(Icons.Filled.Edit, contentDescription = "Rename ${entry.person.name}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = "Remove ${entry.person.name}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (entry.balances.isEmpty()) {
            Text(
                text = "All settled",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        entry.balances.forEach { balance ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (balance.amount.isNegative) {
                        "You owe ${MoneyFormatter.format(balance.amount.absolute())}"
                    } else {
                        "Owes you ${MoneyFormatter.format(balance.amount)}"
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(onClick = { onSettle(balance) }) { Text("Settle up") }
            }
        }
    }
}

@Composable
private fun SettlementRow(settlement: Settlement, onRemove: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = describe(settlement), style = MaterialTheme.typography.bodyLarge)
            Text(
                text = listOfNotNull(settlement.date.asRelativeLabel(), settlement.expenseName).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        IconButton(onClick = onRemove) {
            Icon(Icons.Filled.Delete, contentDescription = "Remove settlement", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SettleDialog(balance: Balance, onConfirm: (Money) -> Unit, onDismiss: () -> Unit) {
    val currency = balance.amount.currencyCode
    var text by remember { mutableStateOf(MoneyFormatter.formatForInput(balance.amount.absolute())) }
    val paid = Money.fromInput(text, currency)?.takeUnless { it.isZero }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (balance.amount.isNegative) "You paid ${balance.person.name}" else "${balance.person.name} paid you") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                MoneyInput(text = text, onTextChange = { text = it }, currencyCode = currency)
                Text(
                    text = "This only records the payment. FinLog doesn't move any money, and it won't count as spending.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { paid?.let(onConfirm) }, enabled = paid != null) { Text("Record") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

private fun describe(settlement: Settlement): String {
    val amount = MoneyFormatter.format(settlement.received.absolute())
    return if (settlement.received.isNegative) "You paid ${settlement.person.name} $amount" else "${settlement.person.name} paid you $amount"
}
