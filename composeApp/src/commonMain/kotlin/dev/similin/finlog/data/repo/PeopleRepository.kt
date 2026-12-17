package dev.similin.finlog.data.repo

import dev.similin.finlog.data.local.database.databaseDispatcher
import dev.similin.finlog.data.local.database.read
import dev.similin.finlog.data.local.database.write
import dev.similin.finlog.data.models.Balance
import dev.similin.finlog.data.models.BillDebt
import dev.similin.finlog.data.models.Expense
import dev.similin.finlog.data.models.Money
import dev.similin.finlog.data.models.Person
import dev.similin.finlog.data.models.Settlement
import dev.similin.finlog.data.models.debts
import dev.similin.finlog.database.FinlogDatabase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.datetime.LocalDate

/** The people expenses are split with, what stands between you and them, and settling it. */
class PeopleRepository(
    private val database: FinlogDatabase,
    private val dispatcher: CoroutineDispatcher = databaseDispatcher
) {

    private val queries = database.personQueries

    suspend fun getAll(): List<Person> = dispatcher.read { all() }

    private fun all(): List<Person> = queries.selectAll().executeAsList().map { Person(it.id, it.name) }

    /**
     * Adds a person, or renames [id]. Returns why the name can't be used, or null
     * once saved: two people with one name couldn't be told apart when splitting.
     */
    suspend fun saveName(id: Long?, name: String): String? = dispatcher.write { save(id, name) }

    private fun save(id: Long?, name: String): String? = database.transactionWithResult {
        val isTaken = name.equals("You", ignoreCase = true) ||
            queries.selectAll().executeAsList().any { it.id != id && it.name.equals(name, ignoreCase = true) }
        when {
            isTaken -> "$name is already in the list"
            id != null -> { queries.rename(name, id); null }
            else -> { queries.insert(name); null }
        }
    }

    /** Like [saveName], except that a name already saved is fine: it means that person. */
    suspend fun addIfNew(name: String): String? = dispatcher.write {
        if (all().any { it.name.equals(name, ignoreCase = true) }) null else save(null, name)
    }

    /** False, removing nobody, when they are part of an expense or settlement. */
    suspend fun delete(id: Long): Boolean = dispatcher.write {
        database.transactionWithResult {
            val isFree = queries.historyCount(id).executeAsOne() == 0L
            if (isFree) queries.deleteById(id)
            isFree
        }
    }

    /** One entry per person and currency that isn't settled. */
    suspend fun getBalances(): List<Balance> = dispatcher.read {
        val people = all().associateBy { it.id }
        database.expenseSplitQueries.balances().executeAsList().mapNotNull { row ->
            val person = people[row.person_id] ?: return@mapNotNull null
            Balance(person, Money(row.balance ?: 0L, row.currency_code)).takeUnless { it.amount.isZero }
        }
    }

    /** Every settlement, or only those made for the bill [expenseId]. */
    suspend fun getSettlements(expenseId: Long? = null): List<Settlement> = dispatcher.read {
        database.settlementQueries.select(expenseId).executeAsList().map {
            Settlement(
                id = it.id,
                person = Person(it.person_id, it.person_name),
                received = Money(it.received_minor_units, it.currency_code),
                date = LocalDate.parse(it.settled_on),
                expenseName = it.expense_name
            )
        }
    }

    /** What [expense] leaves between you and each person. */
    suspend fun getDebts(expense: Expense): List<BillDebt> = expense.debts(getSettlements(expense.id))

    /**
     * [received] is positive when they paid you, negative when you paid them.
     * [expenseId] is the bill it settles, or null when it goes towards the whole balance.
     */
    suspend fun settle(personId: Long, received: Money, date: LocalDate, expenseId: Long? = null) {
        dispatcher.write {
            database.settlementQueries.insert(personId, received.minorUnits, received.currencyCode, date.toString(), expenseId)
        }
    }

    suspend fun deleteSettlement(id: Long) {
        dispatcher.write { database.settlementQueries.deleteById(id) }
    }
}
