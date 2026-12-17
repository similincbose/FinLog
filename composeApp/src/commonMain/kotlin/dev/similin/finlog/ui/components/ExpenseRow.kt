package dev.similin.finlog.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import dev.similin.finlog.data.models.Expense
import dev.similin.finlog.ui.theme.MoneyRowStyle
import dev.similin.finlog.ui.theme.Spacing
import dev.similin.finlog.utils.money.MoneyFormatter

@Composable
fun ExpenseRow(
    expense: Expense,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = Spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CategoryIcon(category = expense.category)

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = expense.merchant?.takeIf { it.isNotBlank() } ?: expense.category.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = expense.category.name + expense.split?.paidBy?.let { " · ${it.name} paid" }.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = MoneyFormatter.format(expense.spent),
                style = MoneyRowStyle
            )
            if (expense.split != null) {
                Text(
                    text = "of ${MoneyFormatter.format(expense.amount)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
