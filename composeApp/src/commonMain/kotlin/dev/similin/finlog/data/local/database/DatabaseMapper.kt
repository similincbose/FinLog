package dev.similin.finlog.data.local.database

import kotlinx.datetime.LocalDate
import dev.similin.finlog.data.models.Category
import dev.similin.finlog.data.models.Expense
import dev.similin.finlog.data.models.ExpenseSplit
import dev.similin.finlog.data.models.LineItem
import dev.similin.finlog.data.models.Money
import dev.similin.finlog.data.models.PaymentMethod
import dev.similin.finlog.data.models.Person
import dev.similin.finlog.data.models.PersonShare
import dev.similin.finlog.database.SelectById
import dev.similin.finlog.database.SelectLargestBetween
import dev.similin.finlog.database.SelectRecent
import dev.similin.finlog.database.SelectWithDetails
import kotlin.time.Instant
import dev.similin.finlog.database.Category as CategoryRow
import dev.similin.finlog.database.Line_item as LineItemRow
import dev.similin.finlog.database.Payment_method as PaymentMethodRow

fun CategoryRow.toDomain() = Category(
    id = id,
    name = name,
    iconKey = icon_key,
    colorHex = color_hex,
    sortOrder = sort_order,
    isDefault = is_default != 0L
)

fun PaymentMethodRow.toDomain() = PaymentMethod(
    id = id,
    name = name,
    sortOrder = sort_order,
    isDefault = is_default != 0L
)

fun LineItemRow.toDomain(currencyCode: String) = LineItem(
    id = id,
    name = name,
    quantity = quantity,
    unitPrice = unit_price_minor_units?.let { Money(it, currencyCode) },
    total = total_minor_units?.let { Money(it, currencyCode) }
)

fun SelectWithDetails.toDomain(lineItems: List<LineItem>): Expense = buildExpense(
    id = expense_id,
    amountMinorUnits = expense_amount_minor_units,
    currencyCode = expense_currency_code,
    merchant = expense_merchant,
    notes = expense_notes,
    date = expense_date,
    receiptImagePath = expense_receipt_image_path,
    subtotalMinorUnits = expense_subtotal_minor_units,
    taxMinorUnits = expense_tax_minor_units,
    discountMinorUnits = expense_discount_minor_units,
    receiptNumber = expense_receipt_number,
    needsReview = expense_needs_review,
    createdAt = expense_created_at,
    updatedAt = expense_updated_at,
    paidByPersonId = expense_paid_by_person_id,
    payerName = payer_name,
    myShareMinorUnits = expense_my_share_minor_units,
    categoryId = category_id,
    categoryName = category_name,
    categoryIconKey = category_icon_key,
    categoryColorHex = category_color_hex,
    categorySortOrder = category_sort_order,
    categoryIsDefault = category_is_default,
    paymentMethodId = payment_method_id,
    paymentMethodName = payment_method_name,
    paymentMethodSortOrder = payment_method_sort_order,
    paymentMethodIsDefault = payment_method_is_default,
    lineItems = lineItems
)

fun SelectRecent.toDomain(lineItems: List<LineItem>): Expense = buildExpense(
    id = expense_id,
    amountMinorUnits = expense_amount_minor_units,
    currencyCode = expense_currency_code,
    merchant = expense_merchant,
    notes = expense_notes,
    date = expense_date,
    receiptImagePath = expense_receipt_image_path,
    subtotalMinorUnits = expense_subtotal_minor_units,
    taxMinorUnits = expense_tax_minor_units,
    discountMinorUnits = expense_discount_minor_units,
    receiptNumber = expense_receipt_number,
    needsReview = expense_needs_review,
    createdAt = expense_created_at,
    updatedAt = expense_updated_at,
    paidByPersonId = expense_paid_by_person_id,
    payerName = payer_name,
    myShareMinorUnits = expense_my_share_minor_units,
    categoryId = category_id,
    categoryName = category_name,
    categoryIconKey = category_icon_key,
    categoryColorHex = category_color_hex,
    categorySortOrder = category_sort_order,
    categoryIsDefault = category_is_default,
    paymentMethodId = payment_method_id,
    paymentMethodName = payment_method_name,
    paymentMethodSortOrder = payment_method_sort_order,
    paymentMethodIsDefault = payment_method_is_default,
    lineItems = lineItems
)

