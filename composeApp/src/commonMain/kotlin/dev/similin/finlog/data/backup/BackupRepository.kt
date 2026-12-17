package dev.similin.finlog.data.backup

import dev.similin.finlog.data.local.preference.AppPreference
import dev.similin.finlog.database.FinlogDatabase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Clock

/**
 * All expenses, line items, categories, payment methods, people, splits,
 * settlements and the currency as one JSON file. Restoring replaces what is on the phone with exactly what was
 * saved, ids included, so everything links up as it did.
 *
 * Receipt photos are listed by name and travel separately: at a few megabytes
 * each, a year of them inside the JSON would not fit in a phone's memory.
 */
class BackupRepository(
    private val database: FinlogDatabase,
    private val prefs: AppPreference,
    private val photos: ReceiptPhotos,
    private val json: Json,
    private val clock: Clock = Clock.System,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default
) {

    companion object {
        /** Raised when the file layout changes in a way older apps can't read. */
        const val FORMAT_VERSION = 1
        const val APP_ID = "dev.similin.finlog"
    }

    class UnreadableBackupException(message: String) : IllegalArgumentException(message)

    /** The backup file, and the photos it mentions: file name to path on this phone. */
    class Export(val text: String, val photos: Map<String, String>)

    suspend fun expenseCount(): Int = withContext(dispatcher) {
        database.backupQueries.expenseCount().executeAsOne().toInt()
    }

    suspend fun export(): Export = withContext(dispatcher) {
        val included = mutableMapOf<String, String>()
        val file = database.transactionWithResult {
            val q = database.backupQueries
            BackupFile(
                app = APP_ID,
                formatVersion = FORMAT_VERSION,
                createdAtMillis = clock.now().toEpochMilliseconds(),
                currencyCode = prefs.currencyCode,
                categories = database.categoryQueries.selectAll().executeAsList().map {
                    CategoryRow(it.id, it.name, it.icon_key, it.color_hex, it.sort_order, it.is_default)
                },
                paymentMethods = database.paymentMethodQueries.selectAll().executeAsList().map {
                    PaymentMethodRow(it.id, it.name, it.sort_order, it.is_default)
                },
                expenses = q.expenses().executeAsList().map {
                    // A photo whose file has gone is left out; the expense itself still counts
                    val photo = it.receipt_image_path?.takeIf(photos::exists)?.let { path ->
                        photos.nameOf(path).also { name -> included[name] = path }
                    }
                    ExpenseRow(
                        it.id, it.amount_minor_units, it.currency_code, it.category_id, it.payment_method_id,
                        it.merchant, it.notes, it.expense_date, photo, it.subtotal_minor_units, it.tax_minor_units,
                        it.discount_minor_units, it.receipt_number, it.needs_review, it.created_at, it.updated_at,
                        it.paid_by_person_id, it.my_share_minor_units
                    )
                },
                lineItems = q.lineItems().executeAsList().map {
                    LineItemRow(it.id, it.expense_id, it.name, it.quantity, it.unit_price_minor_units, it.total_minor_units)
                },
                people = q.people().executeAsList().map { PersonRow(it.id, it.name) },
                splits = q.expenseSplits().executeAsList().map {
                    SplitRow(it.id, it.expense_id, it.person_id, it.share_minor_units)
                },
                settlements = q.settlements().executeAsList().map {
                    SettlementRow(it.id, it.person_id, it.received_minor_units, it.currency_code, it.settled_on, it.expense_id)
                },
                statementLinks = database.statementLinkQueries.selectAll().executeAsList().map { StatementLinkRow(it.row_key, it.expense_id) }
            )
        }
        Export(json.encodeToString(file), included)
    }

    /** What a backup holds, read before restoring so the user can confirm. */
    fun summary(text: String): BackupSummary {
        val file = parse(text)
        return BackupSummary(expenses = file.expenses.size, createdAtMillis = file.createdAtMillis)
    }

    /**
     * Replaces everything on this phone with the backup. Photos this phone doesn't
     * have come from [fetchPhoto], which returns null when the photo no longer
     * exists. They are fetched first, so losing the connection changes nothing.
     */
    suspend fun restore(text: String, fetchPhoto: suspend (name: String) -> ByteArray?) = withContext(dispatcher) {
        val file = parse(text)
        val oldPhotos = database.backupQueries.expenses().executeAsList().mapNotNull { it.receipt_image_path }

        val restoredPhotos = mutableMapOf<String, String>()
        val added = mutableListOf<String>()
        try {
            for (name in file.expenses.mapNotNull { it.photo }.distinct()) {
                val path = photos.pathOf(photos.nameOf(name))
                if (!photos.exists(path)) {
                    val bytes = fetchPhoto(name) ?: continue
                    photos.write(path, bytes)
                    added += path
                }
                restoredPhotos[name] = path
            }
            replaceData(file, restoredPhotos)
        } catch (error: Throwable) {
            added.forEach { runCatching { photos.delete(it) } }
            throw error
        }

        prefs.currencyCode = file.currencyCode
        (oldPhotos - restoredPhotos.values.toSet()).forEach { runCatching { photos.delete(it) } }
    }

    private fun replaceData(file: BackupFile, photoPaths: Map<String, String>) = database.transaction {
        val q = database.backupQueries
        database.statementLinkQueries.deleteAll()
        q.deleteSettlements()
        q.deleteExpenseSplits()
        q.deleteLineItems()
        q.deleteExpenses()
        q.deleteCategories()
        q.deletePaymentMethods()
        q.deletePeople()

        file.categories.forEach { q.insertCategory(it.id, it.name, it.iconKey, it.colorHex, it.sortOrder, it.isDefault) }
        file.paymentMethods.forEach { q.insertPaymentMethod(it.id, it.name, it.sortOrder, it.isDefault) }
        file.people.forEach { q.insertPerson(it.id, it.name) }
        file.expenses.forEach {
            q.insertExpense(
                it.id, it.amountMinorUnits, it.currencyCode, it.categoryId, it.paymentMethodId, it.merchant,
                it.notes, it.date, it.photo?.let(photoPaths::get), it.subtotalMinorUnits, it.taxMinorUnits,
                it.discountMinorUnits, it.receiptNumber, it.needsReview, it.createdAt, it.updatedAt,
                it.paidByPersonId, it.myShareMinorUnits
            )
        }
        file.lineItems.forEach {
            q.insertLineItem(it.id, it.expenseId, it.name, it.quantity, it.unitPriceMinorUnits, it.totalMinorUnits)
        }
        file.splits.forEach { q.insertExpenseSplit(it.id, it.expenseId, it.personId, it.shareMinorUnits) }
        file.settlements.forEach {
            q.insertSettlement(it.id, it.personId, it.receivedMinorUnits, it.currencyCode, it.date, it.expenseId)
        }
        file.statementLinks.forEach { database.statementLinkQueries.insert(it.rowKey, it.expenseId) }
    }

    private fun parse(text: String): BackupFile {
        val file = runCatching { json.decodeFromString<BackupFile>(text) }.getOrNull()
        if (file == null || file.app != APP_ID) throw UnreadableBackupException("This isn't a FinLog backup.")
        if (file.formatVersion > FORMAT_VERSION) {
            throw UnreadableBackupException("This backup is from a newer version of FinLog. Update the app first.")
        }
        // An expense without its category or payment method would silently vanish from every list
        val categoryIds = file.categories.map { it.id }.toSet()
        val paymentMethodIds = file.paymentMethods.map { it.id }.toSet()
        if (file.expenses.any { it.categoryId !in categoryIds || it.paymentMethodId !in paymentMethodIds }) {
            throw UnreadableBackupException("This backup is damaged.")
        }
        val personIds = file.people.map { it.id }.toSet()
        val mentioned = file.expenses.mapNotNull { it.paidByPersonId } + file.splits.map { it.personId } +
            file.settlements.map { it.personId }
        if (!personIds.containsAll(mentioned)) throw UnreadableBackupException("This backup is damaged.")
        return file
    }
}

