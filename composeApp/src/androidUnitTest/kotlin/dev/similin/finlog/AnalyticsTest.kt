package dev.similin.finlog

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.russhwolf.settings.MapSettings
import dev.similin.finlog.analytics.Actions
import dev.similin.finlog.analytics.Analytics
import dev.similin.finlog.analytics.Events
import dev.similin.finlog.analytics.Param
import dev.similin.finlog.analytics.Params
import dev.similin.finlog.analytics.Results
import dev.similin.finlog.analytics.Sources
import dev.similin.finlog.analytics.UserProperties
import dev.similin.finlog.analytics.log
import dev.similin.finlog.data.backup.BackupRepository
import dev.similin.finlog.data.backup.DriveBackup
import dev.similin.finlog.data.backup.GoogleDriveApis
import dev.similin.finlog.data.backup.ReceiptPhotos
import dev.similin.finlog.data.local.preference.AppPreference
import dev.similin.finlog.data.repo.CategoryRepository
import dev.similin.finlog.data.repo.ExpenseRepository
import dev.similin.finlog.data.repo.PaymentMethodRepository
import dev.similin.finlog.data.repo.PeopleRepository
import dev.similin.finlog.database.FinlogDatabase
import dev.similin.finlog.ui.addexpense.AddExpenseViewModel
import dev.similin.finlog.ui.backup.DriveAccess
import dev.similin.finlog.ui.people.PeopleViewModel
import dev.similin.finlog.ui.settings.SettingsViewModel
import dev.similin.finlog.ui.statement.ImportStatementViewModel
import dev.similin.finlog.ui.statement.PickedStatement
import dev.similin.finlog.ui.transactions.TransactionsViewModel
import dev.similin.finlog.utils.share.ShareService
import dev.similin.finlog.utils.statement.StatementPdfReader
import dev.similin.finlog.utils.statement.StatementReader
import dev.similin.finlog.utils.statement.StatementWord
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Records what would be sent, and fails on anything Firebase would drop. */
class RecordingAnalytics : Analytics {
    val events = mutableListOf<Pair<String, Map<String, Any>>>()
    val userProperties = mutableMapOf<String, String?>()
    val errors = mutableListOf<Pair<String, Throwable>>()
    var enabled = true

    override fun logEvent(name: String, params: Map<String, Any>) {
        assertTrue(enabled, "$name was logged while collection was off")
        assertTrue(VALID_NAME.matches(name) && params.size <= 25, name)
        params.forEach { (key, value) ->
            assertTrue(VALID_NAME.matches(key), key)
            assertTrue(value is Long || value is Double || (value is String && value.length <= 100), "$name.$key = $value")
        }
        events += name to params
    }

    override fun setUserProperty(name: String, value: String?) {
        assertTrue(name.length <= 24 && (value?.length ?: 0) <= 36, "$name = $value")
        userProperties[name] = value
    }

    override fun setCrashKey(name: String, value: String) = Unit
    override fun recordError(area: String, error: Throwable) { errors += area to error }
    override fun setCollectionEnabled(enabled: Boolean) { this.enabled = enabled }

    fun named(name: String) = events.filter { it.first == name }.map { it.second }

    companion object { val VALID_NAME = Regex("[a-z][a-z0-9_]{0,39}") }
}

@OptIn(ExperimentalCoroutinesApi::class)
class AnalyticsTest {
    private val analytics = RecordingAnalytics()
    private val database = FinlogDatabase(JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { FinlogDatabase.Schema.create(it) })
    private val expenses = ExpenseRepository(database, ReceiptPhotos("/nowhere"), Dispatchers.Unconfined)
    private val categories = CategoryRepository(database, Dispatchers.Unconfined)
    private val methods = PaymentMethodRepository(database, Dispatchers.Unconfined)
    private val people = PeopleRepository(database, Dispatchers.Unconfined)
    private val prefs = AppPreference(MapSettings())

    @BeforeTest fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @AfterTest fun tearDown() = Dispatchers.resetMain()

    private fun settings(drive: MockEngine = MockEngine { throw IOException("offline") }): SettingsViewModel {
        val photos = ReceiptPhotos("/nowhere")
        val backups = BackupRepository(database, prefs, photos, Json, dispatcher = Dispatchers.Unconfined)
        val driveBackup = DriveBackup(backups, photos, GoogleDriveApis(HttpClient(drive)), prefs, dispatcher = Dispatchers.Unconfined)
        val share = object : ShareService { override fun share(content: String, filename: String) = Unit }
        return SettingsViewModel(prefs, expenses, share, backups, driveBackup, analytics)
    }

    private fun waitUntil(done: () -> Boolean) {
        repeat(500) { if (!done()) Thread.sleep(10) }
        assertTrue(done())
    }

