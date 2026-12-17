package dev.similin.finlog.ui.addexpense

import dev.similin.finlog.analytics.Analytics
import dev.similin.finlog.analytics.Events
import dev.similin.finlog.analytics.NoAnalytics
import dev.similin.finlog.analytics.Params
import dev.similin.finlog.analytics.Sources
import dev.similin.finlog.analytics.log
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlin.time.Clock
import dev.similin.finlog.data.local.preference.AppPreference
import dev.similin.finlog.data.models.Category
import dev.similin.finlog.data.models.Expense
import dev.similin.finlog.data.models.ExpenseInput
import dev.similin.finlog.data.models.LineItemInput
import dev.similin.finlog.data.models.Money
import dev.similin.finlog.data.models.PaymentMethod
import dev.similin.finlog.data.models.SplitDraft
import dev.similin.finlog.data.models.SplitResult
import dev.similin.finlog.data.repo.CategoryRepository
import dev.similin.finlog.data.repo.ExpenseRepository
import dev.similin.finlog.data.repo.PaymentMethodRepository
import dev.similin.finlog.data.repo.PeopleRepository
import dev.similin.finlog.utils.money.MoneyFormatter

/**
 * Backs both Add Expense and Edit Expense - the form is the same either way,
 * the only difference is whether [expenseId] resolves to something to preload
 * and whether saving calls insert or update.
 */
class AddExpenseViewModel(
    private val expenseId: Long?,
    private val expenseRepository: ExpenseRepository,
    private val categoryRepository: CategoryRepository,
    private val paymentMethodRepository: PaymentMethodRepository,
    private val peopleRepository: PeopleRepository,
    private val prefs: AppPreference,
    private val analytics: Analytics = NoAnalytics
) : ViewModel() {

    data class AddExpenseUiState(
        val isLoading: Boolean = true,
        val isEditMode: Boolean = false,
        /** An existing expense keeps the currency it was paid in, whatever the app is set to now. */
        val currencyCode: String,
        val categories: List<Category> = emptyList(),
        val paymentMethods: List<PaymentMethod> = emptyList(),
        val amountText: String = "",
        val selectedCategoryId: Long? = null,
        val selectedPaymentMethodId: Long? = null,
        val merchant: String = "",
        val date: LocalDate = Clock.System.todayIn(TimeZone.currentSystemDefault()),
        val notes: String = "",
        val isSaving: Boolean = false,
        val amountError: String? = null,
        val split: SplitDraft = SplitDraft(),
        val splitError: String? = null,
        val savedExpenseId: Long? = null
    )

    var uiState = mutableStateOf(AddExpenseUiState(isEditMode = expenseId != null, currencyCode = prefs.currencyCode))
        private set

    /** The expense being edited, whose receipt details this form doesn't show but must keep. */
    private var original: Expense? = null

    init {
        load()
    }

    private fun load() {
        viewModelScope.launch {
            categoryRepository.seedDefaultsIfNeeded()
            paymentMethodRepository.seedDefaultsIfNeeded()

            val categories = categoryRepository.getAll()
            val paymentMethods = paymentMethodRepository.getAll()
            val people = peopleRepository.getAll()
            val existing = expenseId?.let { expenseRepository.getById(it) }
            original = existing

            uiState.value = if (existing != null) {
                AddExpenseUiState(
                    isLoading = false,
                    isEditMode = true,
                    currencyCode = existing.amount.currencyCode,
                    categories = categories,
                    paymentMethods = paymentMethods,
                    amountText = MoneyFormatter.formatForInput(existing.amount),
                    selectedCategoryId = existing.category.id,
                    selectedPaymentMethodId = existing.paymentMethod.id,
                    merchant = existing.merchant.orEmpty(),
                    date = existing.date,
                    notes = existing.notes.orEmpty(),
                    split = SplitDraft.from(existing.split, existing.amount, people)
                )
            } else {
                AddExpenseUiState(
                    isLoading = false,
                    isEditMode = false,
                    currencyCode = prefs.currencyCode,
                    categories = categories,
                    paymentMethods = paymentMethods,
                    selectedCategoryId = categories.firstOrNull()?.id,
                    selectedPaymentMethodId = paymentMethods.firstOrNull()?.id,
                    split = SplitDraft(people)
                )
            }
        }
    }

    fun onAmountChange(text: String) {
        uiState.value = uiState.value.copy(amountText = text, amountError = null)
    }

    fun onCategorySelected(categoryId: Long) {
        uiState.value = uiState.value.copy(selectedCategoryId = categoryId)
    }

    fun onPaymentMethodSelected(paymentMethodId: Long) {
        uiState.value = uiState.value.copy(selectedPaymentMethodId = paymentMethodId)
    }

    fun onMerchantChange(value: String) {
        uiState.value = uiState.value.copy(merchant = value)
    }

    fun onDateChange(date: LocalDate) {
        uiState.value = uiState.value.copy(date = date)
    }

    fun onNotesChange(value: String) {
        uiState.value = uiState.value.copy(notes = value)
    }

    fun onSplitChange(draft: SplitDraft) {
        uiState.value = uiState.value.copy(split = draft, splitError = null)
    }

    /** Returns why the name can't be used, or null once the person is added and sharing this expense. */
    suspend fun addPerson(name: String): String? {
        peopleRepository.addIfNew(name)?.let { return it }
        onSplitChange(uiState.value.split.withPersonNamed(name, peopleRepository.getAll()))
        return null
    }

    fun save() {
        val state = uiState.value
        if (state.isSaving || state.savedExpenseId != null) return
        val amount = Money.fromInput(state.amountText, state.currencyCode)

        if (amount == null || amount.isZero) {
            analytics.log(Events.EXPENSE_REJECTED, Params.FIELD to "amount", Params.SOURCE to Sources.MANUAL)
            uiState.value = state.copy(amountError = "Enter a valid amount")
            return
        }
        val categoryId = state.selectedCategoryId
        val paymentMethodId = state.selectedPaymentMethodId
        if (categoryId == null || paymentMethodId == null) return
        val split = when (val result = state.split.resolve(amount)) {
            SplitResult.NotSplit -> null
            is SplitResult.Valid -> result.input
            is SplitResult.Invalid -> {
                analytics.log(Events.EXPENSE_REJECTED, Params.FIELD to "split", Params.SOURCE to Sources.MANUAL)
                uiState.value = state.copy(splitError = result.message)
                return
            }
        }

        uiState.value = state.copy(isSaving = true)

        viewModelScope.launch {
            val input = ExpenseInput(
                amount = amount,
                categoryId = categoryId,
                paymentMethodId = paymentMethodId,
                merchant = state.merchant,
                notes = state.notes,
                date = state.date,
                receiptImagePath = original?.receiptImagePath,
                subtotal = original?.subtotal,
                tax = original?.tax,
                discount = original?.discount,
                receiptNumber = original?.receiptNumber,
                lineItems = original?.lineItems.orEmpty().map {
                    LineItemInput(name = it.name, quantity = it.quantity, unitPrice = it.unitPrice, total = it.total)
                },
                split = split
            )

            val id = if (expenseId != null) {
                expenseRepository.update(expenseId, input)
                expenseId
            } else {
                expenseRepository.add(input)
            }

            analytics.log(
                Events.EXPENSE_SAVED,
                Params.SOURCE to Sources.MANUAL, Params.IS_NEW to (expenseId == null), Params.IS_SPLIT to (split != null)
            )
            uiState.value = uiState.value.copy(isSaving = false, savedExpenseId = id)
        }
    }
}
