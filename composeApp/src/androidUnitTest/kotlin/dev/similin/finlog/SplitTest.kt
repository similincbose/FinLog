package dev.similin.finlog

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.russhwolf.settings.MapSettings
import dev.similin.finlog.data.backup.BackupRepository
import dev.similin.finlog.data.backup.ReceiptPhotos
import dev.similin.finlog.data.local.preference.AppPreference
import dev.similin.finlog.data.models.ExpenseInput
import dev.similin.finlog.data.models.LineItemInput
import dev.similin.finlog.data.models.Money
import dev.similin.finlog.data.models.Person
import dev.similin.finlog.data.models.SplitDraft
import dev.similin.finlog.data.models.SplitInput
import dev.similin.finlog.data.models.SplitResult
import dev.similin.finlog.data.models.splitEqually
import dev.similin.finlog.data.repo.CategoryRepository
import dev.similin.finlog.data.repo.ExpenseRepository
import dev.similin.finlog.data.repo.PaymentMethodRepository
import dev.similin.finlog.data.repo.PeopleRepository
import dev.similin.finlog.database.FinlogDatabase
import dev.similin.finlog.ui.addexpense.AddExpenseViewModel
import dev.similin.finlog.ui.expensedetail.ExpenseDetailViewModel
import dev.similin.finlog.utils.export.CsvExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SplitTest {

    private val day = LocalDate(2026, 12, 16)
    private fun inr(minorUnits: Long) = Money(minorUnits, "INR")

    private class App(val database: FinlogDatabase = newDatabase()) {
        val expenses = ExpenseRepository(database, ReceiptPhotos("/nowhere"), Dispatchers.Unconfined)
        val categories = CategoryRepository(database, Dispatchers.Unconfined)
        val paymentMethods = PaymentMethodRepository(database, Dispatchers.Unconfined)
        val people = PeopleRepository(database, Dispatchers.Unconfined)
        val prefs = AppPreference(MapSettings())
        val backups = BackupRepository(database, prefs, ReceiptPhotos("/nowhere"), Json { ignoreUnknownKeys = true })

        suspend fun seed() = apply {
            categories.seedDefaultsIfNeeded()
            paymentMethods.seedDefaultsIfNeeded()
        }

        suspend fun person(name: String): Person {
            assertNull(people.saveName(null, name))
            return people.getAll().first { it.name == name }
        }
    }

    private suspend fun App.input(amount: Money, split: SplitInput? = null) = ExpenseInput(
        amount = amount,
        categoryId = categories.getAll().first().id,
        paymentMethodId = paymentMethods.getAll().first().id,
        merchant = "Cafe",
        notes = null,
        date = day,
        split = split
    )

    private suspend fun App.balances() = people.getBalances().associate { it.person.name to it.amount }

    @Test
    fun `equal parts always add up to the amount`() {
        assertEquals(listOf(inr(3334), inr(3333), inr(3333)), inr(10000).splitEqually(3))
        assertEquals(listOf(inr(1), inr(0)), inr(1).splitEqually(2))
    }

    @Test
    fun `balances follow who paid and settling up`() = runTest {
        val app = App().seed()
        val asha = app.person("Asha")
        val ravi = app.person("Ravi")

        // You paid 900 for three
        app.expenses.add(app.input(inr(90000), SplitInput(null, inr(30000), mapOf(asha.id to inr(30000), ravi.id to inr(30000)))))
        assertEquals(mapOf("Asha" to inr(30000), "Ravi" to inr(30000)), app.balances())

        // Asha paid 1000 for three: only your part is between you and her
        val second = app.expenses.add(
            app.input(inr(100000), SplitInput(asha.id, inr(40000), mapOf(asha.id to inr(30000), ravi.id to inr(30000))))
        )
        assertEquals(mapOf("Asha" to inr(-10000), "Ravi" to inr(30000)), app.balances())

        app.people.settle(asha.id, inr(-10000), day)
        app.people.settle(ravi.id, inr(10000), day)
        assertEquals(mapOf("Ravi" to inr(20000)), app.balances())

        app.people.deleteSettlement(app.people.getSettlements().first { it.person == asha }.id)
        assertEquals(inr(-10000), app.balances()["Asha"])

        // Deleting the expense takes its shares along
        app.expenses.delete(second)
        assertEquals(mapOf("Asha" to inr(30000), "Ravi" to inr(20000)), app.balances())
    }

    @Test
    fun `currencies are never added together`() = runTest {
        val app = App().seed()
        val asha = app.person("Asha")
        app.expenses.add(app.input(inr(200), SplitInput(null, inr(100), mapOf(asha.id to inr(100)))))
        app.expenses.add(app.input(Money(400, "USD"), SplitInput(asha.id, Money(200, "USD"), mapOf(asha.id to Money(200, "USD")))))
        assertEquals(setOf(inr(100), Money(-200, "USD")), app.people.getBalances().map { it.amount }.toSet())
    }

    @Test
    fun `totals count only your share`() = runTest {
        val app = App().seed()
        val asha = app.person("Asha")
        app.expenses.add(app.input(inr(50000)))
        app.expenses.add(app.input(inr(90000), SplitInput(null, inr(30000), mapOf(asha.id to inr(60000)))))

        assertEquals(inr(80000), app.expenses.getTotalBetween(day, day, "INR"))
        assertEquals(80000, app.expenses.getCategoryTotalsBetween(day, day, "INR").single().second)
        assertEquals(80000, app.expenses.getDailyTotalsBetween(day, day, "INR").values.single())
        assertEquals(inr(50000), app.expenses.getLargestBetween(day, day, "INR")!!.spent)
        assertEquals(inr(80000), app.expenses.getFiltered().map { it.spent }.reduce(Money::plus))

        val csv = CsvExporter.build(app.expenses.getFiltered())
        assertTrue("900.00,INR,Cash,,300.00,You" in csv, csv)
    }

    @Test
    fun `people in use can't be removed and names stay unique`() = runTest {
        val app = App().seed()
        val asha = app.person("Asha")
        val ravi = app.person("Ravi")
        assertNotNull(app.people.saveName(null, "asha"))
        assertNotNull(app.people.saveName(null, "you"))
        assertNotNull(app.people.saveName(ravi.id, "Asha"))
        assertNull(app.people.saveName(ravi.id, "ravi"))

        app.expenses.add(app.input(inr(200), SplitInput(asha.id, inr(200), emptyMap())))
        assertFalse(app.people.delete(asha.id))
        assertTrue(app.people.delete(ravi.id))
    }

    @Test
    fun `the form checks a split before saving`() {
        val asha = Person(1, "Asha")
        val ravi = Person(2, "Ravi")
        val off = SplitDraft(listOf(asha, ravi))
        assertEquals(SplitResult.NotSplit, off.resolve(inr(1000)))

        val on = off.turnedOn(true)
        assertIs<SplitResult.Invalid>(on.resolve(inr(1000)), "nobody else chosen")
        assertIs<SplitResult.Invalid>(on.toggled(null).resolve(inr(1000)), "nobody at all")
        assertIs<SplitResult.Invalid>(on.toggled(null).toggled(1).copy(paidBy = 1).resolve(inr(1000)), "not your expense")

        val three = on.toggled(1).toggled(2)
        assertEquals(
            SplitResult.Valid(SplitInput(null, inr(334), mapOf(1L to inr(333), 2L to inr(333)))),
            three.resolve(inr(1000))
        )
        // Someone else covered all of your cost
        assertEquals(SplitResult.Valid(SplitInput(1, inr(1000), emptyMap())), on.copy(paidBy = 1).resolve(inr(1000)))

        val custom = three.customised(true, inr(1000))
        assertIs<SplitResult.Valid>(custom.resolve(inr(1000)))
        val uneven = custom.copy(customTexts = mapOf(null to "5", 1L to "3", 2L to ""))
        assertEquals(SplitResult.Invalid("₹2.00 still to assign"), uneven.resolve(inr(1000)))
        assertEquals(SplitResult.Invalid("Shares are ₹1.00 too much"), uneven.resolve(inr(700)))
    }

    @Test
    fun `saved people are only suggested until chosen`() {
        val asha = Person(1, "Asha")
        val ravi = Person(2, "Ravi")

        // Even a single saved person isn't put on the bill
        val one = SplitDraft(listOf(asha)).turnedOn(true)
        assertEquals(emptyList(), one.onBill)
        assertEquals(listOf(asha), one.suggestions)

        val chosen = SplitDraft(listOf(asha, ravi)).turnedOn(true).toggled(1)
        assertEquals(listOf(asha), chosen.onBill)
        assertEquals(listOf(ravi), chosen.suggestions)
        assertEquals(emptyList(), chosen.toggled(1).onBill)

        // Whoever paid stays, even sharing none of it
        assertEquals(listOf(asha), chosen.copy(paidBy = 1).toggled(1).onBill)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `a person added on one bill is not on the next`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            val app = App().seed()
            fun form() = AddExpenseViewModel(null, app.expenses, app.categories, app.paymentMethods, app.people, app.prefs)
            val first = form()
            assertNull(first.addPerson("Asha"))
            assertEquals(listOf("Asha"), first.uiState.value.split.onBill.map { it.name })

            val next = form()
            next.onSplitChange(next.uiState.value.split.turnedOn(true))
            assertEquals(emptyList(), next.uiState.value.split.onBill)
            assertEquals(listOf("Asha"), next.uiState.value.split.suggestions.map { it.name })

            // Typing a saved name picks that person instead of failing or adding a twin
            assertNull(next.addPerson("asha"))
            assertEquals(listOf("Asha"), next.uiState.value.split.onBill.map { it.name })
            assertEquals(1, app.people.getAll().size)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `editing keeps the split and the receipt`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            val app = App().seed()
            val asha = app.person("Asha")
            for (shares in listOf(5000L to 5000L, 7000L to 3000L)) {
                val id = app.expenses.add(
                    app.input(inr(10000), SplitInput(asha.id, inr(shares.first), mapOf(asha.id to inr(shares.second)))).copy(
                        receiptImagePath = "/r/receipt_1.jpg",
                        tax = inr(500),
                        receiptNumber = "A-1",
                        lineItems = listOf(LineItemInput("Dosa", 2.0, inr(5000), inr(10000)))
                    )
                )
                val before = app.expenses.getById(id)!!
                val form = AddExpenseViewModel(id, app.expenses, app.categories, app.paymentMethods, app.people, app.prefs)
                assertEquals(shares.first != shares.second, form.uiState.value.split.isCustom)
                form.onNotesChange("edited")
                form.save()

                val after = app.expenses.getById(id)!!
                assertEquals("edited", after.notes)
                assertEquals(before.split, after.split)
                assertEquals(before.receiptImagePath, after.receiptImagePath)
                assertEquals(before.tax, after.tax)
                assertEquals(before.receiptNumber, after.receiptNumber)
                assertEquals(before.lineItems.map { it.copy(id = 0) }, after.lineItems.map { it.copy(id = 0) })
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `splits travel with a backup`() = runTest {
        val old = App().seed()
        val asha = old.person("Asha")
        val id = old.expenses.add(old.input(inr(10000), SplitInput(asha.id, inr(4000), mapOf(asha.id to inr(6000)))))
        old.people.settle(asha.id, inr(-1000), day, id)

        val new = App().seed()
        new.person("Someone else")
        new.backups.restore(old.backups.export().text) { null }
        assertEquals(old.expenses.getById(id), new.expenses.getById(id))
        assertEquals(old.people.getSettlements(), new.people.getSettlements())
        assertEquals(mapOf("Asha" to inr(-3000)), new.balances())
        assertEquals(inr(-3000), new.people.getDebts(new.expenses.getById(id)!!).single().remaining)
    }

    @Test
    fun `settling one bill leaves the others open`() = runTest {
        val app = App().seed()
        val asha = app.person("Asha")
        val ravi = app.person("Ravi")
        suspend fun debts(id: Long) = app.people.getDebts(app.expenses.getById(id)!!)
        suspend fun open(id: Long) = debts(id).associate { it.person.name to it.remaining }

        val split = SplitInput(null, inr(30000), mapOf(asha.id to inr(30000), ravi.id to inr(30000)))
        val lunch = app.expenses.add(app.input(inr(90000), split))
        val taxi = app.expenses.add(app.input(inr(50000), SplitInput(asha.id, inr(20000), mapOf(asha.id to inr(30000)))))
        assertEquals(mapOf("Asha" to inr(30000), "Ravi" to inr(30000)), open(lunch))
        assertEquals(mapOf("Asha" to inr(-20000)), open(taxi))

        app.people.settle(asha.id, inr(30000), day, lunch)
        assertEquals(mapOf("Asha" to inr(0), "Ravi" to inr(30000)), open(lunch))
        assertEquals(mapOf("Asha" to inr(-20000)), open(taxi))
        assertEquals(mapOf("Asha" to inr(-20000), "Ravi" to inr(30000)), app.balances())
        assertEquals("Cafe", app.people.getSettlements().single().expenseName)

        // A payment towards the whole balance settles no particular bill
        app.people.settle(ravi.id, inr(30000), day)
        assertEquals(inr(30000), open(lunch)["Ravi"])

        // Raising a settled bill opens only the difference
        app.expenses.update(lunch, app.input(inr(100000), split.copy(shares = mapOf(asha.id to inr(40000), ravi.id to inr(30000)))))
        assertEquals(inr(10000), open(lunch)["Asha"])
        // Taken off the bill after paying: that money is theirs again
        app.expenses.update(lunch, app.input(inr(60000), split.copy(shares = mapOf(ravi.id to inr(30000)))))
        assertEquals(inr(-30000), open(lunch)["Asha"])

        app.expenses.delete(lunch)
        assertEquals(mapOf("Asha" to inr(-20000), "Ravi" to inr(-30000)), app.balances())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `a bill can be settled and undone from its screen`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            val app = App().seed()
            val asha = app.person("Asha")
            val id = app.expenses.add(app.input(inr(1000), SplitInput(asha.id, inr(500), mapOf(asha.id to inr(500)))))
            val screen = ExpenseDetailViewModel(id, app.expenses, app.people)

            val debt = screen.uiState.value.debts.single()
            assertEquals(inr(-500), debt.remaining)
            assertEquals(inr(0), screen.balanceAfter(debt))
            screen.settle(debt)
            assertTrue(screen.uiState.value.debts.single().remaining.isZero)
            assertTrue(app.balances().isEmpty())

            screen.undoSettle(screen.uiState.value.debts.single())
            assertEquals(inr(-500), screen.uiState.value.debts.single().remaining)
            assertEquals(mapOf("Asha" to inr(-500)), app.balances())
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `upgrading keeps settlements made before bills could be settled`() = runTest {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        version1.forEach { driver.execute(null, it, 0) }
        FinlogDatabase.Schema.migrate(driver, 1, 2)
        driver.execute(null, "INSERT INTO person VALUES (1, 'Asha')", 0)
        driver.execute(null, "INSERT INTO settlement VALUES (1, 1, 500, 'INR', '2026-12-16')", 0)
        FinlogDatabase.Schema.migrate(driver, 2, FinlogDatabase.Schema.version)

        val app = App(FinlogDatabase(driver))
        assertEquals(inr(500), app.people.getSettlements().single().received)
        assertEquals(mapOf("Asha" to inr(-500)), app.balances())
    }

    @Test
    fun `upgrading keeps every existing expense`() = runTest {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        version1.forEach { driver.execute(null, it, 0) }
        FinlogDatabase.Schema.migrate(driver, 1, FinlogDatabase.Schema.version)
        assertEquals(4, FinlogDatabase.Schema.version)

        val app = App(FinlogDatabase(driver))
        val existing = app.expenses.getFiltered().single()
        assertEquals("soofi", existing.merchant)
        assertNull(existing.split)
        assertEquals(inr(65000), app.expenses.getTotalBetween(day, day, "INR"))

        val asha = app.person("Asha")
        app.expenses.update(existing.id, app.input(inr(65000), SplitInput(null, inr(32500), mapOf(asha.id to inr(32500)))))
        assertEquals(mapOf("Asha" to inr(32500)), app.balances())
    }

    private companion object {
        fun newDatabase(): FinlogDatabase {
            val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
            FinlogDatabase.Schema.create(driver)
            return FinlogDatabase(driver)
        }

        /** The tables as version 1 shipped them, written out so later changes can't alter what is migrated. */
        val version1 = listOf(
            """CREATE TABLE category (id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL,
                icon_key TEXT NOT NULL, color_hex TEXT NOT NULL, sort_order INTEGER NOT NULL,
                is_default INTEGER NOT NULL DEFAULT 0)""",
            """CREATE TABLE payment_method (id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL,
                sort_order INTEGER NOT NULL, is_default INTEGER NOT NULL DEFAULT 0)""",
            """CREATE TABLE expense (id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT, amount_minor_units INTEGER NOT NULL,
                currency_code TEXT NOT NULL, category_id INTEGER NOT NULL REFERENCES category(id),
                payment_method_id INTEGER NOT NULL REFERENCES payment_method(id), merchant TEXT, notes TEXT,
                expense_date TEXT NOT NULL, receipt_image_path TEXT, subtotal_minor_units INTEGER,
                tax_minor_units INTEGER, discount_minor_units INTEGER, receipt_number TEXT,
                needs_review INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)""",
            """CREATE TABLE line_item (id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT,
                expense_id INTEGER NOT NULL REFERENCES expense(id) ON DELETE CASCADE, name TEXT NOT NULL,
                quantity REAL, unit_price_minor_units INTEGER, total_minor_units INTEGER)""",
            "INSERT INTO category VALUES (1, 'Food', 'food', '#112233', 0, 1)",
            "INSERT INTO payment_method VALUES (1, 'Cash', 0, 1)",
            """INSERT INTO expense VALUES (7, 65000, 'INR', 1, 1, 'soofi', NULL, '2026-12-16', NULL, NULL, NULL,
                NULL, NULL, 0, 0, 0)"""
        )
    }
}
