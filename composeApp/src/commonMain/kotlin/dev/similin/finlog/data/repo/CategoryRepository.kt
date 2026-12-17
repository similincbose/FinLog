package dev.similin.finlog.data.repo

import dev.similin.finlog.data.local.database.databaseDispatcher
import dev.similin.finlog.data.local.database.read
import dev.similin.finlog.data.local.database.toDomain
import dev.similin.finlog.data.local.database.write
import dev.similin.finlog.data.models.Category
import dev.similin.finlog.data.models.DefaultCategories
import dev.similin.finlog.database.FinlogDatabase
import kotlinx.coroutines.CoroutineDispatcher

class CategoryRepository(
    private val database: FinlogDatabase,
    private val dispatcher: CoroutineDispatcher = databaseDispatcher
) {

    private val queries = database.categoryQueries

    suspend fun getAll(): List<Category> = dispatcher.read { queries.selectAll().executeAsList().map { it.toDomain() } }

    suspend fun findById(id: Long): Category? = dispatcher.read { queries.selectById(id).executeAsOneOrNull()?.toDomain() }

    /** Inserts the starter category list the first time the app runs with an empty table. */
    suspend fun seedDefaultsIfNeeded() {
        dispatcher.write {
            database.transaction {
                if (queries.selectCount().executeAsOne() > 0) return@transaction
                DefaultCategories.seeds.forEachIndexed { index, seed ->
                    queries.insert(
                        name = seed.name,
                        icon_key = seed.iconKey,
                        color_hex = seed.colorHex,
                        sort_order = index.toLong(),
                        is_default = 1L
                    )
                }
            }
        }
    }

    suspend fun add(name: String, iconKey: String, colorHex: String): Long {
        return dispatcher.write {
            database.transactionWithResult {
                val nextSortOrder = (queries.selectAll().executeAsList().maxOfOrNull { it.sort_order } ?: -1L) + 1L
                queries.insert(name = name, icon_key = iconKey, color_hex = colorHex, sort_order = nextSortOrder, is_default = 0L)
                queries.lastInsertRowId().executeAsOne()
            }
        }
    }

    suspend fun update(id: Long, name: String, iconKey: String, colorHex: String) {
        dispatcher.write { queries.update(name = name, icon_key = iconKey, color_hex = colorHex, id = id) }
    }

    /**
     * Deletes a category, moving any expenses under it to "Other" first so
     * deleting a category never orphans or silently deletes someone's spending
     * history. The fallback category itself can't be deleted.
     */
    suspend fun delete(id: Long) {
        dispatcher.write {
            database.transaction {
                val all = queries.selectAll().executeAsList()
                val target = all.find { it.id == id } ?: return@transaction
                val fallback = all.find { it.name == DefaultCategories.FALLBACK_NAME && it.id != id }

                if (target.name == DefaultCategories.FALLBACK_NAME || fallback == null) return@transaction

                database.expenseQueries.reassignCategory(fallback.id, id)
                queries.deleteById(id)
            }
        }
    }
}
