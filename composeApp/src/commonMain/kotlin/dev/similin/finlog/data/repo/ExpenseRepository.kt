package dev.similin.finlog.data.repo

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.datetime.LocalDate
import dev.similin.finlog.data.backup.ReceiptPhotos
import dev.similin.finlog.data.local.database.databaseDispatcher
import dev.similin.finlog.data.local.database.read
import dev.similin.finlog.data.local.database.toDomain
import dev.similin.finlog.data.local.database.write
import dev.similin.finlog.data.models.Expense
import dev.similin.finlog.data.models.ExpenseInput
import dev.similin.finlog.data.models.LineItem
import dev.similin.finlog.data.models.Money
import dev.similin.finlog.data.models.Person
import dev.similin.finlog.data.models.PersonShare
import dev.similin.finlog.database.FinlogDatabase
import kotlin.time.Clock

class ExpenseRepository(
    private val database: FinlogDatabase,
    private val photos: ReceiptPhotos,
    private val dispatcher: CoroutineDispatcher = databaseDispatcher
) {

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
    ): List<Expense> = dispatcher.read {
        expenseQueries.selectWithDetails(
            searchQuery = searchQuery?.takeIf { it.isNotBlank() },
            categoryId = categoryId,
            paymentMethodId = paymentMethodId,
            dateFrom = dateFrom?.toString(),
            dateTo = dateTo?.toString()
        ).executeAsList().map { it.toDomain(lineItems = emptyList()) }
    }

    suspend fun getRecent(limit: Long): List<Expense> = dispatcher.read {
        expenseQueries.selectRecent(limit).executeAsList().map { it.toDomain(lineItems = emptyList()) }
    }

    suspend fun getById(id: Long): Expense? = dispatcher.read {
        val row = expenseQueries.selectById(id).executeAsOneOrNull() ?: return@read null
        val items = lineItemQueries.selectByExpenseId(id).executeAsList()
            .map { it.toDomain(currencyCode = row.expense_currency_code) }
        val shares = splitQueries.selectByExpenseId(id).executeAsList().map {
            PersonShare(Person(it.person_id, it.person_name), Money(it.share_minor_units, row.expense_currency_code))
        }
        row.toDomain(lineItems = items, shares = shares)
    }

    suspend fun add(input: ExpenseInput): Long = dispatcher.write { insert(input) }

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
    suspend fun getStatementLinks(): Map<String, Long> = dispatcher.read {
        database.statementLinkQueries.selectAll().executeAsList().associate { it.row_key to it.expense_id }
    }

    /** Adds [new] and remembers [matched], both by statement row key. Either all of it is saved or none. */
    suspend fun importStatement(new: Map<String, ExpenseInput>, matched: Map<String, Long>) = dispatcher.write {
        database.transaction {
            matched.forEach { (key, expenseId) -> database.statementLinkQueries.insert(key, expenseId) }
            new.forEach { (key, input) -> database.statementLinkQueries.insert(key, insert(input)) }
        }
    }

    suspend fun update(id: Long, input: ExpenseInput) = dispatcher.write {
        database.transaction {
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
    }

    /**
     * Takes its items, shares, settlements and receipt photo along. The rows go
     * explicitly: SQLite's cascade is off by default on Android.
     */
    suspend fun delete(id: Long) = dispatcher.write {
        val photo = expenseQueries.selectById(id).executeAsOneOrNull()?.expense_receipt_image_path?.let(photos::nameOf)
        database.transaction {
            lineItemQueries.deleteByExpenseId(id)
            splitQueries.deleteByExpenseId(id)
            database.settlementQueries.deleteByExpenseId(id)
            database.statementLinkQueries.deleteByExpenseId(id)
            expenseQueries.deleteById(id)
        }
        // Only once the expense is really gone; a file that won't go now goes with removeUnusedPhotos
        if (photo != null && photo !in photosInUse()) runCatching { photos.delete(photos.pathOf(photo)) }
    }

    /**
     * Deletes receipt photos no expense has, such as from a scan that was never
     * saved. Only for when the app opens: later, an unsaved scan or a restore
     * could still be waiting to use its photos.
     */
    suspend fun removeUnusedPhotos() = dispatcher.write {
        // Listed before the expenses are read, so a photo added in between is never a candidate
        val stored = photos.names()
        (stored - photosInUse()).forEach { name -> runCatching { photos.delete(photos.pathOf(name)) } }
    }

    /** By name, since the folder a path points into can change when the app is updated. */
    private fun photosInUse(): Set<String> =
        expenseQueries.selectPhotoPaths().executeAsList().map(photos::nameOf).toSet()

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

    suspend fun getTotalBetween(dateFrom: LocalDate, dateTo: LocalDate, currencyCode: String): Money = dispatcher.read {
        Money(expenseQueries.selectTotalBetween(currencyCode, dateFrom.toString(), dateTo.toString()).executeAsOne(), currencyCode)
    }

    suspend fun getCountBetween(dateFrom: LocalDate, dateTo: LocalDate, currencyCode: String): Long = dispatcher.read {
        expenseQueries.selectCountBetween(currencyCode, dateFrom.toString(), dateTo.toString()).executeAsOne()
    }

    suspend fun getLargestBetween(dateFrom: LocalDate, dateTo: LocalDate, currencyCode: String): Expense? = dispatcher.read {
        expenseQueries.selectLargestBetween(currencyCode, dateFrom.toString(), dateTo.toString())
            .executeAsOneOrNull()
            ?.toDomain(lineItems = emptyList())
    }

    /** Category id to total spent, highest first - the ordering the SQL already does. */
    suspend fun getCategoryTotalsBetween(
        dateFrom: LocalDate,
        dateTo: LocalDate,
        currencyCode: String
    ): List<Pair<Long, Long>> = dispatcher.read {
        expenseQueries.selectCategoryTotalsBetween(currencyCode, dateFrom.toString(), dateTo.toString())
            .executeAsList()
            .map { it.category_id to (it.total ?: 0L) }
    }

    /** First day of each month with expenses to what was spent in it. */
    suspend fun getMonthlyTotals(currencyCode: String): Map<LocalDate, Long> = dispatcher.read {
        expenseQueries.selectMonthlyTotals(currencyCode).executeAsList()
            .associate { LocalDate.parse("${it.month}-01") to (it.total ?: 0L) }
    }

    /** Calendar date to total spent that day. */
    suspend fun getDailyTotalsBetween(
        dateFrom: LocalDate,
        dateTo: LocalDate,
        currencyCode: String
    ): Map<LocalDate, Long> = dispatcher.read {
        expenseQueries.selectDailyTotalsBetween(currencyCode, dateFrom.toString(), dateTo.toString())
            .executeAsList()
            .associate { LocalDate.parse(it.expense_date) to (it.total ?: 0L) }
    }
}