data class BackupSummary(val expenses: Int, val createdAtMillis: Long)

// New fields need a default, so that older backups still restore.

@Serializable
private data class BackupFile(
    val app: String,
    val formatVersion: Int,
    val createdAtMillis: Long,
    val currencyCode: String,
    val categories: List<CategoryRow>,
    val paymentMethods: List<PaymentMethodRow>,
    val expenses: List<ExpenseRow>,
    val lineItems: List<LineItemRow> = emptyList(),
    val people: List<PersonRow> = emptyList(),
    val splits: List<SplitRow> = emptyList(),
    val settlements: List<SettlementRow> = emptyList(),
    val statementLinks: List<StatementLinkRow> = emptyList()
)

@Serializable
private data class CategoryRow(
    val id: Long, val name: String, val iconKey: String, val colorHex: String, val sortOrder: Long, val isDefault: Long
)

@Serializable
private data class PaymentMethodRow(val id: Long, val name: String, val sortOrder: Long, val isDefault: Long)

@Serializable
private data class ExpenseRow(
    val id: Long, val amountMinorUnits: Long, val currencyCode: String, val categoryId: Long, val paymentMethodId: Long,
    val merchant: String?, val notes: String?, val date: String,
    /** The receipt photo's file name. */
    val photo: String?,
    val subtotalMinorUnits: Long?, val taxMinorUnits: Long?, val discountMinorUnits: Long?, val receiptNumber: String?,
    val needsReview: Long, val createdAt: Long, val updatedAt: Long,
    val paidByPersonId: Long? = null, val myShareMinorUnits: Long? = null
)

@Serializable
private data class PersonRow(val id: Long, val name: String)

@Serializable
private data class SplitRow(val id: Long, val expenseId: Long, val personId: Long, val shareMinorUnits: Long)

@Serializable
private data class StatementLinkRow(val rowKey: String, val expenseId: Long)

@Serializable
private data class SettlementRow(
    val id: Long, val personId: Long, val receivedMinorUnits: Long, val currencyCode: String, val date: String,
    val expenseId: Long? = null
)

@Serializable
private data class LineItemRow(
    val id: Long, val expenseId: Long, val name: String, val quantity: Double?,
    val unitPriceMinorUnits: Long?, val totalMinorUnits: Long?
)
