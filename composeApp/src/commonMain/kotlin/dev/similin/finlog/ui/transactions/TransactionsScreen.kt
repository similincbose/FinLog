package dev.similin.finlog.ui.transactions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.similin.finlog.data.models.Expense
import dev.similin.finlog.ui.components.EmptyState
import dev.similin.finlog.ui.components.ExpenseRow
import dev.similin.finlog.ui.components.FilterChip
import dev.similin.finlog.ui.components.ScreenTitle
import dev.similin.finlog.ui.components.readableWidth
import dev.similin.finlog.ui.components.tabBarClearance
import dev.similin.finlog.ui.theme.Spacing
import dev.similin.finlog.utils.date.asRelativeLabel

@Composable
fun TransactionsScreen(
    viewModel: TransactionsViewModel,
    onExpenseClick: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState

    Column(modifier = modifier.fillMaxSize().statusBarsPadding().imePadding().readableWidth()) {
        ScreenTitle(
            text = "Transactions",
            modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.md)
        )

        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = viewModel::onSearchQueryChange,
            placeholder = { Text("Search merchant or notes") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.md)
        )

        if (state.categories.isNotEmpty() || state.paymentMethods.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = Spacing.md, vertical = Spacing.xxs),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                items(state.categories, key = { "category-${it.id}" }, contentType = { "filter" }) { category ->
                    FilterChip(
                        label = category.name,
                        isSelected = state.selectedCategoryId == category.id,
                        onClick = { viewModel.onCategoryFilterSelected(category.id) },
                        role = Role.Checkbox
                    )
                }
                items(state.paymentMethods, key = { "payment-${it.id}" }, contentType = { "filter" }) { method ->
                    FilterChip(
                        label = method.name,
                        isSelected = state.selectedPaymentMethodId == method.id,
                        onClick = { viewModel.onPaymentMethodFilterSelected(method.id) },
                        role = Role.Checkbox
                    )
                }
            }
        }

        if (!state.isLoading && state.expenses.isEmpty()) {
            EmptyState(
                title = if (state.hasActiveFilters || state.searchQuery.isNotBlank()) "No matches" else "No expenses yet",
                message = if (state.hasActiveFilters || state.searchQuery.isNotBlank())
                    "No expenses match your filters."
                else
                    "Your spending will appear here once you add your first expense.",
                modifier = Modifier.fillMaxSize()
            )
            return@Column
        }

        val grouped = remember(state.expenses) { state.expenses.groupBy { it.date } }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Spacing.md, end = Spacing.md, top = Spacing.xs, bottom = tabBarClearance())
        ) {
            grouped.forEach { (date, expensesForDate) ->
                item(key = "header-$date", contentType = "date") {
                    Text(
                        text = date.asRelativeLabel(),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = Spacing.sm, bottom = Spacing.xxs).semantics { heading() }
                    )
                }
                items(expensesForDate, key = { it.id }, contentType = { "expense" }) { expense: Expense ->
                    ExpenseRow(expense = expense, onClick = { onExpenseClick(expense.id) })
                }
            }
        }
    }
}
