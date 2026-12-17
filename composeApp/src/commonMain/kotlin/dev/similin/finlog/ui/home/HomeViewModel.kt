package dev.similin.finlog.ui.home

import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlin.time.Clock
import dev.similin.finlog.data.local.preference.AppPreference
import dev.similin.finlog.data.models.Category
import dev.similin.finlog.data.models.Expense
import dev.similin.finlog.data.models.Money
import dev.similin.finlog.data.repo.CategoryRepository
import dev.similin.finlog.data.repo.ExpenseRepository
import dev.similin.finlog.data.repo.PaymentMethodRepository
import dev.similin.finlog.data.repo.PeopleRepository

class HomeViewModel(
    private val expenseRepository: ExpenseRepository,
    private val categoryRepository: CategoryRepository,
    private val paymentMethodRepository: PaymentMethodRepository,
    private val peopleRepository: PeopleRepository,
    val prefs: AppPreference
) : ViewModel() {

    companion object {
        private const val RECENT_EXPENSE_COUNT = 5L
    }

    /** Unsettled splits in the app's currency. Null until there is someone to split with. */
    data class SplitSummary(val owedToYou: Money, val youOwe: Money)

    data class HomeUiState(
        val isLoading: Boolean = true,
        val monthTotal: Money = Money.zero("INR"),
        val todayTotal: Money = Money.zero("INR"),
        val transactionCountThisMonth: Long = 0,
        val topCategory: Category? = null,
        val recentExpenses: List<Expense> = emptyList(),
        val splits: SplitSummary? = null
    )

    var uiState = mutableStateOf(HomeUiState())
        private set

    private var loading: Job? = null

    init {
        load()
    }

    /** Called each time the screen is shown. What is there stays until the new figures are in. */
    fun load() {
        // Only the latest figures may land
        loading?.cancel()
        loading = viewModelScope.launch {
            // First launch: nothing to seed against yet, so the default
            // categories and payment methods need to exist before anything else runs.
            categoryRepository.seedDefaultsIfNeeded()
            paymentMethodRepository.seedDefaultsIfNeeded()

            val currency = prefs.currencyCode
            val today = Clock.System.todayIn(TimeZone.currentSystemDefault())
            val monthStart = LocalDate(today.year, today.month, 1)

            val monthTotal = expenseRepository.getTotalBetween(monthStart, today, currency)
            val todayTotal = expenseRepository.getTotalBetween(today, today, currency)
            val transactionCount = expenseRepository.getCountBetween(monthStart, today, currency)
            val categoryTotals = expenseRepository.getCategoryTotalsBetween(monthStart, today, currency)
            val topCategory = categoryTotals.firstOrNull()?.let { (categoryId, _) -> categoryRepository.findById(categoryId) }
            val recent = expenseRepository.getRecent(RECENT_EXPENSE_COUNT)

            uiState.value = HomeUiState(
                isLoading = false,
                monthTotal = monthTotal,
                todayTotal = todayTotal,
                transactionCountThisMonth = transactionCount,
                topCategory = topCategory,
                recentExpenses = recent,
                splits = loadSplits(currency)
            )
        }
    }

    private suspend fun loadSplits(currency: String): SplitSummary? {
        if (peopleRepository.getAll().isEmpty()) return null
        val (owing, owed) = peopleRepository.getBalances().map { it.amount }
            .filter { it.currencyCode == currency }
            .partition { it.isNegative }
        val zero = Money.zero(currency)
        return SplitSummary(
            owedToYou = owed.fold(zero, Money::plus),
            youOwe = owing.fold(zero) { total, balance -> total + balance.absolute() }
        )
    }
}
