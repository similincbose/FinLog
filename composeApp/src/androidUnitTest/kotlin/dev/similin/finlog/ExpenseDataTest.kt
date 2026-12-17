package dev.similin.finlog

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.russhwolf.settings.MapSettings
import dev.similin.finlog.data.backup.ReceiptPhotos
import dev.similin.finlog.data.local.preference.AppPreference
import dev.similin.finlog.data.models.ExpenseInput
import dev.similin.finlog.data.models.Money
import dev.similin.finlog.data.models.ParsedReceipt
import dev.similin.finlog.data.repo.CategoryRepository
import dev.similin.finlog.data.repo.ExpenseRepository
import dev.similin.finlog.data.repo.PaymentMethodRepository
import dev.similin.finlog.data.repo.PeopleRepository
import dev.similin.finlog.database.FinlogDatabase
import dev.similin.finlog.ui.addexpense.AddExpenseViewModel
import dev.similin.finlog.ui.home.HomeViewModel
import dev.similin.finlog.ui.insights.InsightsViewModel
import dev.similin.finlog.ui.receiptreview.ReceiptReviewViewModel
import dev.similin.finlog.ui.transactions.TransactionsViewModel
import dev.similin.finlog.utils.receipt.PendingReceiptHolder
import dev.similin.finlog.utils.receipt.ScannedReceipt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import java.io.File
import java.nio.file.Files
import kotlin.coroutines.CoroutineContext
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock

@OptIn(ExperimentalCoroutinesApi::class)
class ExpenseDataTest {

    private val folder: File = Files.createTempDirectory("finlog-photos").toFile()
    private val today = Clock.System.todayIn(TimeZone.currentSystemDefault())
    private val database = FinlogDatabase(JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { FinlogDatabase.Schema.create(it) })
    private val photos = ReceiptPhotos(folder.path)
    private val expenses = ExpenseRepository(database, photos, Dispatchers.Unconfined)
    private val categories = CategoryRepository(database, Dispatchers.Unconfined)
    private val methods = PaymentMethodRepository(database, Dispatchers.Unconfined)
    private val people = PeopleRepository(database, Dispatchers.Unconfined)
    private val prefs = AppPreference(MapSettings())

