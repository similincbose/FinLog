package dev.similin.finlog

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.russhwolf.settings.MapSettings
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import dev.similin.finlog.data.backup.BackupRepository
import dev.similin.finlog.data.backup.ReceiptPhotos
import dev.similin.finlog.data.local.preference.AppPreference
import dev.similin.finlog.data.models.ExpenseInput
import dev.similin.finlog.data.models.Money
import dev.similin.finlog.data.models.SplitInput
import dev.similin.finlog.data.repo.CategoryRepository
import dev.similin.finlog.data.repo.ExpenseRepository
import dev.similin.finlog.data.repo.PaymentMethodRepository
import dev.similin.finlog.data.repo.PeopleRepository
import dev.similin.finlog.database.FinlogDatabase
import dev.similin.finlog.ui.statement.ImportStatementViewModel
import dev.similin.finlog.ui.statement.ImportStatementViewModel.Choice
import dev.similin.finlog.ui.statement.PickedStatement
import dev.similin.finlog.utils.statement.AndroidStatementPdfReader
import dev.similin.finlog.utils.statement.Direction
import dev.similin.finlog.utils.statement.RowStatus
import dev.similin.finlog.utils.statement.Statement
import dev.similin.finlog.utils.statement.StatementCheck
import dev.similin.finlog.utils.statement.StatementException
import dev.similin.finlog.utils.statement.StatementPasswordException
import dev.similin.finlog.utils.statement.StatementReader
import dev.similin.finlog.utils.statement.categoryKeyFor
import dev.similin.finlog.utils.statement.merchantOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Draws statements as real PDFs, in the layouts banks use, and reads them back the way the app does. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class StatementTest {

    init {
        // Robolectric loads classes itself, which hides the SQLite driver from Java's own lookup
        java.sql.DriverManager.registerDriver(Class.forName("org.sqlite.JDBC").getDeclaredConstructor().newInstance() as java.sql.Driver)
    }

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val reader = StatementReader(AndroidStatementPdfReader(context))

    /** Text at a column: positive x is its left edge, negative its right edge, as amounts are right-aligned. */
    private class Cell(val x: Int, val text: String)
    private class Print(val y: Int, vararg val cells: Cell)

    private fun at(x: Int, text: String) = Cell(x, text)
    private fun to(x: Int, text: String) = Cell(-x, text)

    private fun pdf(vararg pages: List<Print>, password: String? = null): ByteArray {
        PDFBoxResourceLoader.init(context)
        return PDDocument().use { document ->
            for (prints in pages) {
                val page = PDPage().also(document::addPage)
                PDPageContentStream(document, page).use { stream ->
                    for (print in prints) for (cell in print.cells) {
                        val width = PDType1Font.HELVETICA.getStringWidth(cell.text) / 1000 * 8
                        stream.beginText()
                        stream.setFont(PDType1Font.HELVETICA, 8f)
                        stream.newLineAtOffset(if (cell.x >= 0) cell.x.toFloat() else -cell.x - width, 780f - print.y)
                        stream.showText(cell.text)
                        stream.endText()
                    }
                }
            }
            if (password != null) document.protect(StandardProtectionPolicy("owner", password, AccessPermission()).apply { encryptionKeyLength = 128 })
            ByteArrayOutputStream().also(document::save).toByteArray()
        }
    }

    private fun read(bytes: ByteArray, password: String? = null): Statement = runBlocking { reader.read(bytes, password, "INR") }
    private fun inr(minor: Long) = Money(minor, "INR")
    private fun december(day: Int) = LocalDate(2026, 12, day)
    private fun Statement.brief() = rows.map { Triple(it.date.day, it.direction, it.amount.minorUnits) }

    // region Layouts

    /** Value date, wrapped narration under the row, one summary table at the end, rows over two pages. */
    private fun bankPages(skipRow: Boolean = false): Array<List<Print>> {
        fun row(y: Int, day: String, text: String, ref: String, out: String?, into: String?, balance: String) = Print(
            y, *listOfNotNull(
                at(30, "$day/12/26"), at(80, text), at(290, ref), at(350, "$day/12/26"),
                out?.let { to(440, it) }, into?.let { to(500, it) }, to(570, balance)
            ).toTypedArray()
        )
        val header = Print(120, at(30, "Date"), at(80, "Narration"), at(290, "Chq./Ref.No."), at(350, "Value Dt"), at(400, "Withdrawal Amt."), at(460, "Deposit Amt."), at(520, "Closing Balance"))
        return arrayOf(
            listOfNotNull(
                Print(30, at(30, "MR A CUSTOMER"), at(400, "Account No : 50100012345678")),
                Print(45, at(30, "Statement From : 01/12/2026 To : 16/12/2026")),
                header,
                row(140, "01", "UPI-SWIGGY-SWIGGY@ICICI-ICIC0000001", "0000633512345678", "450.00", null, "9,550.00"),
                Print(150, at(80, "-633512345678-PAYMENT FROM PHONE")),
                row(170, "02", "SALARY ACME LTD", "0000000000000001", null, "50,000.00", "59,550.00"),
                row(190, "04", "UPI-SALKARA RESTAURANT-Q12@YBL-YESB0", "0000633612345678", "1,170.00", null, "58,380.00").takeUnless { skipRow },
                row(210, "05", "ATW-416021XXXXXX1234-KOCHI", "0000000000001234", "2,000.00", null, "56,380.00"),
                Print(760, at(250, "Page No .: 1"))
            ),
            listOf(
                Print(30, at(30, "MR A CUSTOMER"), at(400, "Account No : 50100012345678")),
                header,
                row(140, "08", "UPI-CRED CLUB-CRED@AXIS-UTIB0", "0000633712345678", "12,000.00", null, "44,380.00"),
                row(160, "10", "POS 416021XXXXXX1234 AMAZON PAY", "0000000000005678", "999.50", null, "43,380.50"),
                Print(200, at(30, "STATEMENT SUMMARY :-")),
                Print(215, at(30, "Opening Balance"), at(130, "Dr Count"), at(190, "Cr Count"), at(260, "Debits"), at(340, "Credits"), at(430, "Closing Bal")),
                Print(230, to(90, "10,000.00"), to(150, "5"), to(210, "1"), to(290, "16,619.50"), to(370, "50,000.00"), to(470, "43,380.50"))
            )
        )
    }

    private val bankRows = listOf(
        Triple(1, Direction.OUT, 45000L), Triple(2, Direction.IN, 5000000L), Triple(4, Direction.OUT, 117000L),
        Triple(5, Direction.OUT, 200000L), Triple(8, Direction.OUT, 1200000L), Triple(10, Direction.OUT, 99950L)
    )

    @Test
    fun `a bank statement is read and proven by its balances`() {
        val statement = read(pdf(*bankPages()))
        assertEquals(bankRows, statement.brief())
        assertIs<StatementCheck.Passed>(statement.check)
        assertEquals(false, statement.isCard)
        assertTrue("PAYMENT FROM PHONE" in statement.rows[0].description, statement.rows[0].description)
        assertEquals(listOf("Swiggy", "Salary Acme", "Salkara Restaurant"), statement.rows.take(3).map { merchantOf(it.description) })
        assertEquals("Amazon Pay", merchantOf(statement.rows[5].description))
    }

    @Test
    fun `a missing row is caught`() {
        val check = assertIs<StatementCheck.Failed>(read(pdf(*bankPages(skipRow = true))).check)
        assertTrue("5 Dec 2026" in check.message, check.message)
    }

    @Test
    fun `a locked statement needs its password`() {
        val locked = pdf(*bankPages(), password = "CUST1990")
        assertEquals(false, assertFailsWith<StatementPasswordException> { read(locked) }.wasWrong)
        assertEquals(true, assertFailsWith<StatementPasswordException> { read(locked, "nope") }.wasWrong)
        assertEquals(bankRows, read(locked, "CUST1990").brief())
    }

    @Test
    fun `newest first with centred descriptions and no opening balance`() {
        fun row(y: Int, number: Int, day: String, above: String, text: String, below: String, out: String, into: String, balance: String) = listOf(
            Print(y - 10, at(150, above)),
            Print(y, at(20, "$number"), at(40, "$day Dec 2026"), at(95, "$day Dec 2026"), at(150, text), to(420, out), to(490, into), to(570, balance)),
            Print(y + 10, at(150, below))
        )
        val statement = read(pdf(
            listOf(Print(40, at(20, "Transactions from 01/12/2026 to 10/12/2026")),
                Print(60, at(20, "S No."), at(40, "Value Date"), at(95, "Transaction Date"), at(150, "Remarks"), at(380, "Withdrawal"), at(450, "Deposit"), at(530, "Balance"))) +
                row(100, 1, "10", "UPI/633912345/", "BLUE TEA SHOP/", "YES BANK", "80.00", "0.00", "9,420.00") +
                row(145, 2, "07", "NEFT/N123/", "REFUND STORE/", "HDFC", "0.00", "500.00", "9,500.00") +
                row(190, 3, "03", "UPI/633812345/", "CITY PHARMACY/", "SBI", "1,000.00", "0.00", "9,000.00")
        ))
        assertEquals(listOf(Triple(3, Direction.OUT, 100000L), Triple(7, Direction.IN, 50000L), Triple(10, Direction.OUT, 8000L)), statement.brief())
        assertIs<StatementCheck.Passed>(statement.check)
        assertEquals(listOf("City Pharmacy", "Refund Store", "Blue Tea Shop"), statement.rows.map { merchantOf(it.description) })
    }

    private fun card(secondAmount: String = "2,499.00") = pdf(listOf(
        Print(30, at(30, "CREDIT CARD STATEMENT"), at(400, "Card No: 4375 XXXX XXXX 1234")),
        Print(60, at(30, "Payment Due Date"), at(200, "Total Amount Due"), at(350, "Minimum Amount Due")),
        Print(75, at(30, "05/01/2027"), at(200, "3,249.00"), at(350, "200.00")),
        Print(100, at(30, "Previous Balance"), at(150, "Payments / Credits"), at(280, "Purchases / Debits"), at(400, "Total Dues")),
        Print(115, at(30, "5,000.00"), at(150, "5,000.00"), at(280, "3,249.00"), at(400, "3,249.00")),
        Print(150, at(30, "Date"), at(150, "Transaction Description"), at(500, "Amount (in Rs.)")),
        Print(170, at(30, "02/12/2026 14:22:10"), at(150, "FLIPKART INTERNET BANGALORE"), to(560, secondAmount)),
        Print(185, at(30, "05/12/2026"), at(150, "CC PAYMENT RECEIVED THANK YOU"), to(560, "5,000.00 Cr")),
        Print(200, at(30, "09/12/2026"), at(150, "NETFLIX COM MUMBAI"), to(560, "750.00"))
    ))

    @Test
    fun `a card statement is checked against its totals`() {
        val statement = read(card())
        assertTrue(statement.isCard)
        assertEquals(listOf(Triple(2, Direction.OUT, 249900L), Triple(5, Direction.IN, 500000L), Triple(9, Direction.OUT, 75000L)), statement.brief())
        assertIs<StatementCheck.Passed>(statement.check)
        assertIs<StatementCheck.Failed>(read(card(secondAmount = "2,489.00")).check)
    }

    @Test
    fun `symbols drawn from letters stay out of names`() {
        fun row(y: Int, day: Int, text: String, amount: String, plus: Boolean = false) = Print(
            y, *listOfNotNull(at(30, "$day/12/2026| 10:15"), at(150, text), at(490, "+").takeIf { plus }, at(503, "C"), at(511, amount), at(570, "l")).toTypedArray()
        )
        val statement = read(pdf(listOf(
            Print(40, at(30, "Minimum Amount Due"), at(300, "Credit Limit")),
            row(100, 2, "UPI-MEENA K C", "120.00"), // her own initial stays
            row(115, 3, "UPI-KMRL PREPAID CARDRECEIVA", "40.00"),
            row(130, 4, "CC PAYMENT", "500.00", plus = true)
        )))
        assertEquals(listOf("UPI-MEENA K C", "UPI-KMRL PREPAID CARDRECEIVA", "CC PAYMENT"), statement.rows.map { it.description })
        assertEquals(listOf(Direction.OUT, Direction.OUT, Direction.IN), statement.rows.map { it.direction })
    }

    @Test
    fun `bank wording becomes a name and a category`() {
        val expected = mapOf(
            "UPI-MEENA K C" to ("Meena K C" to null),
            "UPI-Swiggy Ltd" to ("Swiggy" to "food"),
            "UPI-GREENLEAF PROJECTS PRIVATE" to ("Greenleaf Projects" to null),
            "UPI-KMRL PREPAID CARDRECEIVA" to ("Kochi Metro" to "transport"),
            "UPI-BBNOW" to ("BB Now" to "food"),
            "UPI-CITY HYPER MARKET" to ("City Hyper Market" to "food"),
            "UPI-sbibhim.instant5800000000" to ("UPI payment" to null),
            "SMARTEMI ,PRIN NB:06,00000100000000 (Ref# 0999)" to ("Smart EMI principal" to "bills"),
            "SMARTEMI ,INT NBR:06,00000100000000 (Ref# 0999)" to ("Smart EMI interest" to "bills"),
            "UPI-PREMIER STORES" to ("Premier Stores" to "shopping")
        )
        for ((wording, name) in expected) assertEquals(name, merchantOf(wording) to categoryKeyFor(wording), wording)
    }

    @Test
    fun `csv statements are read by column name`() {
        val csv = "Account,501\nDate,Narration,Chq No,Debit Amount,Credit Amount,Closing Balance\n" +
            "01/12/2026,\"UPI-SWIGGY, KOCHI\",1,450.00,,\"9,550.00\"\n02/12/2026,SALARY,2,0.00,\"50,000.00\",\"59,550.00\"\n" +
            "04/12/2026,UPI-SALKARA,3,1170,,58380.00\n"
        val statement = read(csv.encodeToByteArray())
        assertEquals(bankRows.take(3), statement.brief())
        assertEquals("UPI-SWIGGY, KOCHI", statement.rows[0].description)
        assertEquals("Every balance adds up", statement.check.message)
        assertIs<StatementCheck.Failed>(read(csv.replace("1170,,", "1107,,").encodeToByteArray()).check)

        val typed = read("Txn Date;Details;Amount;Dr/Cr\n05-12-2026;Cafe;120.00;DR\n03-12-2026;Refund;20.00;CR".encodeToByteArray())
        assertEquals(listOf(Triple(3, Direction.IN, 2000L), Triple(5, Direction.OUT, 12000L)), typed.brief())
    }

    @Test
    fun `files that are not statements are refused`() {
        assertFailsWith<StatementException> { read(pdf(listOf())) }
        assertFailsWith<StatementException> { read(pdf(listOf(Print(40, at(30, "Dear customer, your order 12 is on its way"))))) }
        assertFailsWith<StatementException> { read("PK\u0003\u0004 sheet".encodeToByteArray()) }
        assertFailsWith<StatementException> { read("%PDF-1.4 broken".encodeToByteArray()) }
        assertFailsWith<StatementException> { read("hello".encodeToByteArray()) }
    }

    // endregion

    private inner class App(driver: JdbcSqliteDriver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { FinlogDatabase.Schema.create(it) }) {
        val database = FinlogDatabase(driver)
        val expenses = ExpenseRepository(database, ReceiptPhotos("/nowhere"), Dispatchers.Unconfined)
        val categories = CategoryRepository(database, Dispatchers.Unconfined)
        val methods = PaymentMethodRepository(database, Dispatchers.Unconfined)
        val people = PeopleRepository(database, Dispatchers.Unconfined)
        val prefs = AppPreference(MapSettings())
        val backups = BackupRepository(database, prefs, ReceiptPhotos("/nowhere"), Json { ignoreUnknownKeys = true })

        init {
            runBlocking { categories.seedDefaultsIfNeeded(); methods.seedDefaultsIfNeeded() }
        }

        suspend fun log(amount: Long, day: Int, merchant: String, split: SplitInput? = null) = expenses.add(
            ExpenseInput(inr(amount), categories.getAll().first().id, methods.getAll().first().id, merchant, null, december(day), split = split)
        )

        fun screen() = ImportStatementViewModel(reader, expenses, categories, methods, people, prefs, Dispatchers.Unconfined)

        fun open(bytes: ByteArray) = screen().also {
            it.onPicked(PickedStatement("s.pdf", bytes))
            waitFor(it)
        }

        fun waitFor(screen: ImportStatementViewModel) {
            repeat(500) { if (screen.uiState.value.isWorking) Thread.sleep(10) }
            assertEquals(false, screen.uiState.value.isWorking)
        }
    }

    private fun ImportStatementViewModel.statuses() = uiState.value.items.map { it.entry.status }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun onScreen(test: suspend () -> Unit) {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try { runBlocking { test() } } finally { Dispatchers.resetMain() }
    }

    @Test
    fun `only what is missing is added, and only once`() = onScreen {
        val app = App()
        app.people.saveName(null, "Asha")
        val asha = app.people.getAll().single()
        // Logged a day early and split: the statement still shows the whole bill
        val salkara = app.log(117000, 3, "Salkara", SplitInput(null, inr(58500), mapOf(asha.id to inr(58500))))

        val screen = app.open(pdf(*bankPages()))
        val (swiggy, salary, dinner, atm, cred, amazon) = screen.statuses()
        assertEquals(RowStatus.Missing, swiggy)
        assertEquals(RowStatus.MoneyIn, salary)
        assertEquals(RowStatus.Recorded("Salkara", salkara), dinner)
        assertIs<RowStatus.Unsure>(atm)
        assertIs<RowStatus.Unsure>(cred)
        assertEquals(RowStatus.Missing, amazon)
        assertEquals(listOf("Swiggy", "Amazon Pay"), screen.uiState.value.toAdd.map { it.entry.merchant })

        screen.save()
        app.waitFor(screen)
        assertEquals("2 expenses added. 1 matched to ones you already had.", screen.uiState.value.result)
        val added = app.expenses.getFiltered().first { it.merchant == "Swiggy" }
        assertEquals(listOf("Food", "UPI"), listOf(added.category.name, added.paymentMethod.name))

        // Again, even after the amount was corrected and after a restore
        val amazonId = app.expenses.getFiltered().first { it.merchant == "Amazon Pay" }
        app.expenses.update(amazonId.id, ExpenseInput(inr(1), amazonId.category.id, amazonId.paymentMethod.id, "Amazon", null, december(10)))
        val restored = App()
        restored.backups.restore(app.backups.export().text) { null }
        for (phone in listOf(app, restored)) {
            val again = phone.open(pdf(*bankPages()))
            assertEquals(0, again.uiState.value.toAdd.size)
            assertEquals(3, again.statuses().count { it is RowStatus.Recorded })
        }

        // A deleted expense can be brought back
        app.expenses.delete(added.id)
        assertEquals(listOf("Swiggy"), app.open(pdf(*bankPages())).uiState.value.toAdd.map { it.entry.merchant })
    }

    @Test
    fun `nothing is chosen when the statement does not add up`() = onScreen {
        val screen = App().open(pdf(*bankPages(skipRow = true)))
        assertTrue(screen.statuses().any { it == RowStatus.Missing })
        assertEquals(0, screen.uiState.value.toAdd.size)
    }

    @Test
    fun `doubtful matches are left to the user`() = onScreen {
        val app = App()
        app.people.saveName(null, "Asha")
        val asha = app.people.getAll().single()
        val lunch = app.log(12000, 1, "Lunch")
        app.log(30000, 1, "Taxi", SplitInput(asha.id, inr(15000), mapOf(asha.id to inr(15000))))
        app.log(5000, 6, "Tea")
        app.people.settle(asha.id, inr(-7700), december(8))
        val csv = "Date,Description,Debit,Credit,Balance\n" +
            "04/12/2026,UPI-QWERTY,120.00,,880.00\n" + // three days after Lunch, other name
            "05/12/2026,UPI-SOMEONE,150.00,,730.00\n" + // your share of Taxi
            "06/12/2026,UPI-TEA STALL,50.00,,680.00\n07/12/2026,UPI-TEA STALL,50.00,,630.00\n" + // one Tea logged
            "08/12/2026,UPI-XYZ,77.00,,553.00\n" + // the settlement
            "09/12/2026,UPI-ASHA K-asha@ok,10.00,,543.00\n"
        val screen = app.open(csv.encodeToByteArray())
        val statuses = screen.statuses()
        assertEquals(lunch, assertIs<RowStatus.Unsure>(statuses[0]).possible?.id)
        assertTrue("Taxi" in assertIs<RowStatus.Unsure>(statuses[1]).reason)
        assertIs<RowStatus.Recorded>(statuses[2])
        assertIs<RowStatus.Unsure>(statuses[3])
        assertEquals(RowStatus.Recorded("Settled with Asha", null), statuses[4])
        assertTrue("Asha" in assertIs<RowStatus.Unsure>(statuses[5]).reason)
        assertEquals(0, screen.uiState.value.toAdd.size)

        screen.choose(screen.uiState.value.items[0].entry.key, Choice.SAME)
        screen.choose(screen.uiState.value.items[3].entry.key, Choice.ADD)
        screen.save()
        app.waitFor(screen)
        assertEquals(4, app.expenses.getFiltered().size)
        assertEquals(RowStatus.Recorded("Lunch", lunch), app.open(csv.encodeToByteArray()).statuses()[0])
    }
}

private operator fun <T> List<T>.component6(): T = this[5]
