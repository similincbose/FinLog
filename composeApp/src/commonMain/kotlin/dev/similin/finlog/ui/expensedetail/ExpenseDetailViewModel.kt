package dev.similin.finlog.ui.expensedetail

import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import dev.similin.finlog.data.models.Balance
import dev.similin.finlog.data.models.BillDebt
import dev.similin.finlog.data.models.Expense
import dev.similin.finlog.data.models.Money
import dev.similin.finlog.data.repo.ExpenseRepository
import dev.similin.finlog.data.repo.PeopleRepository
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlin.time.Clock

class ExpenseDetailViewModel(
    private val expenseId: Long,
    private val expenseRepository: ExpenseRepository,
    private val peopleRepository: PeopleRepository
) : ViewModel() {

    data class ExpenseDetailUiState(
        val isLoading: Boolean = true,
        val expense: Expense? = null,
        val debts: List<BillDebt> = emptyList(),
        val balances: List<Balance> = emptyList(),
        val isDeleted: Boolean = false
    )

    var uiState = mutableStateOf(ExpenseDetailUiState())
        private set

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            uiState.value = uiState.value.copy(isLoading = true)
            refresh()
        }
    }

    private suspend fun refresh() {
        val expense = expenseRepository.getById(expenseId)
        uiState.value = uiState.value.copy(
            isLoading = false,
            expense = expense,
            debts = expense?.let { peopleRepository.getDebts(it) }.orEmpty(),
            balances = peopleRepository.getBalances()
        )
    }

    /** What would stand between you and them overall once [debt] is settled. */
    fun balanceAfter(debt: BillDebt): Money {
        val now = uiState.value.balances
            .firstOrNull { it.person.id == debt.person.id && it.amount.currencyCode == debt.remaining.currencyCode }
        return (now?.amount ?: Money.zero(debt.remaining.currencyCode)) - debt.remaining
    }

    /** Records the rest of [debt] as paid, for this bill. */
    fun settle(debt: BillDebt) {
        viewModelScope.launch {
            val today = Clock.System.todayIn(TimeZone.currentSystemDefault())
            peopleRepository.settle(debt.person.id, debt.remaining, today, expenseId)
            refresh()
        }
    }

    fun undoSettle(debt: BillDebt) {
        viewModelScope.launch {
            debt.settlements.forEach { peopleRepository.deleteSettlement(it.id) }
            refresh()
        }
    }

    fun delete() {
        viewModelScope.launch {
            expenseRepository.delete(expenseId)
            uiState.value = uiState.value.copy(isDeleted = true)
        }
    }
}
