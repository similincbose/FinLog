package dev.similin.finlog.data.repo

import dev.similin.finlog.data.local.database.databaseDispatcher
import dev.similin.finlog.data.local.database.read
import dev.similin.finlog.data.local.database.toDomain
import dev.similin.finlog.data.local.database.write
import dev.similin.finlog.data.models.DefaultPaymentMethods
import dev.similin.finlog.data.models.PaymentMethod
import dev.similin.finlog.database.FinlogDatabase
import kotlinx.coroutines.CoroutineDispatcher

class PaymentMethodRepository(
    private val database: FinlogDatabase,
    private val dispatcher: CoroutineDispatcher = databaseDispatcher
) {

    private val queries = database.paymentMethodQueries

    suspend fun getAll(): List<PaymentMethod> = dispatcher.read { queries.selectAll().executeAsList().map { it.toDomain() } }

    suspend fun findById(id: Long): PaymentMethod? = dispatcher.read { queries.selectById(id).executeAsOneOrNull()?.toDomain() }

    suspend fun seedDefaultsIfNeeded() {
        dispatcher.write {
            database.transaction {
                if (queries.selectCount().executeAsOne() > 0) return@transaction
                DefaultPaymentMethods.names.forEachIndexed { index, name ->
                    queries.insert(name = name, sort_order = index.toLong(), is_default = 1L)
                }
            }
        }
    }

    suspend fun add(name: String): Long {
        return dispatcher.write {
            database.transactionWithResult {
                val nextSortOrder = (queries.selectAll().executeAsList().maxOfOrNull { it.sort_order } ?: -1L) + 1L
                queries.insert(name = name, sort_order = nextSortOrder, is_default = 0L)
                queries.lastInsertRowId().executeAsOne()
            }
        }
    }

    suspend fun update(id: Long, name: String) {
        dispatcher.write { queries.update(name = name, id = id) }
    }

    /**
     * Deletes a payment method, moving any expenses under it to "Other" first -
     * same reasoning as CategoryRepository.delete: a payment method actually in
     * use must never leave expenses pointing at a row that no longer exists.
     * The fallback itself can't be deleted.
     */
    suspend fun delete(id: Long) {
        dispatcher.write {
            database.transaction {
                val all = queries.selectAll().executeAsList()
                val target = all.find { it.id == id } ?: return@transaction
                val fallback = all.find { it.name == DefaultPaymentMethods.FALLBACK_NAME && it.id != id }

                if (target.name == DefaultPaymentMethods.FALLBACK_NAME || fallback == null) return@transaction

                database.expenseQueries.reassignPaymentMethod(fallback.id, id)
                queries.deleteById(id)
            }
        }
    }
}
