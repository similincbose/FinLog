package dev.similin.finlog.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.similin.finlog.ui.components.EmptyState
import dev.similin.finlog.ui.components.ExpenseRow
import dev.similin.finlog.ui.components.HeroSummaryCard
import dev.similin.finlog.ui.components.PrimaryButton
import dev.similin.finlog.ui.components.ScreenTitle
import dev.similin.finlog.ui.components.SectionHeader
import dev.similin.finlog.ui.components.StatTile
import dev.similin.finlog.ui.components.readableWidth
import dev.similin.finlog.ui.components.tabBarClearance
import dev.similin.finlog.ui.statement.rememberStatementFilePicker
import dev.similin.finlog.ui.theme.Spacing
import dev.similin.finlog.utils.money.MoneyFormatter

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onAddExpenseClick: () -> Unit,
    onScanReceiptClick: () -> Unit,
    onImportStatementClick: () -> Unit,
    onSeeAllTransactionsClick: () -> Unit,
    onExpenseClick: (Long) -> Unit,
    onBalancesClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState
    val canImportStatements = rememberStatementFilePicker {}.isSupported
    val screenModifier = modifier.fillMaxSize().statusBarsPadding()

    if (state.isLoading) {
        Column(
            modifier = screenModifier,
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            CircularProgressIndicator()
        }
        return
    }

    LazyColumn(
        modifier = screenModifier.readableWidth(),
        contentPadding = PaddingValues(
            start = Spacing.md,
            end = Spacing.md,
            top = Spacing.md,
            bottom = tabBarClearance()
        ),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg)
    ) {
        item {
            ScreenTitle("FinLog")
        }

        item {
            HeroSummaryCard(
                label = "Spent this month",
                amountText = MoneyFormatter.format(state.monthTotal)
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                StatTile(
                    label = "Today",
                    value = MoneyFormatter.format(state.todayTotal),
                    modifier = Modifier.weight(1f)
                )
                StatTile(
                    label = "Top category",
                    value = state.topCategory?.name ?: "—",
                    modifier = Modifier.weight(1f)
                )
                StatTile(
                    label = "Transactions",
                    value = state.transactionCountThisMonth.toString(),
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                PrimaryButton(onClick = onAddExpenseClick, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Add Expense")
                }
                BoxWithConstraints {
                    // The longer label's width plus its icon and padding. Large text doesn't fit two to a row
                    val needed = 48.dp + 109.dp * LocalDensity.current.fontScale
                    val perRow = if (canImportStatements && (maxWidth - Spacing.sm) / 2 >= needed) 2 else 1
                    FlowRow(
                        maxItemsInEachRow = perRow,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(Spacing.xs)
                    ) {
                        SecondaryAction("Scan Receipt", Icons.Filled.DocumentScanner, onScanReceiptClick, Modifier.weight(1f))
                        if (canImportStatements) {
                            SecondaryAction("Import Statement", Icons.Filled.UploadFile, onImportStatementClick, Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        state.splits?.let { splits ->
            item {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    SectionHeader(title = "Splits", actionLabel = "Balances", onActionClick = onBalancesClick)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
                    ) {
                        StatTile(
                            label = "Owed to you",
                            value = MoneyFormatter.format(splits.owedToYou),
                            modifier = Modifier.weight(1f)
                        )
                        StatTile(
                            label = "You owe",
                            value = MoneyFormatter.format(splits.youOwe),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        item {
            // Five rows at most, kept together so they read as one list
            Column {
                SectionHeader(
                    title = "Recent",
                    actionLabel = if (state.recentExpenses.isNotEmpty()) "See all" else null,
                    onActionClick = if (state.recentExpenses.isNotEmpty()) onSeeAllTransactionsClick else null
                )
                if (state.recentExpenses.isEmpty()) {
                    EmptyState(
                        title = "No expenses yet",
                        message = "Your spending will appear here once you add your first expense."
                    )
                }
                state.recentExpenses.forEach { expense ->
                    ExpenseRow(expense = expense, onClick = { onExpenseClick(expense.id) })
                }
            }
        }
    }
}

/** Narrower sides than a plain button, so two fit a row with their labels on one line. */
@Composable
private fun SecondaryAction(label: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.size(6.dp))
        Text(text = label, maxLines = 1)
    }
}
