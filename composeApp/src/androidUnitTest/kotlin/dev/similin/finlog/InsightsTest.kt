package dev.similin.finlog

import dev.similin.finlog.data.backup.ReceiptPhotos
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.russhwolf.settings.MapSettings
import dev.similin.finlog.data.local.preference.AppPreference
import dev.similin.finlog.data.models.ExpenseInput
import dev.similin.finlog.data.models.Money
import dev.similin.finlog.data.repo.CategoryRepository
import dev.similin.finlog.data.repo.ExpenseRepository
import dev.similin.finlog.data.repo.PaymentMethodRepository
import dev.similin.finlog.database.FinlogDatabase
import dev.similin.finlog.ui.insights.InsightsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class InsightsTest {

    private val database = FinlogDatabase(JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { FinlogDatabase.Schema.create(it) })
    private val expenses = ExpenseRepository(database, ReceiptPhotos("/nowhere"), Dispatchers.Unconfined)
    private val categories = CategoryRepository(database, Dispatchers.Unconfined)
    private val methods = PaymentMethodRepository(database, Dispatchers.Unconfined)

    @BeforeTest fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @AfterTest fun tearDown() = Dispatchers.resetMain()

    private fun inr(minor: Long) = Money(minor, "INR")

    private suspend fun spend(date: String, rupees: Long, category: String = "Food") {
        categories.seedDefaultsIfNeeded()
        methods.seedDefaultsIfNeeded()
        val categoryId = categories.getAll().first { it.name == category }.id
        expenses.add(ExpenseInput(inr(rupees * 100), categoryId, methods.getAll().first().id, null, null, LocalDate.parse(date)))
    }

    private fun screen(today: String) = InsightsViewModel(expenses, categories, AppPreference(MapSettings())) { LocalDate.parse(today) }

    @Test
    fun `an unfinished month is compared with the same days of the last`() = runTest {
        spend("2026-09-10", 50)
        spend("2026-11-17", 200)
        spend("2026-11-18", 900)
        spend("2026-11-30", 100, "Bills")
        spend("2026-12-17", 340)
        val screen = screen("2026-12-17")

        val now = screen.uiState.value
        assertEquals(listOf(50L, 0, 1200, 340).map { inr(it * 100) }, now.months.map { it.total })
        assertEquals(listOf(inr(34000), inr(20000)), listOf(now.monthTotal, now.previousTotal))
        assertEquals("you'd spent by 17 Nov", now.previousLabel)
        assertEquals(70, now.changePercent)
        assertEquals(inr(2000), now.averageDailySpend)
        assertEquals(listOf("Food"), now.categoryBreakdown.map { it.category.name })

        // A finished month is compared with the whole month before it, or with nothing when that is empty
        screen.selectMonth(LocalDate(2026, 11, 1))
        val november = screen.uiState.value
        assertEquals(inr(120000), november.monthTotal)
        assertNull(november.previousLabel)
        assertNull(november.changePercent)
        assertEquals(inr(4000), november.averageDailySpend)
        assertEquals(inr(90000), november.largestTransaction?.spent)

        screen.selectMonth(LocalDate(2026, 9, 1))
        assertNull(screen.uiState.value.previousLabel)

        // Coming back to the screen stays on the month being viewed
        spend("2026-09-11", 25)
        screen.load()
        assertEquals(LocalDate(2026, 9, 1), screen.uiState.value.month)
        assertEquals(inr(7500), screen.uiState.value.monthTotal)
    }

    @Test
    fun `with nothing logged as early last month the whole of it is used`() = runTest {
        spend("2026-11-18", 400)
        spend("2026-11-27", 100, "Bills")
        spend("2026-12-05", 900)
        spend("2026-12-06", 145, "Shopping")
        val state = screen("2026-12-17").uiState.value
        assertEquals("all of Nov 2026", state.previousLabel)
        assertEquals(109, state.changePercent)
        assertEquals(
            listOf("Food" to 125, "Shopping" to null, "Bills" to -100),
            state.categoryBreakdown.map { it.category.name to it.changePercent }
        )
    }

    @Test
    fun `categories dropped since last month are still listed`() = runTest {
        spend("2026-11-30", 100, "Bills")
        spend("2026-12-31", 40)
        val state = screen("2026-12-31").uiState.value
        assertEquals("Nov 2026", state.previousLabel)
        assertEquals(listOf("Food" to inr(4000), "Bills" to inr(0)), state.categoryBreakdown.map { it.category.name to it.total })
        assertEquals(inr(10000), state.categoryBreakdown[1].previous)
    }

    @Test
    fun `short months and an empty log hold up`() = runTest {
        val empty = screen("2026-12-17").uiState.value
        assertEquals(1, empty.months.size)
        assertNull(empty.previousLabel)

        spend("2027-02-28", 10)
        spend("2027-04-05", 5) // dated ahead
        val march = screen("2027-03-30").uiState.value
        assertEquals("all of Feb 2027", march.previousLabel)
        assertEquals(inr(1000), march.previousTotal)
        assertEquals(3, march.months.size)
    }
}
