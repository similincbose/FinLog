package dev.similin.finlog.ui.transactions

import dev.similin.finlog.analytics.Analytics
import dev.similin.finlog.analytics.Events
import dev.similin.finlog.analytics.NoAnalytics
import dev.similin.finlog.analytics.Params
import dev.similin.finlog.analytics.log
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import dev.similin.finlog.data.models.Category
import dev.similin.finlog.data.models.Expense
import dev.similin.finlog.data.models.PaymentMethod
import dev.similin.finlog.data.repo.CategoryRepository
import dev.similin.finlog.data.repo.ExpenseRepository
import dev.similin.finlog.data.repo.PaymentMethodRepository

class TransactionsViewModel(
    private val expenseRepository: ExpenseRepository,
    private val categoryRepository: CategoryRepository,
    private val paymentMethodRepository: PaymentMethodRepository,
    private val analytics: Analytics = NoAnalytics
) : ViewModel() {

    data class TransactionsUiState(
        val isLoading: Boolean = true,
        val expenses: List<Expense> = emptyList(),
        val categories: List<Category> = emptyList(),
        val paymentMethods: List<PaymentMethod> = emptyList(),
        val searchQuery: String = "",
        val selectedCategoryId: Long? = null,
        val selectedPaymentMethodId: Long? = null
    ) {
        val hasActiveFilters: Boolean get() = selectedCategoryId != null || selectedPaymentMethodId != null
    }

    var uiState = mutableStateOf(TransactionsUiState())
        private set

    private var loading: Job? = null
    private var searching: Job? = null

    init {
        load()
    }

    fun load() {
        loading?.cancel()
        loading = viewModelScope.launch {
            val categories = categoryRepository.getAll()
            val paymentMethods = paymentMethodRepository.getAll()
            val state = uiState.value
            uiState.value = state.copy(
                categories = categories,
                paymentMethods = paymentMethods,
                // A filter can outlive what it filters by, after a deletion or a restore
                selectedCategoryId = state.selectedCategoryId?.takeIf { id -> categories.any { it.id == id } },
                selectedPaymentMethodId = state.selectedPaymentMethodId?.takeIf { id -> paymentMethods.any { it.id == id } }
            )
            refresh()
        }
    }

    fun onSearchQueryChange(query: String) {
        // Once per search, not per letter, and never what was typed
        if (uiState.value.searchQuery.isEmpty() && query.isNotEmpty()) analytics.log(Events.SEARCH_USED)
        uiState.value = uiState.value.copy(searchQuery = query)
        refresh()
    }

    fun onCategoryFilterSelected(categoryId: Long?) {
        val current = uiState.value.selectedCategoryId
        if (current != categoryId) analytics.log(Events.FILTER_SELECTED, Params.FILTER to "category")
        uiState.value = uiState.value.copy(selectedCategoryId = if (current == categoryId) null else categoryId)
        refresh()
    }

    fun onPaymentMethodFilterSelected(paymentMethodId: Long?) {
        val current = uiState.value.selectedPaymentMethodId
        if (current != paymentMethodId) analytics.log(Events.FILTER_SELECTED, Params.FILTER to "payment_method")
        uiState.value = uiState.value.copy(
            selectedPaymentMethodId = if (current == paymentMethodId) null else paymentMethodId
        )
        refresh()
    }

    fun clearFilters() {
        uiState.value = uiState.value.copy(selectedCategoryId = null, selectedPaymentMethodId = null, searchQuery = "")
        refresh()
    }

    private fun refresh() {
        // Only the answer to the latest search and filters may land
        searching?.cancel()
        searching = viewModelScope.launch {
            uiState.value = uiState.value.copy(isLoading = true)
            val state = uiState.value
            val expenses = expenseRepository.getFiltered(
                searchQuery = state.searchQuery,
                categoryId = state.selectedCategoryId,
                paymentMethodId = state.selectedPaymentMethodId
            )
            uiState.value = uiState.value.copy(isLoading = false, expenses = expenses)
        }
    }
}
