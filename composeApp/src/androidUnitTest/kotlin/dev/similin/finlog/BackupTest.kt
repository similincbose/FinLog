package dev.similin.finlog

import kotlinx.coroutines.Dispatchers
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.russhwolf.settings.MapSettings
import dev.similin.finlog.data.backup.BackupRepository
import dev.similin.finlog.data.backup.DriveBackup
import dev.similin.finlog.data.backup.GoogleDriveApis
import dev.similin.finlog.data.backup.ReceiptPhotos
import dev.similin.finlog.data.local.preference.AppPreference
import dev.similin.finlog.data.models.ExpenseInput
import dev.similin.finlog.data.models.LineItemInput
import dev.similin.finlog.data.models.Money
import dev.similin.finlog.data.repo.CategoryRepository
import dev.similin.finlog.data.repo.ExpenseRepository
import dev.similin.finlog.data.repo.PaymentMethodRepository
import dev.similin.finlog.database.FinlogDatabase
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackupTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val root: File = Files.createTempDirectory("finlog-backup").toFile()
    private val drive = FakeDrive()

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    private inner class Phone(name: String) {
        val folder = File(root, name)
        val database = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).let {
            FinlogDatabase.Schema.create(it)
            FinlogDatabase(it)
        }
        val prefs = AppPreference(MapSettings())
        val expenses = ExpenseRepository(database, ReceiptPhotos(folder.path), Dispatchers.Unconfined)
        val categories = CategoryRepository(database, Dispatchers.Unconfined)
        val paymentMethods = PaymentMethodRepository(database, Dispatchers.Unconfined)
        val photos = ReceiptPhotos(folder.path)
        val backups = BackupRepository(database, prefs, photos, json)
        val driveBackup = DriveBackup(backups, photos, GoogleDriveApis(drive.client(json)), prefs)

        suspend fun seed() = apply {
            categories.seedDefaultsIfNeeded()
            paymentMethods.seedDefaultsIfNeeded()
        }

        fun takePhoto(name: String, bytes: ByteArray): String = photos.pathOf(name).also { photos.write(it, bytes) }

        suspend fun addExpense(merchant: String, photo: String? = null, categoryId: Long? = null): Long = expenses.add(
            ExpenseInput(
                amount = Money(42000, prefs.currencyCode),
                categoryId = categoryId ?: categories.getAll().first().id,
                paymentMethodId = paymentMethods.getAll().first().id,
                merchant = merchant,
                notes = "lunch",
                date = LocalDate(2026, 12, 16),
                receiptImagePath = photo,
                subtotal = Money(40000, prefs.currencyCode),
                tax = Money(2000, prefs.currencyCode),
                discount = null,
                receiptNumber = "A-1042",
                needsReview = true,
                lineItems = listOf(LineItemInput("Masala Dosa", 2.0, Money(12000, "USD"), Money(24000, "USD")))
            )
        )
    }

    /** Google Drive's app folder in memory, speaking just enough of the REST API. */
    private class FakeDrive {
        class Stored(val id: String, val name: String, var bytes: ByteArray)

        val files = mutableListOf<Stored>()
        val uploads = mutableListOf<String>()
        var offline = false
        var failDownloadsOf: String? = null
        private var nextId = 1

        fun client(json: Json) = HttpClient(MockEngine { answer(it) }) { install(ContentNegotiation) { json(json) } }

        private suspend fun MockRequestHandleScope.answer(request: HttpRequestData): HttpResponseData {
            if (offline) throw java.io.IOException("offline")
            val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")
            val id = request.url.encodedPath.substringAfterLast('/')
            return when {
                request.url.host == "upload.example" -> {
                    val file = files.first { it.id == id }
                    file.bytes = request.body.toByteArray()
                    uploads += file.name
                    respond("{}", headers = jsonHeaders)
                }
                request.method == HttpMethod.Get && request.url.parameters["alt"] == "media" -> {
                    val file = files.first { it.id == id }
                    if (file.name == failDownloadsOf) respond("", HttpStatusCode.ServiceUnavailable)
                    else respond(file.bytes)
                }
                request.method == HttpMethod.Get -> {
                    // One file per page, so paging is exercised too
                    val page = request.url.parameters["pageToken"]?.toInt() ?: 0
                    val file = files.getOrNull(page)?.let { """{"id":"${it.id}","name":"${it.name}"}""" }.orEmpty()
                    val next = if (page + 1 < files.size) ""","nextPageToken":"${page + 1}"""" else ""
                    respond("""{"files":[$file]$next}""", headers = jsonHeaders)
                }
                request.method == HttpMethod.Delete -> {
                    files.removeAll { it.id == id }
                    respond("", HttpStatusCode.NoContent)
                }
                request.method == HttpMethod.Post -> {
                    val metadata = Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
                    assertEquals("""["appDataFolder"]""", metadata["parents"].toString())
                    val file = Stored("f${nextId++}", metadata["name"]!!.jsonPrimitive.content, byteArrayOf())
                    files += file
                    respond("", headers = headersOf(HttpHeaders.Location, "https://upload.example/${file.id}"))
                }
                else -> respond("", headers = headersOf(HttpHeaders.Location, "https://upload.example/$id"))
            }
        }
    }

    @Test
    fun `a backup restores everything on another phone`() = runTest {
        val old = Phone("old").seed()
        old.prefs.currencyCode = "USD"
        val travel = old.categories.add("Travel", "flight", "#112233")
        val photo = byteArrayOf(-1, -40, 1, 2, 3)
        val id = old.addExpense("Cafe Aroma", old.takePhoto("receipt_1.jpg", photo), travel)
        old.addExpense("Corner Store")
        // An expense whose photo file has gone still travels
        old.addExpense("Lost photo", old.photos.pathOf("receipt_gone.jpg"))
        assertTrue(old.driveBackup.backUp("token"))

        val new = Phone("new").seed()
        new.addExpense("Replaced", new.takePhoto("receipt_stale.jpg", byteArrayOf(9)))
        val found = new.driveBackup.find("token")!!
        assertEquals(3, found.summary.expenses)
        new.driveBackup.restore(found)

        val expected = old.expenses.getById(id)!!
        val actual = new.expenses.getById(id)!!
        val newPath = new.photos.pathOf("receipt_1.jpg")
        assertEquals(expected.copy(receiptImagePath = newPath), actual)
        assertContentEquals(photo, File(newPath).readBytes())
        assertEquals(setOf("Cafe Aroma", "Corner Store", "Lost photo"), new.expenses.getFiltered().map { it.merchant }.toSet())
        assertNull(new.expenses.getFiltered().first { it.merchant == "Lost photo" }.receiptImagePath)
        assertEquals(old.categories.getAll(), new.categories.getAll())
        assertEquals(old.paymentMethods.getAll(), new.paymentMethods.getAll())
        assertEquals("USD", new.prefs.currencyCode)
        // The replaced expense's photo went with it
        assertEquals(listOf("receipt_1.jpg"), new.folder.list()!!.toList())
    }

    @Test
    fun `photos are sent once and removed with their expense`() = runTest {
        val phone = Phone("phone").seed()
        val id = phone.addExpense("A", phone.takePhoto("receipt_1.jpg", byteArrayOf(1)))
        phone.driveBackup.backUp("token")
        assertEquals(listOf("receipt_1.jpg", DriveBackup.FILE_NAME), drive.uploads)

        phone.addExpense("B", phone.takePhoto("receipt_2.jpg", byteArrayOf(2)))
        phone.expenses.delete(id)
        drive.uploads.clear()
        phone.driveBackup.backUp("token")
        assertEquals(listOf("receipt_2.jpg", DriveBackup.FILE_NAME), drive.uploads)
        assertEquals(setOf("receipt_2.jpg", DriveBackup.FILE_NAME), drive.files.map { it.name }.toSet())
    }

    @Test
    fun `an empty phone never overwrites a backup`() = runTest {
        Phone("old").seed().run {
            addExpense("A")
            driveBackup.backUp("token")
        }
        val empty = Phone("empty").seed()
        assertFalse(empty.driveBackup.backUp("token"))
        assertNull(empty.driveBackup.lastBackupAt)
        assertEquals(1, empty.driveBackup.find("token")!!.summary.expenses)
    }

    @Test
    fun `losing the connection during a restore changes nothing`() = runTest {
        Phone("old").seed().run {
            addExpense("A", takePhoto("receipt_1.jpg", byteArrayOf(1)))
            addExpense("B", takePhoto("receipt_2.jpg", byteArrayOf(2)))
            driveBackup.backUp("token")
        }
        val new = Phone("new").seed()
        new.addExpense("Keep me", new.takePhoto("receipt_mine.jpg", byteArrayOf(3)))
        val found = new.driveBackup.find("token")!!
        drive.failDownloadsOf = "receipt_2.jpg"

        assertFailsWith<GoogleDriveApis.DriveException> { new.driveBackup.restore(found) }
        assertEquals(listOf("Keep me"), new.expenses.getFiltered().map { it.merchant })
        assertEquals(listOf("receipt_mine.jpg"), new.folder.list()!!.toList())
    }

    @Test
    fun `a failed backup is not recorded`() = runTest {
        val phone = Phone("phone").seed()
        phone.addExpense("A")
        drive.offline = true
        assertFailsWith<java.io.IOException> { phone.driveBackup.backUp("token") }
        assertNull(phone.driveBackup.lastBackupAt)
    }

    @Test
    fun `an unreadable file changes nothing`() = runTest {
        val phone = Phone("phone").seed()
        phone.addExpense("A")
        val good = phone.backups.export().text
        val bad = listOf(
            """{"hello":1}""",
            good.replace("\"formatVersion\":1", "\"formatVersion\":99"),
            good.replace(Regex("\"categoryId\":\\d+"), "\"categoryId\":999")
        )
        for (text in bad) {
            assertFailsWith<BackupRepository.UnreadableBackupException> { phone.backups.restore(text) { null } }
        }
        assertEquals(1, phone.expenses.getFiltered().size)
    }

    @Test
    fun `the daily backup waits a day and needs switching on`() = runTest {
        val phone = Phone("phone").seed()
        assertFalse(phone.driveBackup.isAutoBackupDue)
        phone.prefs.driveAutoBackup = true
        assertTrue(phone.driveBackup.isAutoBackupDue)
        phone.addExpense("A")
        phone.driveBackup.backUp("token")
        assertFalse(phone.driveBackup.isAutoBackupDue)
        phone.prefs.lastDriveBackupMillis -= 25 * 60 * 60 * 1000L
        assertTrue(phone.driveBackup.isAutoBackupDue)
    }
}
