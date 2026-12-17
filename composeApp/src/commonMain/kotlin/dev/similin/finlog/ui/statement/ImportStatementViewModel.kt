package dev.similin.finlog.ui.statement

import dev.similin.finlog.analytics.Analytics
import dev.similin.finlog.analytics.Events
import dev.similin.finlog.analytics.NoAnalytics
import dev.similin.finlog.analytics.Params
import dev.similin.finlog.analytics.Results
import dev.similin.finlog.analytics.Sources
import dev.similin.finlog.analytics.log
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.similin.finlog.data.local.preference.AppPreference
import dev.similin.finlog.data.models.Category
import dev.similin.finlog.data.models.ExpenseInput
import dev.similin.finlog.data.models.Money
import dev.similin.finlog.data.repo.CategoryRepository
import dev.similin.finlog.data.repo.ExpenseRepository
import dev.similin.finlog.data.repo.PaymentMethodRepository
import dev.similin.finlog.data.repo.PeopleRepository
import dev.similin.finlog.utils.statement.RowStatus
import dev.similin.finlog.utils.statement.Statement
import dev.similin.finlog.utils.statement.StatementCheck
import dev.similin.finlog.utils.statement.StatementEntry
import dev.similin.finlog.utils.statement.StatementException
import dev.similin.finlog.utils.statement.StatementMatcher
import dev.similin.finlog.utils.statement.StatementPasswordException
import dev.similin.finlog.utils.statement.StatementReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Reads a statement, compares it with what is logged, and saves only what the user leaves chosen. */
class ImportStatementViewModel(
    private val reader: StatementReader,
    private val expenseRepository: ExpenseRepository,
    private val categoryRepository: CategoryRepository,
    private val paymentMethodRepository: PaymentMethodRepository,
    private val peopleRepository: PeopleRepository,
    private val prefs: AppPreference,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val analytics: Analytics = NoAnalytics
) : ViewModel() {

    /** What to do with a row: leave it out, add it, or treat it as an expense already logged. */
    enum class Choice { SKIP, ADD, SAME }

    data class Item(val entry: StatementEntry, val choice: Choice)

    data class ImportUiState(
        val isWorking: Boolean = false,
        val fileName: String = "",
        val asksPassword: Boolean = false,
        val passwordError: String? = null,
        val error: String? = null,
        val statement: Statement? = null,
        val items: List<Item> = emptyList(),
        val categories: List<Category> = emptyList(),
        /** What was saved, once it has been. */
        val result: String? = null
    ) {
        val toAdd: List<Item> get() = items.filter { it.choice == Choice.ADD }
        val total: Money? get() = toAdd.map { it.entry.row.amount }.reduceOrNull(Money::plus)
    }

    var uiState = mutableStateOf(ImportUiState())
        private set

    private var picked: PickedStatement? = null

    fun onPicked(file: PickedStatement?) {
        picked = file
        if (file == null) {
            analytics.log(Events.STATEMENT_READ, Params.RESULT to Results.UNREADABLE)
            uiState.value = ImportUiState(error = "That file couldn't be opened.")
        } else {
            read(file, password = null)
        }
    }

    fun onPassword(password: String) {
        picked?.let { read(it, password) }
    }

    fun cancelPassword() {
        picked = null
        uiState.value = ImportUiState()
    }

    private fun read(file: PickedStatement, password: String?) {
        if (uiState.value.isWorking) return
        uiState.value = ImportUiState(isWorking = true, fileName = file.name)
        viewModelScope.launch {
            uiState.value = try {
                val statement = withContext(dispatcher) { reader.read(file.bytes, password, prefs.currencyCode) }
                review(file.name, statement)
            } catch (locked: StatementPasswordException) {
                analytics.log(Events.STATEMENT_READ, Params.RESULT to if (locked.wasWrong) Results.WRONG_PASSWORD else Results.LOCKED)
                ImportUiState(
                    fileName = file.name,
                    asksPassword = true,
                    passwordError = if (locked.wasWrong) "That password didn't open the file" else null
                )
            } catch (unreadable: StatementException) {
                analytics.log(Events.STATEMENT_READ, Params.RESULT to Results.UNREADABLE)
                analytics.recordError(Sources.STATEMENT, unreadable)
                ImportUiState(error = unreadable.message)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (broken: Throwable) {
                analytics.log(Events.STATEMENT_READ, Params.RESULT to Results.FAILED)
                analytics.recordError(Sources.STATEMENT, broken)
                // An odd file can break the PDF library in ways of its own
                ImportUiState(error = "Something in this file couldn't be read. Nothing was added.")
            }
        }
    }

    private suspend fun review(fileName: String, statement: Statement): ImportUiState {
        categoryRepository.seedDefaultsIfNeeded()
        paymentMethodRepository.seedDefaultsIfNeeded()
        val categories = categoryRepository.getAll()
        val entries = StatementMatcher(
            expenses = expenseRepository.getFiltered().filter { it.amount.currencyCode == prefs.currencyCode },
            settlements = peopleRepository.getSettlements().filter { it.received.currencyCode == prefs.currencyCode },
            people = peopleRepository.getAll(),
            categories = categories,
            paymentMethods = paymentMethodRepository.getAll(),
            links = expenseRepository.getStatementLinks()
        ).let { matcher -> withContext(dispatcher) { matcher.match(statement) } }
        val isChecked = statement.check is StatementCheck.Passed
        analytics.log(
            Events.STATEMENT_READ,
            Params.RESULT to Results.DONE, Params.TYPE to if (statement.isCard) "card" else "bank",
            Params.IS_CHECKED to isChecked, Params.COUNT to entries.size,
            Params.MISSING to entries.count { it.status == RowStatus.Missing },
            Params.UNCERTAIN to entries.count { it.status is RowStatus.Unsure }
        )
        return ImportUiState(
            fileName = fileName,
            statement = statement,
            categories = categories,
            items = entries.map { Item(it, if (it.status == RowStatus.Missing && isChecked) Choice.ADD else Choice.SKIP) }
        )
    }

    /** Choosing what is already chosen takes it back. */
    fun choose(key: String, choice: Choice) = update(key) { it.copy(choice = if (it.choice == choice) Choice.SKIP else choice) }

    fun setCategory(key: String, categoryId: Long) = update(key) { it.copy(entry = it.entry.copy(categoryId = categoryId)) }

    fun chooseAllMissing(isAdded: Boolean) {
        uiState.value = uiState.value.let { state ->
            state.copy(items = state.items.map {
                if (it.entry.status == RowStatus.Missing) it.copy(choice = if (isAdded) Choice.ADD else Choice.SKIP) else it
            })
        }
    }

    private fun update(key: String, change: (Item) -> Item) {
        uiState.value = uiState.value.let { state ->
            state.copy(items = state.items.map { if (it.entry.key == key) change(it) else it })
        }
    }

    fun save() {
        val state = uiState.value
        if (state.isWorking || state.result != null) return
        uiState.value = state.copy(isWorking = true, error = null)
        viewModelScope.launch {
            val new = state.toAdd.associate { (entry, _) ->
                entry.key to ExpenseInput(
                    amount = entry.row.amount,
                    categoryId = entry.categoryId,
                    paymentMethodId = entry.paymentMethodId,
                    merchant = entry.merchant,
                    // The bank's own wording, to look the payment up by
                    notes = entry.row.description,
                    date = entry.row.date
                )
            }
            val matched = state.items.mapNotNull { (entry, choice) ->
                val status = entry.status
                val expenseId = when {
                    status is RowStatus.Recorded -> status.expenseId
                    status is RowStatus.Unsure && choice == Choice.SAME -> status.possible?.id
                    else -> null
                }
                expenseId?.let { entry.key to it }
            }.toMap()
            uiState.value = try {
                expenseRepository.importStatement(new, matched)
                analytics.log(
                    Events.STATEMENT_IMPORTED,
                    Params.RESULT to Results.DONE, Params.COUNT to new.size, Params.MATCHED to matched.size
                )
                val added = when (new.size) {
                    0 -> "No expenses added"
                    1 -> "1 expense added"
                    else -> "${new.size} expenses added"
                }
                ImportUiState(result = "$added. ${matched.size} matched to ones you already had.")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                analytics.log(Events.STATEMENT_IMPORTED, Params.RESULT to Results.FAILED)
                analytics.recordError(Sources.STATEMENT_SAVE, error)
                state.copy(isWorking = false, error = "Saving failed, so nothing was added. Try again.")
            }
        }
    }
}
