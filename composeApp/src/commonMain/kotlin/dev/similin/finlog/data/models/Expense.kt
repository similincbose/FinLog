package dev.similin.finlog.data.models

import kotlinx.datetime.LocalDate
import kotlin.time.Instant

data class Expense(
    val id: Long,
    val amount: Money,
    val category: Category,
    val paymentMethod: PaymentMethod,
    val merchant: String?,
    val notes: String?,
    val date: LocalDate,
    val receiptImagePath: String?,
    val subtotal: Money?,
    val tax: Money?,
    val discount: Money?,
    val receiptNumber: String?,
    /** Set when this expense came from a receipt scan whose extraction looked uncertain. */
    val needsReview: Boolean,
    val lineItems: List<LineItem>,
    val createdAt: Instant,
    val updatedAt: Instant,
    /** Null when the whole expense is yours. */
    val split: ExpenseSplit? = null
) {
    /** What this cost you, which is what every total counts: your share when split, else all of it. */
    val spent: Money get() = split?.myShare ?: amount
}

data class LineItem(
    val id: Long,
    val name: String,
    val quantity: Double?,
    val unitPrice: Money?,
    val total: Money?
)

/** "2" or "0.5": a quantity without a pointless ".0". */
fun formatQuantity(quantity: Double): String =
    if (quantity % 1.0 == 0.0) quantity.toLong().toString() else quantity.toString()

/**
 * What the Add/Edit Expense and Receipt Review screens hand to the repository.
 * A plain parameter list would run past a dozen positional values here, so this
 * groups them the way the screens themselves think about a draft expense.
 */
data class ExpenseInput(
    val amount: Money,
    val categoryId: Long,
    val paymentMethodId: Long,
    val merchant: String?,
    val notes: String?,
    val date: LocalDate,
    val receiptImagePath: String? = null,
    val subtotal: Money? = null,
    val tax: Money? = null,
    val discount: Money? = null,
    val receiptNumber: String? = null,
    val needsReview: Boolean = false,
    val lineItems: List<LineItemInput> = emptyList(),
    val split: SplitInput? = null
)

data class LineItemInput(
    val name: String,
    val quantity: Double?,
    val unitPrice: Money?,
    val total: Money?
)
