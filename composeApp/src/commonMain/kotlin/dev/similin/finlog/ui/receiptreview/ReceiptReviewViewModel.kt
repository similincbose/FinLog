package dev.similin.finlog.ui.receiptreview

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
import dev.similin.finlog.data.backup.ReceiptPhotos
import dev.similin.finlog.data.local.preference.AppPreference
import dev.similin.finlog.data.models.Category
import dev.similin.finlog.data.models.ExpenseInput
import dev.similin.finlog.data.models.LineItemInput
import dev.similin.finlog.data.models.Money
import dev.similin.finlog.data.models.ParsedReceipt
import dev.similin.finlog.data.models.PaymentMethod
import dev.similin.finlog.data.models.ReceiptField
import dev.similin.finlog.data.models.SplitDraft
import dev.similin.finlog.data.models.SplitResult
import dev.similin.finlog.data.models.formatQuantity
import dev.similin.finlog.data.repo.CategoryRepository
import dev.similin.finlog.data.repo.ExpenseRepository
import dev.similin.finlog.data.repo.PaymentMethodRepository
import dev.similin.finlog.data.repo.PeopleRepository
import dev.similin.finlog.utils.money.MoneyFormatter
import dev.similin.finlog.utils.receipt.PendingReceiptHolder
import kotlin.math.abs
import kotlin.time.Clock

data class EditableLineItem(
    val name: String,
    val quantityText: String,
    val totalText: String,
    val unitPrice: Money? = null
)