fun SelectLargestBetween.toDomain(lineItems: List<LineItem>): Expense = buildExpense(
    id = expense_id,
    amountMinorUnits = expense_amount_minor_units,
    currencyCode = expense_currency_code,
    merchant = expense_merchant,
    notes = expense_notes,
    date = expense_date,
    receiptImagePath = expense_receipt_image_path,
    subtotalMinorUnits = expense_subtotal_minor_units,
    taxMinorUnits = expense_tax_minor_units,
    discountMinorUnits = expense_discount_minor_units,
    receiptNumber = expense_receipt_number,
    needsReview = expense_needs_review,
    createdAt = expense_created_at,
    updatedAt = expense_updated_at,
    paidByPersonId = expense_paid_by_person_id,
    payerName = payer_name,
    myShareMinorUnits = expense_my_share_minor_units,
    categoryId = category_id,
    categoryName = category_name,
    categoryIconKey = category_icon_key,
    categoryColorHex = category_color_hex,
    categorySortOrder = category_sort_order,
    categoryIsDefault = category_is_default,
    paymentMethodId = payment_method_id,
    paymentMethodName = payment_method_name,
    paymentMethodSortOrder = payment_method_sort_order,
    paymentMethodIsDefault = payment_method_is_default,
    lineItems = lineItems
)

fun SelectById.toDomain(lineItems: List<LineItem>, shares: List<PersonShare>): Expense = buildExpense(
    id = expense_id,
    amountMinorUnits = expense_amount_minor_units,
    currencyCode = expense_currency_code,
    merchant = expense_merchant,
    notes = expense_notes,
    date = expense_date,
    receiptImagePath = expense_receipt_image_path,
    subtotalMinorUnits = expense_subtotal_minor_units,
    taxMinorUnits = expense_tax_minor_units,
    discountMinorUnits = expense_discount_minor_units,
    receiptNumber = expense_receipt_number,
    needsReview = expense_needs_review,
    createdAt = expense_created_at,
    updatedAt = expense_updated_at,
    paidByPersonId = expense_paid_by_person_id,
    payerName = payer_name,
    myShareMinorUnits = expense_my_share_minor_units,
    categoryId = category_id,
    categoryName = category_name,
    categoryIconKey = category_icon_key,
    categoryColorHex = category_color_hex,
    categorySortOrder = category_sort_order,
    categoryIsDefault = category_is_default,
    paymentMethodId = payment_method_id,
    paymentMethodName = payment_method_name,
    paymentMethodSortOrder = payment_method_sort_order,
    paymentMethodIsDefault = payment_method_is_default,
    lineItems = lineItems,
    shares = shares
)

/**
 * selectWithDetails and selectById select the exact same aliased columns, so
 * SQLDelight generates two structurally identical but unrelated row classes.
 * Both toDomain() overloads funnel through here instead of duplicating the
 * field-by-field construction twice.
 */
private fun buildExpense(
    id: Long,
    amountMinorUnits: Long,
    currencyCode: String,
    merchant: String?,
    notes: String?,
    date: String,
    receiptImagePath: String?,
    subtotalMinorUnits: Long?,
    taxMinorUnits: Long?,
    discountMinorUnits: Long?,
    receiptNumber: String?,
    needsReview: Long,
    createdAt: Long,
    updatedAt: Long,
    paidByPersonId: Long?,
    payerName: String?,
    myShareMinorUnits: Long?,
    categoryId: Long,
    categoryName: String,
    categoryIconKey: String,
    categoryColorHex: String,
    categorySortOrder: Long,
    categoryIsDefault: Long,
    paymentMethodId: Long,
    paymentMethodName: String,
    paymentMethodSortOrder: Long,
    paymentMethodIsDefault: Long,
    lineItems: List<LineItem>,
    shares: List<PersonShare> = emptyList()
) = Expense(
    id = id,
    amount = Money(amountMinorUnits, currencyCode),
    category = Category(
        id = categoryId,
        name = categoryName,
        iconKey = categoryIconKey,
        colorHex = categoryColorHex,
        sortOrder = categorySortOrder,
        isDefault = categoryIsDefault != 0L
    ),
    paymentMethod = PaymentMethod(
        id = paymentMethodId,
        name = paymentMethodName,
        sortOrder = paymentMethodSortOrder,
        isDefault = paymentMethodIsDefault != 0L
    ),
    merchant = merchant,
    notes = notes,
    date = LocalDate.parse(date),
    receiptImagePath = receiptImagePath,
    subtotal = subtotalMinorUnits?.let { Money(it, currencyCode) },
    tax = taxMinorUnits?.let { Money(it, currencyCode) },
    discount = discountMinorUnits?.let { Money(it, currencyCode) },
    receiptNumber = receiptNumber,
    needsReview = needsReview != 0L,
    lineItems = lineItems,
    createdAt = Instant.fromEpochMilliseconds(createdAt),
    updatedAt = Instant.fromEpochMilliseconds(updatedAt),
    split = myShareMinorUnits?.let {
        ExpenseSplit(
            paidBy = if (paidByPersonId != null && payerName != null) Person(paidByPersonId, payerName) else null,
            myShare = Money(it, currencyCode),
            shares = shares
        )
    }
)
