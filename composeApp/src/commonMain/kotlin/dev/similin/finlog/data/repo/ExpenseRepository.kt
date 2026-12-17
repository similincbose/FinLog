package dev.similin.finlog.data.repo

import kotlinx.datetime.LocalDate
import dev.similin.finlog.data.local.database.toDomain
import dev.similin.finlog.data.models.Expense
import dev.similin.finlog.data.models.ExpenseInput
import dev.similin.finlog.data.models.LineItem
import dev.similin.finlog.data.models.Money
import dev.similin.finlog.data.models.Person
import dev.similin.finlog.data.models.PersonShare
import dev.similin.finlog.database.FinlogDatabase
import kotlin.time.Clock

class ExpenseRepository(private val database: FinlogDatabase) {

    private val expenseQueries = database.expenseQueries
    private val lineItemQueries = database.lineItemQueries
    private val splitQueries = database.expenseSplitQueries

    /**
     * Transaction list query. All filters are optional - a null value in any of
     * them is a no-op in the underlying SQL rather than a separate query per
     * filter combination.
     */
    suspend fun getFiltered(
        searchQuery: String? = null,
        categoryId: Long? = null,
        paymentMethodId: Long? = null,
        dateFrom: LocalDate? = null,
        dateTo: LocalDate? = null
    ): List<Expense> = expenseQueries.selectWithDetails(
        searchQuery = searchQuery?.takeIf { it.isNotBlank() },
        categoryId = categoryId,
        paymentMethodId = paymentMethodId,
        dateFrom = dateFrom?.toString(),
        dateTo = dateTo?.toString()
    ).executeAsList().map { it.toDomain(lineItems = emptyList()) }

    suspend fun getRecent(limit: Long): List<Expense> =
        expenseQueries.selectRecent(limit).executeAsList().map { it.toDomain(lineItems = emptyList()) }

    suspend fun getById(id: Long): Expense? {
        val row = expenseQueries.selectById(id).executeAsOneOrNull() ?: return null
        val items = lineItemQueries.selectByExpenseId(id).executeAsList()
            .map { it.toDomain(currencyCode = row.expense_currency_code) }
        val shares = splitQueries.selectByExpenseId(id).executeAsList().map {
            PersonShare(Person(it.person_id, it.person_name), Money(it.share_minor_units, row.expense_currency_code))
        }
        return row.toDomain(lineItems = items, shares = shares)
    }

    suspend fun add(input: ExpenseInput): Long = insert(input)

    private fun insert(input: ExpenseInput): Long = database.transactionWithResult {
        val now = Clock.System.now().toEpochMilliseconds()
        expenseQueries.insert(
            amount_minor_units = input.amount.minorUnits,
            currency_code = input.amount.currencyCode,
            category_id = input.categoryId,
            payment_method_id = input.paymentMethodId,
            merchant = input.merchant?.takeIf { it.isNotBlank() },
            notes = input.notes?.takeIf { it.isNotBlank() },
            expense_date = input.date.toString(),
            receipt_image_path = input.receiptImagePath,
            subtotal_minor_units = input.subtotal?.minorUnits,
            tax_minor_units = input.tax?.minorUnits,
            discount_minor_units = input.discount?.minorUnits,
            receipt_number = input.receiptNumber,
            needs_review = if (input.needsReview) 1L else 0L,
            created_at = now,
            updated_at = now,
            paid_by_person_id = input.split?.paidByPersonId,
            my_share_minor_units = input.split?.myShare?.minorUnits
        )
        val id = expenseQueries.lastInsertRowId().executeAsOne()
        insertLineItems(id, input)
        insertShares(id, input)
        id
    }

    /** Statement row key to the expense it is recorded as. */
    suspend fun getStatementLinks(): Map<String, Long> =
        database.statementLinkQueries.selectAll().executeAsList().associate { it.row_key to it.expense_id }

    /** Adds [new] and remembers [matched], both by statement row key. Either all of it is saved or none. */
    suspend fun importStatement(new: Map<String, ExpenseInput>, matched: Map<String, Long>) = database.transaction {
        matched.forEach { (key, expenseId) -> database.statementLinkQueries.insert(key, expenseId) }
        new.forEach { (key, input) -> database.statementLinkQueries.insert(key, insert(input)) }
    }

