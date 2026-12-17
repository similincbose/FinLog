package dev.similin.finlog.ui.insights

import kotlinx.datetime.monthsUntil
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
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.todayIn
import kotlin.math.roundToInt
import kotlin.time.Clock
import dev.similin.finlog.data.local.preference.AppPreference
import dev.similin.finlog.data.models.Category
import dev.similin.finlog.data.models.Expense
import dev.similin.finlog.data.models.Money
import dev.similin.finlog.data.repo.CategoryRepository
import dev.similin.finlog.data.repo.ExpenseRepository
import dev.similin.finlog.utils.date.DateRange
import dev.similin.finlog.utils.date.asDayMonth
import dev.similin.finlog.utils.date.asMonthYear
import dev.similin.finlog.utils.date.firstOfMonth
import dev.similin.finlog.utils.date.monthRange

class InsightsViewModel(
    private val expenseRepository: ExpenseRepository,
    private val categoryRepository: CategoryRepository,
    private val prefs: AppPreference,
    private val analytics: Analytics = NoAnalytics,
    private val today: () -> LocalDate = { Clock.System.todayIn(TimeZone.currentSystemDefault()) }
) : ViewModel() {

    /** [month] is its first day. */
    data class MonthTotal(val month: LocalDate, val total: Money)

    /** [previous] covers the same days as [InsightsUiState.previousTotal]. */
    data class CategoryBreakdown(val category: Category, val total: Money, val previous: Money, val shareOfTotal: Float) {
        val changePercent: Int? get() = percentChange(previous, total)
    }

    data class InsightsUiState(
        val isLoading: Boolean = true,
        val today: LocalDate,
        /** The month being shown, as its first day. */
        val month: LocalDate,
        /** Every month from the first expense to now, oldest first. */
        val months: List<MonthTotal> = emptyList(),
        val monthTotal: Money = Money.zero("INR"),
        val previousTotal: Money = Money.zero("INR"),
        /** What [previousTotal] is, to follow "more than". Null when nothing was spent, so there is nothing to compare with. */
        val previousLabel: String? = null,
        val averageDailySpend: Money = Money.zero("INR"),
        val transactionCount: Long = 0,
        val largestTransaction: Expense? = null,
        val categoryBreakdown: List<CategoryBreakdown> = emptyList()
    ) {
        val isCurrentMonth: Boolean get() = month == today.firstOfMonth()

        val changePercent: Int? get() = percentChange(previousTotal, monthTotal)
    }

    var uiState = mutableStateOf(today().let { InsightsUiState(today = it, month = it.firstOfMonth()) })
        private set

    private var loading: Job? = null

    init {
        load()
    }

    /** Called each time the screen is shown. Stays on the month being viewed. */
    fun load() = show(uiState.value.month)

    fun selectMonth(month: LocalDate) {
        analytics.log(Events.MONTH_SELECTED, Params.MONTHS_AGO to month.monthsUntil(today().firstOfMonth()))
        show(month)
    }

    private fun show(requested: LocalDate) {
        // Only the last tapped month may land
        loading?.cancel()
        loading = viewModelScope.launch {
            val currency = prefs.currencyCode
            val today = today()
            val months = months(today, currency)
            val month = requested.takeIf { wanted -> months.any { it.month == wanted } } ?: today.firstOfMonth()

            val isCurrent = month == today.firstOfMonth()
            val range = monthRange(month).let { if (isCurrent) it.copy(end = today) else it }
            val wholeBefore = monthRange(month.minus(1, DateTimeUnit.MONTH))
            val sameDays = if (isCurrent) sameDaysOf(wholeBefore, today) else wholeBefore
            val spentInSameDays = expenseRepository.getTotalBetween(sameDays.start, sameDays.end, currency)
            // Nothing logged that early, such as when a statement starts mid-month: the whole month still says something
            val before = if (spentInSameDays.isZero) wholeBefore else sameDays
            val previousTotal = if (spentInSameDays.isZero) expenseRepository.getTotalBetween(before.start, before.end, currency) else spentInSameDays

            val total = expenseRepository.getTotalBetween(range.start, range.end, currency)
            val days = range.start.daysUntil(range.end) + 1

            uiState.value = InsightsUiState(
                isLoading = false,
                today = today,
                month = month,
                months = months,
                monthTotal = total,
                previousTotal = previousTotal,
                previousLabel = when {
                    previousTotal.isZero -> null
                    before != wholeBefore -> "you'd spent by ${before.end.asDayMonth()}"
                    range == monthRange(month) -> before.start.asMonthYear()
                    else -> "all of ${before.start.asMonthYear()}"
                },
                averageDailySpend = Money(total.minorUnits / days, currency),
                transactionCount = expenseRepository.getCountBetween(range.start, range.end, currency),
                largestTransaction = expenseRepository.getLargestBetween(range.start, range.end, currency),
                categoryBreakdown = breakdown(range, before, total)
            )
        }
    }

    private suspend fun months(today: LocalDate, currency: String): List<MonthTotal> {
        val totals = expenseRepository.getMonthlyTotals(currency)
        val current = today.firstOfMonth()
        // An expense can be dated ahead, such as next month's rent
        val last = maxOf(current, totals.keys.maxOrNull() ?: current)
        return generateSequence(minOf(current, totals.keys.minOrNull() ?: current)) { it.plus(1, DateTimeUnit.MONTH) }
            .takeWhile { it <= last }
            .map { MonthTotal(it, Money(totals[it] ?: 0L, currency)) }
            .toList()
    }

    /** [month] cut off at the same day while the current month is unfinished, so like is compared with like. */
    private fun sameDaysOf(month: DateRange, today: LocalDate): DateRange =
        if (today == monthRange(today).end) month
        else month.copy(end = minOf(month.end, month.start.plus(today.day - 1, DateTimeUnit.DAY)))

    /** Highest first, then what was spent on before but not this time. */
    private suspend fun breakdown(range: DateRange, before: DateRange, total: Money): List<CategoryBreakdown> {
        val now = expenseRepository.getCategoryTotalsBetween(range.start, range.end, total.currencyCode)
        val previous = expenseRepository.getCategoryTotalsBetween(before.start, before.end, total.currencyCode).toMap()
        val gone = previous.keys - now.map { it.first }.toSet()
        return (now + gone.map { it to 0L }).mapNotNull { (categoryId, spent) ->
            CategoryBreakdown(
                category = categoryRepository.findById(categoryId) ?: return@mapNotNull null,
                total = Money(spent, total.currencyCode),
                previous = Money(previous[categoryId] ?: 0L, total.currencyCode),
                shareOfTotal = if (total.minorUnits > 0) spent.toFloat() / total.minorUnits else 0f
            )
        }
    }
}

private fun percentChange(from: Money, to: Money): Int? =
    if (from.isZero) null else ((to - from).minorUnits * 100.0 / from.minorUnits).roundToInt()
