package dev.similin.finlog

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import dev.similin.finlog.data.backup.ReceiptPhotos
import dev.similin.finlog.data.local.database.databaseDispatcher
import dev.similin.finlog.data.local.database.read
import dev.similin.finlog.data.models.DefaultCategories
import dev.similin.finlog.data.models.ExpenseInput
import dev.similin.finlog.data.models.Money
import dev.similin.finlog.data.repo.CategoryRepository
import dev.similin.finlog.data.repo.ExpenseRepository
import dev.similin.finlog.data.repo.PaymentMethodRepository
import dev.similin.finlog.database.FinlogDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** The dispatcher the app really uses, over Android's own SQLite. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DatabaseThreadTest {

    @Test
    fun `screens using the database at once neither block drawing nor mix up`() = runBlocking {
        val driver = AndroidSqliteDriver(FinlogDatabase.Schema, ApplicationProvider.getApplicationContext(), "threads.db")
        val database = FinlogDatabase(driver)
        val categories = CategoryRepository(database)
        val methods = PaymentMethodRepository(database)
        val expenses = ExpenseRepository(database, ReceiptPhotos("/nowhere"))

        assertNotEquals(Looper.getMainLooper().thread, databaseDispatcher.read { Thread.currentThread() })

        withContext(Dispatchers.Default) {
            // Opening the app asks for this from several screens at once
            List(20) { async { categories.seedDefaultsIfNeeded(); methods.seedDefaultsIfNeeded() } }.awaitAll()
            assertEquals(DefaultCategories.seeds.size, categories.getAll().size)

            val day = LocalDate(2026, 12, 17)
            val input = ExpenseInput(Money(100, "INR"), categories.getAll().first().id, methods.getAll().first().id, "Cafe", null, day)
            val ids = List(100) { async { expenses.getRecent(5); expenses.add(input) } }.awaitAll()
            assertEquals(100, ids.toSet().size)
            assertEquals(Money(10000, "INR"), expenses.getTotalBetween(day, day, "INR"))
        }
        driver.close()
    }
}