    suspend fun update(id: Long, input: ExpenseInput) = database.transaction {
        expenseQueries.update(
            amount_minor_units = input.amount.minorUnits,
            currency_code = input.amount.currencyCode,
            category_id = input.categoryId,
            payment_method_id = input.paymentMethodId,
            merchant = input.merchant?.takeIf { it.isNotBlank() },
            notes = input.notes?.takeIf { it.isNotBlank() },
            expense_date = input.date.toString(),
            receipt_image_path = input.receiptImagePath,
            subtotal_minor_units = input.subtotal?.minorUnits,
            tax_minor_units = input.tax?.minorUnits,
            discount_minor_units = input.discount?.minorUnits,
            receipt_number = input.receiptNumber,
            needs_review = if (input.needsReview) 1L else 0L,
            updated_at = Clock.System.now().toEpochMilliseconds(),
            paid_by_person_id = input.split?.paidByPersonId,
            my_share_minor_units = input.split?.myShare?.minorUnits,
            id = id
        )
        lineItemQueries.deleteByExpenseId(id)
        insertLineItems(id, input)
        splitQueries.deleteByExpenseId(id)
        insertShares(id, input)
    }

    /** Takes its items, shares and settlements along explicitly: SQLite's cascade is off by default on Android. */
    suspend fun delete(id: Long) = database.transaction {
        lineItemQueries.deleteByExpenseId(id)
        splitQueries.deleteByExpenseId(id)
        database.settlementQueries.deleteByExpenseId(id)
        database.statementLinkQueries.deleteByExpenseId(id)
        expenseQueries.deleteById(id)
    }

    private fun insertShares(expenseId: Long, input: ExpenseInput) {
        input.split?.shares?.forEach { (personId, share) -> splitQueries.insert(expenseId, personId, share.minorUnits) }
    }

    private fun insertLineItems(expenseId: Long, input: ExpenseInput) {
        input.lineItems.forEach { item ->
            lineItemQueries.insert(
                expense_id = expenseId,
                name = item.name,
                quantity = item.quantity,
                unit_price_minor_units = item.unitPrice?.minorUnits,
                total_minor_units = item.total?.minorUnits
            )
        }
    }

    suspend fun getTotalBetween(dateFrom: LocalDate, dateTo: LocalDate, currencyCode: String): Money {
        val total = expenseQueries.selectTotalBetween(dateFrom.toString(), dateTo.toString()).executeAsOne()
        return Money(total, currencyCode)
    }

    suspend fun getCountBetween(dateFrom: LocalDate, dateTo: LocalDate): Long =
        expenseQueries.selectCountBetween(dateFrom.toString(), dateTo.toString()).executeAsOne()

    suspend fun getLargestBetween(dateFrom: LocalDate, dateTo: LocalDate): Expense? =
        expenseQueries.selectLargestBetween(dateFrom.toString(), dateTo.toString())
            .executeAsOneOrNull()
            ?.toDomain(lineItems = emptyList())

    /** Category id to total spent, highest first - the ordering the SQL already does. */
    suspend fun getCategoryTotalsBetween(dateFrom: LocalDate, dateTo: LocalDate): List<Pair<Long, Long>> =
        expenseQueries.selectCategoryTotalsBetween(dateFrom.toString(), dateTo.toString())
            .executeAsList()
            .map { it.category_id to (it.total ?: 0L) }

    /** First day of each month with expenses to what was spent in it. */
    suspend fun getMonthlyTotals(): Map<LocalDate, Long> =
        expenseQueries.selectMonthlyTotals().executeAsList().associate { LocalDate.parse("${it.month}-01") to (it.total ?: 0L) }

    /** Calendar date to total spent that day. */
    suspend fun getDailyTotalsBetween(dateFrom: LocalDate, dateTo: LocalDate): Map<LocalDate, Long> =
        expenseQueries.selectDailyTotalsBetween(dateFrom.toString(), dateTo.toString())
            .executeAsList()
            .associate { LocalDate.parse(it.expense_date) to (it.total ?: 0L) }
}