    @Test
    fun `every name is one Firebase accepts`() {
        listOf(Events, Results, Sources, Actions).forEach { names ->
            val fields = names::class.java.declaredFields.filter { it.type == String::class.java }
            assertTrue(fields.isNotEmpty())
            fields.forEach { field ->
                field.isAccessible = true
                assertEquals(field.name.lowercase(), field.get(null))
                assertTrue(RecordingAnalytics.VALID_NAME.matches(field.name.lowercase()))
            }
        }
    }

    @Test
    fun `values are made safe`() {
        analytics.log("test", Params.IS_NEW to true, Params.COUNT to 3, Params.CODE to null, Param("long") to "x".repeat(300))
        assertEquals(mapOf("is_new" to "yes", "count" to 3L, "long" to "x".repeat(100)), analytics.named("test").single())
    }

    @Test
    fun `nothing the user wrote, imported or spent is sent`() = runTest {
        val form = AddExpenseViewModel(null, expenses, categories, methods, people, prefs, analytics)
        waitUntil { !form.uiState.value.isLoading }
        form.save()
        form.onAmountChange("98765.43")
        form.onMerchantChange("Zzmerchant")
        form.onNotesChange("Zznotes")
        form.save()
        waitUntil { form.uiState.value.savedExpenseId != null }
        assertEquals("amount", analytics.named(Events.EXPENSE_REJECTED).single()["field"])
        assertEquals(mapOf("source" to "manual", "is_new" to "yes", "is_split" to "no"), analytics.named(Events.EXPENSE_SAVED).single())

        PeopleViewModel(people, analytics).saveName(null, "Zzperson")
        TransactionsViewModel(expenses, categories, methods, analytics).run {
            onSearchQueryChange("Zz")
            onSearchQueryChange("Zzm")
        }
        assertEquals(1, analytics.named(Events.SEARCH_USED).size)

        val csv = "Date,Narration,Withdrawal,Deposit,Balance\n" +
            "01/12/2026,UPI-ZZSHOP,98765.43,,1000.00\n02/12/2026,UPI-ZZCAFE,100.00,,900.00\n"
        val noPdf = object : StatementPdfReader {
            override suspend fun read(bytes: ByteArray, password: String?): List<StatementWord> = error("Zzpdf")
        }
        val import = ImportStatementViewModel(StatementReader(noPdf), expenses, categories, methods, people, prefs, Dispatchers.Unconfined, analytics)
        import.onPicked(PickedStatement("Zzfile.csv", csv.encodeToByteArray()))
        waitUntil { !import.uiState.value.isWorking }
        import.save()
        waitUntil { import.uiState.value.result != null }
        assertEquals(2L, analytics.named(Events.STATEMENT_READ).single()["count"])
        assertEquals("done", analytics.named(Events.STATEMENT_IMPORTED).single()["result"])

        val sent = (analytics.events.map { it.second } + analytics.userProperties).toString()
        assertTrue(listOf("zz", "98765", "9876543").none { it in sent.lowercase() }, sent)
    }

    @Test
    fun `a file that breaks the reader is reported`() = runTest {
        val broken = object : StatementPdfReader {
            override suspend fun read(bytes: ByteArray, password: String?): List<StatementWord> = throw IllegalStateException("odd")
        }
        val import = ImportStatementViewModel(StatementReader(broken), expenses, categories, methods, people, prefs, Dispatchers.Unconfined, analytics)
        import.onPicked(PickedStatement("s.pdf", "%PDF-1.4".encodeToByteArray()))
        waitUntil { !import.uiState.value.isWorking }
        assertEquals("failed", analytics.named(Events.STATEMENT_READ).single()["result"])
        assertEquals(Sources.STATEMENT, analytics.errors.single().first)
    }

    @Test
    fun `turning sharing off is the last thing sent, and it stays off`() = runTest {
        val screen = settings()
        waitUntil { analytics.userProperties[UserProperties.EXPENSE_COUNT] == "0" }
        screen.setShareUsageData(false)
        assertEquals(mapOf("setting" to "share_usage_data", "value" to "off"), analytics.events.last().second)
        assertEquals(false, analytics.enabled)

        settings()
        assertEquals(false, analytics.enabled)
    }

    @Test
    fun `being offline is counted but not reported as a bug, a refused sign-in is`() = runTest {
        val screen = settings()
        screen.findDriveBackup { DriveAccess.Granted("token") }
        waitUntil { !screen.uiState.value.isDriveWorking }
        assertEquals("unreachable", analytics.named(Events.DRIVE_RESTORE).single()["result"])
        assertTrue(analytics.errors.isEmpty())

        screen.backUpToDrive { DriveAccess.Unavailable("no", 10, IllegalStateException()) }
        waitUntil { !screen.uiState.value.isDriveWorking }
        assertEquals(mapOf("result" to "sign_in_unavailable", "source" to "manual", "code" to "10"), analytics.named(Events.DRIVE_BACKUP).single())
        assertEquals(Sources.DRIVE_SIGN_IN, analytics.errors.single().first)
    }
}