class ReceiptReviewViewModel(
    private val pendingReceiptHolder: PendingReceiptHolder,
    private val expenseRepository: ExpenseRepository,
    private val categoryRepository: CategoryRepository,
    private val paymentMethodRepository: PaymentMethodRepository,
    private val peopleRepository: PeopleRepository,
    private val prefs: AppPreference,
    private val photos: ReceiptPhotos,
    private val analytics: Analytics = NoAnalytics
) : ViewModel() {

    data class ReceiptReviewUiState(
        val isLoading: Boolean = true,
        /** True only if there was nothing to review - e.g. the process was killed between scan and review. */
        val nothingToReview: Boolean = false,
        val imagePath: String = "",
        val categories: List<Category> = emptyList(),
        val paymentMethods: List<PaymentMethod> = emptyList(),
        val merchant: String = "",
        val amountText: String = "",
        val selectedCategoryId: Long? = null,
        val selectedPaymentMethodId: Long? = null,
        val date: LocalDate = Clock.System.todayIn(TimeZone.currentSystemDefault()),
        val notes: String = "",
        val subtotalText: String = "",
        val taxText: String = "",
        val discountText: String = "",
        val receiptNumberText: String = "",
        val lineItems: List<EditableLineItem> = emptyList(),
        val uncertainFields: Set<ReceiptField> = emptySet(),
        val amountError: String? = null,
        val split: SplitDraft = SplitDraft(),
        val splitError: String? = null,
        val isSaving: Boolean = false,
        val savedExpenseId: Long? = null
    )

    var uiState = mutableStateOf(ReceiptReviewUiState())
        private set

    init {
        load()
    }

    private fun load() {
        viewModelScope.launch {
            val scanned = pendingReceiptHolder.take()
            if (scanned == null) {
                uiState.value = uiState.value.copy(isLoading = false, nothingToReview = true)
                return@launch
            }

            val categories = categoryRepository.getAll()
            val paymentMethods = paymentMethodRepository.getAll()
            val parsed = scanned.parsed

            uiState.value = ReceiptReviewUiState(
                isLoading = false,
                imagePath = scanned.imagePath,
                categories = categories,
                paymentMethods = paymentMethods,
                merchant = parsed.merchant.orEmpty(),
                amountText = parsed.total?.let { MoneyFormatter.formatForInput(it) }.orEmpty(),
                selectedCategoryId = guessCategoryId(parsed, categories),
                selectedPaymentMethodId = paymentMethods.find { it.name == parsed.paymentMethodGuess }?.id
                    ?: paymentMethods.firstOrNull()?.id,
                date = parsed.date ?: Clock.System.todayIn(TimeZone.currentSystemDefault()),
                subtotalText = parsed.subtotal?.let { MoneyFormatter.formatForInput(it) }.orEmpty(),
                taxText = parsed.tax?.let { MoneyFormatter.formatForInput(it) }.orEmpty(),
                discountText = parsed.discount?.let { MoneyFormatter.formatForInput(it) }.orEmpty(),
                receiptNumberText = parsed.receiptNumber.orEmpty(),
                lineItems = parsed.lineItems.map { item ->
                    EditableLineItem(
                        name = item.name,
                        quantityText = item.quantity?.let(::formatQuantity).orEmpty(),
                        totalText = item.total?.let { MoneyFormatter.formatForInput(it) }.orEmpty(),
                        unitPrice = item.unitPrice
                    )
                },
                uncertainFields = parsed.uncertainFields,
                split = SplitDraft(peopleRepository.getAll())
            )
        }
    }

    /** Merchant-name keyword match against the default category set - a starting guess, never a confident final answer. */
    private fun guessCategoryId(parsed: ParsedReceipt, categories: List<Category>): Long? {
        val merchant = parsed.merchant?.lowercase() ?: return null
        val keywordsByCategoryName = mapOf(
            "Food" to listOf("restaurant", "cafe", "food", "kitchen", "hub", "diner", "eatery", "hotel"),
            "Transport" to listOf("uber", "ola", "taxi", "cab", "fuel", "petrol", "metro"),
            "Shopping" to listOf("mart", "store", "shop", "supermarket", "mall"),
            "Bills" to listOf("electricity", "utility", "broadband", "recharge"),
            "Health" to listOf("pharmacy", "hospital", "clinic", "medical", "chemist"),
            "Entertainment" to listOf("cinema", "movies", "theatre")
        )
        val matchedName = keywordsByCategoryName.entries.firstOrNull { (_, keywords) ->
            keywords.any { merchant.contains(it) }
        }?.key
        return categories.find { it.name == matchedName }?.id
    }

    fun onMerchantChange(value: String) {
        uiState.value = uiState.value.copy(merchant = value)
    }

    fun onAmountChange(value: String) {
        uiState.value = uiState.value.copy(amountText = value, amountError = null)
    }

    fun onCategorySelected(categoryId: Long) {
        uiState.value = uiState.value.copy(selectedCategoryId = categoryId)
    }

    fun onPaymentMethodSelected(paymentMethodId: Long) {
        uiState.value = uiState.value.copy(selectedPaymentMethodId = paymentMethodId)
    }

    fun onDateChange(date: LocalDate) {
        uiState.value = uiState.value.copy(date = date)
    }

    fun onNotesChange(value: String) {
        uiState.value = uiState.value.copy(notes = value)
    }

    fun onSubtotalChange(value: String) {
        uiState.value = uiState.value.copy(subtotalText = value)
    }

    fun onTaxChange(value: String) {
        uiState.value = uiState.value.copy(taxText = value)
    }

    fun onDiscountChange(value: String) {
        uiState.value = uiState.value.copy(discountText = value)
    }

    fun onReceiptNumberChange(value: String) {
        uiState.value = uiState.value.copy(receiptNumberText = value)
    }

    fun onLineItemNameChange(index: Int, value: String) {
        val items = uiState.value.lineItems.toMutableList()
        items[index] = items[index].copy(name = value)
        uiState.value = uiState.value.copy(lineItems = items)
    }

    fun onLineItemQuantityChange(index: Int, value: String) {
        val items = uiState.value.lineItems.toMutableList()
        items[index] = items[index].copy(quantityText = value.filter { it.isDigit() || it == '.' })
        uiState.value = uiState.value.copy(lineItems = items)
    }

    fun onLineItemTotalChange(index: Int, value: String) {
        val items = uiState.value.lineItems.toMutableList()
        items[index] = items[index].copy(totalText = value)
        uiState.value = uiState.value.copy(lineItems = items)
    }

    fun onRemoveLineItem(index: Int) {
        val items = uiState.value.lineItems.toMutableList()
        items.removeAt(index)
        uiState.value = uiState.value.copy(lineItems = items)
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

    /** Leaving without saving abandons the scan, so its photo goes too. */
    override fun onCleared() {
        val state = uiState.value
        if (state.imagePath.isNotEmpty() && !state.isSaving && state.savedExpenseId == null) {
            runCatching { photos.delete(state.imagePath) }
        }
    }

    fun save() {
        val state = uiState.value
        if (state.isSaving || state.savedExpenseId != null) return
        val currency = prefs.currencyCode
        val amount = Money.fromInput(state.amountText, currency)

        if (amount == null || amount.isZero) {
            analytics.log(Events.EXPENSE_REJECTED, Params.FIELD to "amount", Params.SOURCE to Sources.RECEIPT)
            uiState.value = state.copy(amountError = "Enter a valid amount")
            return
        }
        val categoryId = state.selectedCategoryId ?: state.categories.firstOrNull()?.id
        val paymentMethodId = state.selectedPaymentMethodId ?: state.paymentMethods.firstOrNull()?.id
        if (categoryId == null || paymentMethodId == null) return
        val split = when (val result = state.split.resolve(amount)) {
            SplitResult.NotSplit -> null
            is SplitResult.Valid -> result.input
            is SplitResult.Invalid -> {
                analytics.log(Events.EXPENSE_REJECTED, Params.FIELD to "split", Params.SOURCE to Sources.RECEIPT)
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
                receiptImagePath = state.imagePath,
                subtotal = state.subtotalText.takeIf { it.isNotBlank() }?.let { Money.fromInput(it, currency) },
                tax = state.taxText.takeIf { it.isNotBlank() }?.let { Money.fromInput(it, currency) },
                discount = state.discountText.takeIf { it.isNotBlank() }?.let { Money.fromInput(it, currency) },
                receiptNumber = state.receiptNumberText.takeIf { it.isNotBlank() },
                needsReview = state.uncertainFields.isNotEmpty(),
                split = split,
                lineItems = state.lineItems.mapNotNull { item ->
                    val total = Money.fromInput(item.totalText, currency) ?: return@mapNotNull null
                    if (item.name.isBlank()) return@mapNotNull null
                    val quantity = item.quantityText.toDoubleOrNull()?.takeIf { it > 0 }
                    // A corrected quantity or total makes the scanned rate wrong
                    val unitPrice = item.unitPrice?.takeIf {
                        quantity != null && abs(quantity * it.minorUnits - total.minorUnits) < 2
                    }
                    LineItemInput(name = item.name, quantity = quantity, unitPrice = unitPrice, total = total)
                }
            )

            val id = expenseRepository.add(input)
            analytics.log(
                Events.EXPENSE_SAVED,
                Params.SOURCE to Sources.RECEIPT, Params.IS_NEW to true, Params.IS_SPLIT to (split != null),
                Params.COUNT to input.lineItems.size
            )
            uiState.value = uiState.value.copy(isSaving = false, savedExpenseId = id)
        }
    }
}
