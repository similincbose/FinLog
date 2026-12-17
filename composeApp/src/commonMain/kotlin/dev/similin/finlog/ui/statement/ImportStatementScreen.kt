package dev.similin.finlog.ui.statement

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.similin.finlog.data.models.Category
import dev.similin.finlog.ui.components.CategoryIcon
import dev.similin.finlog.ui.components.EmptyState
import dev.similin.finlog.ui.components.FilterChip
import dev.similin.finlog.ui.components.PrimaryButton
import dev.similin.finlog.ui.components.SectionHeader
import dev.similin.finlog.ui.components.readableWidth
import dev.similin.finlog.ui.statement.ImportStatementViewModel.Choice
import dev.similin.finlog.ui.statement.ImportStatementViewModel.Item
import dev.similin.finlog.ui.theme.MoneyRowStyle
import dev.similin.finlog.ui.theme.Spacing
import dev.similin.finlog.utils.date.asDayMonthYear
import dev.similin.finlog.utils.money.MoneyFormatter
import dev.similin.finlog.utils.statement.RowStatus
import dev.similin.finlog.utils.statement.Statement
import dev.similin.finlog.utils.statement.StatementCheck

/** Bank or card statement in, missing expenses out, with a review in between. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportStatementScreen(
    viewModel: ImportStatementViewModel,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState
    val picker = rememberStatementFilePicker(viewModel::onPicked)
    var categorising by remember { mutableStateOf<Item?>(null) }
    val statement = state.statement

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Import statement") },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        bottomBar = {
            if (statement != null) SaveBar(state, onSave = viewModel::save)
        }
    ) { padding ->
        when {
            statement != null -> Review(
                state = state,
                statement = statement,
                viewModel = viewModel,
                onCategoryClick = { categorising = it },
                modifier = Modifier.padding(padding)
            )

            state.isWorking -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }

            state.result != null -> EmptyState(
                title = "Import finished",
                message = state.result.orEmpty(),
                icon = Icons.Filled.CheckCircle,
                modifier = Modifier.padding(padding),
                primaryActionLabel = "Done",
                onPrimaryAction = onBackClick,
                secondaryActionLabel = "Import another",
                onSecondaryAction = picker::pick
            )

            else -> EmptyState(
                title = if (state.error == null) "Compare a statement with your expenses" else "Couldn't import this file",
                message = state.error ?: ("Choose a bank or credit card statement as PDF or CSV. FinLog reads it on this phone, " +
                    "shows which payments aren't logged yet, and adds only the ones you choose."),
                modifier = Modifier.padding(padding),
                primaryActionLabel = "Choose file",
                onPrimaryAction = picker::pick
            )
        }
    }

    if (state.asksPassword) {
        PasswordDialog(
            fileName = state.fileName,
            error = state.passwordError,
            onConfirm = viewModel::onPassword,
            onDismiss = viewModel::cancelPassword
        )
    }
    categorising?.let { item ->
        CategoryDialog(
            categories = state.categories,
            onSelect = {
                viewModel.setCategory(item.entry.key, it)
                categorising = null
            },
            onDismiss = { categorising = null }
        )
    }
}

@Composable
private fun Review(
    state: ImportStatementViewModel.ImportUiState,
    statement: Statement,
    viewModel: ImportStatementViewModel,
    onCategoryClick: (Item) -> Unit,
    modifier: Modifier = Modifier
) {
    var showsRecorded by remember { mutableStateOf(false) }
    var showsMoneyIn by remember { mutableStateOf(false) }
    val missing = state.items.filter { it.entry.status == RowStatus.Missing }
    val unsure = state.items.filter { it.entry.status is RowStatus.Unsure }
    val recorded = state.items.filter { it.entry.status is RowStatus.Recorded }
    val moneyIn = state.items.filter { it.entry.status == RowStatus.MoneyIn }
    val categories = state.categories.associateBy { it.id }

    LazyColumn(
        modifier = modifier.fillMaxSize().readableWidth(),
        contentPadding = PaddingValues(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        item(key = "summary") { Summary(state.fileName, statement) }

        if (missing.isNotEmpty()) {
            val allChosen = missing.all { it.choice == Choice.ADD }
            item(key = "missing") {
                SectionHeader(
                    title = "Missing from FinLog (${missing.size})",
                    actionLabel = if (allChosen) "Untick all" else "Tick all",
                    onActionClick = { viewModel.chooseAllMissing(!allChosen) }
                )
            }
            items(missing, key = { it.entry.key }) { item ->
                MissingRow(
                    item = item,
                    category = categories[item.entry.categoryId],
                    onToggle = { viewModel.choose(item.entry.key, Choice.ADD) },
                    onCategoryClick = { onCategoryClick(item) }
                )
            }
        }

        if (unsure.isNotEmpty()) {
            item(key = "unsure") { SectionHeader(title = "Not sure (${unsure.size})") }
            items(unsure, key = { it.entry.key }) { item ->
                UnsureRow(
                    item = item,
                    category = categories[item.entry.categoryId],
                    onChoose = { viewModel.choose(item.entry.key, it) },
                    onCategoryClick = { onCategoryClick(item) }
                )
            }
        }

        group("Already in FinLog", recorded, showsRecorded, onToggle = { showsRecorded = !showsRecorded }) {
            (it.entry.status as RowStatus.Recorded).label
        }
        group("Money in, not added", moneyIn, showsMoneyIn, onToggle = { showsMoneyIn = !showsMoneyIn }) { it.entry.merchant }
    }
}

private fun LazyListScope.group(
    title: String,
    group: List<Item>,
    isOpen: Boolean,
    onToggle: () -> Unit,
    label: (Item) -> String
) {
    if (group.isEmpty()) return
    item(key = title) {
        SectionHeader(title = "$title (${group.size})", actionLabel = if (isOpen) "Hide" else "Show", onActionClick = onToggle)
    }
    if (isOpen) {
        items(group, key = { it.entry.key }) { item ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Labels(label(item), item.entry.row.date.asDayMonthYear(), Modifier.weight(1f))
                Text(text = MoneyFormatter.format(item.entry.row.amount), style = MoneyRowStyle)
            }
        }
    }
}

@Composable
private fun Summary(fileName: String, statement: Statement) {
    val isPassed = statement.check is StatementCheck.Passed
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(
            text = if (statement.isCard) "Card statement" else "Bank statement",
            style = MaterialTheme.typography.titleMedium
        )
        Text(
            text = "${statement.from.asDayMonthYear()} to ${statement.to.asDayMonthYear()} · ${statement.rows.size} transactions",
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            text = fileName,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        val color = if (isPassed) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Icon(if (isPassed) Icons.Filled.CheckCircle else Icons.Filled.Warning, contentDescription = null, tint = color)
            Text(
                text = if (isPassed) "${statement.check.message}." else "${statement.check.message} Compare with the statement before ticking anything.",
                style = MaterialTheme.typography.bodyMedium,
                color = color
            )
        }
    }
}

@Composable
private fun Labels(title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(text = title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun MissingRow(item: Item, category: Category?, onToggle: () -> Unit, onCategoryClick: () -> Unit) {
    val isChosen = item.choice == Choice.ADD
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(value = isChosen, role = Role.Checkbox, onValueChange = { onToggle() }),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = isChosen,
                onCheckedChange = null,
                colors = CheckboxDefaults.colors(
                    checkedColor = MaterialTheme.colorScheme.primaryContainer,
                    checkmarkColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
            Labels(item.entry.merchant, item.entry.row.date.asDayMonthYear(), Modifier.weight(1f))
            Text(text = MoneyFormatter.format(item.entry.row.amount), style = MoneyRowStyle)
        }
        // Under the name: the checkbox and the gap beside it, less the link's own side padding
        CategoryLink(category, onCategoryClick, Modifier.padding(start = 28.dp))
    }
}

@Composable
private fun CategoryLink(category: Category?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick = onClick, modifier = modifier, contentPadding = PaddingValues(horizontal = Spacing.xs)) {
        Text(category?.name ?: "Category")
        Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UnsureRow(item: Item, category: Category?, onChoose: (Choice) -> Unit, onCategoryClick: () -> Unit) {
    val status = item.entry.status as RowStatus.Unsure
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Labels(item.entry.merchant, item.entry.row.date.asDayMonthYear(), Modifier.weight(1f))
            Text(text = MoneyFormatter.format(item.entry.row.amount), style = MoneyRowStyle)
        }
        Text(text = status.reason, style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            if (status.possible != null) {
                FilterChip(label = "Same expense", isSelected = item.choice == Choice.SAME, onClick = { onChoose(Choice.SAME) })
            }
            FilterChip(label = "Add as new", isSelected = item.choice == Choice.ADD, onClick = { onChoose(Choice.ADD) })
            if (item.choice == Choice.ADD) CategoryLink(category, onCategoryClick)
        }
    }
}

@Composable
private fun SaveBar(state: ImportStatementViewModel.ImportUiState, onSave: () -> Unit) {
    val count = state.toAdd.size
    Column(
        modifier = Modifier.fillMaxWidth().navigationBarsPadding().readableWidth().padding(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs)
    ) {
        state.error?.let {
            Text(text = it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
        PrimaryButton(onClick = onSave, enabled = !state.isWorking, modifier = Modifier.fillMaxWidth()) {
            Text(
                when {
                    state.isWorking -> "Saving…"
                    count == 0 -> "Finish without adding"
                    else -> "Add $count ${if (count == 1) "expense" else "expenses"} · ${state.total?.let { MoneyFormatter.format(it) }}"
                }
            )
        }
    }
}

@Composable
private fun PasswordDialog(fileName: String, error: String?, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("This file is locked") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text("Enter the password for $fileName. Your bank's email usually explains what it is. FinLog doesn't save it.")
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password") },
                    isError = error != null,
                    supportingText = error?.let { message -> { Text(message) } },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(password) }, enabled = password.isNotEmpty()) { Text("Open") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun CategoryDialog(categories: List<Category>, onSelect: (Long) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Category") },
        text = {
            LazyColumn {
                items(categories, key = { it.id }) { category ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onSelect(category.id) }.padding(vertical = Spacing.xs),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CategoryIcon(category = category)
                        Text(text = category.name, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