    @BeforeTest fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
        folder.deleteRecursively()
    }

    private suspend fun spend(amount: Money, merchant: String = "Cafe", photo: String? = null, date: LocalDate = today): Long {
        categories.seedDefaultsIfNeeded()
        methods.seedDefaultsIfNeeded()
        return expenses.add(
            ExpenseInput(amount, categories.getAll().first().id, methods.getAll().first().id, merchant, null, date, photo)
        )
    }

    private fun photo(name: String) = photos.pathOf(name).also { photos.write(it, byteArrayOf(1)) }

    @Test
    fun `totals count one currency at a time`() = runTest {
        spend(Money(50000, "INR"))
        spend(Money(20000, "INR"))
        spend(Money(900, "USD"))

        fun home() = HomeViewModel(expenses, categories, methods, people, prefs).uiState.value
        fun insights() = InsightsViewModel(expenses, categories, prefs).uiState.value

        assertEquals(Money(70000, "INR"), home().monthTotal)
        assertEquals(Money(70000, "INR"), home().todayTotal)
        assertEquals(2, home().transactionCountThisMonth)
        assertEquals(3, home().recentExpenses.size)

        prefs.currencyCode = "USD"
        assertEquals(Money(900, "USD"), home().monthTotal)
        assertEquals(1, home().transactionCountThisMonth)
        val state = insights()
        assertEquals(Money(900, "USD"), state.monthTotal)
        assertEquals(Money(900, "USD"), state.largestTransaction?.amount)
        assertEquals(listOf(Money(900, "USD")), state.months.map { it.total })
        assertEquals(listOf(Money(900, "USD")), state.categoryBreakdown.map { it.total })
        assertEquals(1, state.transactionCount)
    }

    @Test
    fun `editing keeps the expense's own currency`() = runTest {
        val id = spend(Money(50000, "INR"))
        // Yen have no decimals, so the amount would also change by a factor of 100
        prefs.currencyCode = "JPY"

        val form = AddExpenseViewModel(id, expenses, categories, methods, people, prefs)
        assertEquals("INR", form.uiState.value.currencyCode)
        form.onNotesChange("with Asha")
        form.save()
        assertEquals(Money(50000, "INR"), expenses.getById(id)?.amount)

        val fresh = AddExpenseViewModel(null, expenses, categories, methods, people, prefs)
        fresh.onAmountChange("700")
        fresh.save()
        assertEquals(Money(700, "JPY"), expenses.getById(fresh.uiState.value.savedExpenseId!!)?.amount)
    }

    @Test
    fun `a receipt photo goes with its last expense`() = runTest {
        val shared = photo("shared.jpg")
        val first = spend(Money(100, "INR"), photo = shared)
        // The same photo, seen from where the folder was before an app update
        val second = spend(Money(100, "INR"), photo = "/old/place/shared.jpg")
        spend(Money(100, "INR"), photo = photo("other.jpg"))

        expenses.delete(first)
        assertEquals(setOf("shared.jpg", "other.jpg"), photos.names())
        expenses.delete(second)
        assertEquals(setOf("other.jpg"), photos.names())
    }

    @Test
    fun `opening the app removes only photos no expense has`() = runTest {
        ExpenseRepository(database, ReceiptPhotos("/nowhere"), Dispatchers.Unconfined).removeUnusedPhotos()
        photo("kept.jpg")
        spend(Money(100, "INR"), photo = "/old/place/kept.jpg")
        photo("left-behind.jpg")
        photo("half.jpg.part")
        expenses.removeUnusedPhotos()
        assertEquals(setOf("kept.jpg"), photos.names())
    }

    @Test
    fun `leaving the review deletes the photo, saving keeps it`() = runTest {
        categories.seedDefaultsIfNeeded()
        methods.seedDefaultsIfNeeded()
        fun review(name: String, act: (ReceiptReviewViewModel) -> Unit) {
            val holder = PendingReceiptHolder().apply { set(ScannedReceipt(photo(name), ParsedReceipt(null, null, Money(4200, "INR"), null, null, null, null, null, emptyList(), emptySet(), false))) }
            val store = ViewModelStore()
            val factory = object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    ReceiptReviewViewModel(holder, expenses, categories, methods, people, prefs, photos) as T
            }
            act(ViewModelProvider(store, factory)[ReceiptReviewViewModel::class.java])
            store.clear()
        }
        review("abandoned.jpg") { }
        assertEquals(emptySet(), photos.names())
        review("saved.jpg") { it.save() }
        assertEquals(setOf("saved.jpg"), photos.names())
        assertEquals(1, expenses.getFiltered().size)
    }

    /** Holds work back until told, like a database that is slow to answer. */
    private class HeldDispatcher : CoroutineDispatcher() {
        val waiting = ArrayDeque<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { waiting += block }
        fun runAll() { while (waiting.isNotEmpty()) waiting.removeFirst().run() }
    }

    @Test
    fun `a slow answer never replaces the one to the latest search`() = runTest {
        spend(Money(100, "INR"), "Cafe")
        spend(Money(100, "INR"), "Cab")
        val held = HeldDispatcher()
        val screen = TransactionsViewModel(ExpenseRepository(database, photos, held), categories, methods)
        held.runAll()
        assertEquals(2, screen.uiState.value.expenses.size)

        screen.onSearchQueryChange("Cab")
        screen.onSearchQueryChange("Cafe")
        // The answers arrive in the wrong order
        while (held.waiting.isNotEmpty()) held.waiting.removeLast().run()
        assertEquals(listOf("Cafe"), screen.uiState.value.expenses.map { it.merchant })
        assertTrue(!screen.uiState.value.isLoading)
    }

    @Test
    fun `an expense is saved even if its screen closes meanwhile`() = runTest {
        categories.seedDefaultsIfNeeded()
        methods.seedDefaultsIfNeeded()
        val held = HeldDispatcher()
        val store = ViewModelStore()
        val slow = ExpenseRepository(database, photos, held)
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                AddExpenseViewModel(null, slow, categories, methods, people, prefs) as T
        }
        val form = ViewModelProvider(store, factory)[AddExpenseViewModel::class.java]
        form.onAmountChange("12")
        form.save()
        form.save()
        store.clear()
        held.runAll()
        assertEquals(listOf(Money(1200, "INR")), expenses.getFiltered().map { it.amount })
    }
}
